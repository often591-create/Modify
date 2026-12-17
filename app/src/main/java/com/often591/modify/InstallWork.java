package com.often591.modify;

import android.content.Context;
import android.content.pm.FeatureInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArraySet;

/** Process-owned task: rotations never duplicate an install or retain an Activity. */
final class InstallWork implements ArchiveReader.Progress, Shell.TransferProgress {
    enum State { PREPARING, READY, INSTALLING, DONE, ERROR }
    private static volatile InstallWork active;
    private static final java.util.concurrent.atomic.AtomicInteger readers = new java.util.concurrent.atomic.AtomicInteger();
    private static final Set<File> liveReaders = new CopyOnWriteArraySet<>();
    final Context app; final File directory;
    volatile State state = State.PREPARING;
    volatile long done, total = -1;
    volatile String stage = "准备读取", preview = "", lastInstalled;
    volatile String issues="";
    volatile List<String> packageChecks=Collections.emptyList();
    volatile String externalId;
    /** Non-null when the pre-install diagnosis found an item Android would refuse. */
    volatile String blocked;
    // Where a failure happened, for the "file / stage / reason / next step" explanation.
    private volatile String phase = "读取文件", currentFile = "", lastEntry, installStage;
    private volatile ArchiveReader activeReader;
    private volatile List<String> inputNames = Collections.emptyList();
    volatile List<ArchiveReader.InstallSet> packages = Collections.emptyList();
    private volatile boolean cancelled;
    private volatile CancellationSignal readSignal;
    private volatile ParcelFileDescriptor reading;
    private volatile RemoteArchiveDecoder archiveDecoder;
    private final Set<Runnable> listeners = new CopyOnWriteArraySet<>();
    private final StringBuilder results = new StringBuilder();
    private long lastNotice;
    private volatile long lastActivity = SystemClock.elapsedRealtime();

    private InstallWork(Context c) {
        app = c.getApplicationContext();
        try {
            // Android may expose the trusted cache root through /data/user/0.
            // Canonicalize that root once; never accept links below installer/.
            directory = new File(new File(app.getCacheDir().getCanonicalFile(), "installer"), UUID.randomUUID().toString().replace("-", ""));
        } catch (java.io.IOException e) { throw new IllegalStateException("无法访问安装临时目录", e); }
    }
    static InstallWork current() { return active; }
    static synchronized InstallWork prepare(Context c, List<Uri> uris) {
        if (active != null && active.busy()) return active;
        InstallWork work = new InstallWork(c); active = work;
        if (readers.incrementAndGet() > 2) {
            readers.decrementAndGet(); work.state = State.ERROR; work.stage = "文件提供者尚未响应";
            work.append("已有两个文件读取任务未能结束，请关闭无响应的文件提供者后重新打开 Modify。"); return work;
        }
        String serviceError = InstallService.begin(c);
        if (serviceError != null) {
            readers.decrementAndGet(); work.foregroundFailed(serviceError); return work;
        }
        liveReaders.add(work.directory);
        Thread reader = new Thread(() -> {
            work.lastActivity = SystemClock.elapsedRealtime();
            java.util.concurrent.ScheduledExecutorService timer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "modify-read-timeout"); t.setDaemon(true); return t;
            });
            timer.scheduleWithFixedDelay(() -> {
                if (work.state == State.PREPARING && SystemClock.elapsedRealtime() - work.lastActivity > 60000) {
                    work.append("文件提供者超过 60 秒没有返回数据，已停止本次准备。"); work.cancel();
                }
            }, 5, 5, java.util.concurrent.TimeUnit.SECONDS);
            try { work.load(new ArrayList<>(uris)); }
            finally { timer.shutdownNow(); liveReaders.remove(work.directory); readers.decrementAndGet(); }
        }, "modify-package-reader");
        Shell.background(() -> {
            try { InstallerCache.cleanupOrphans(work.app, work.directory, liveReaders); }
            catch (Exception e) { work.append("未能清理旧安装缓存：" + String.valueOf(e.getMessage())); work.notifyUi(true); }
            finally { reader.start(); }
        });
        return work;
    }
    boolean busy() { return state == State.PREPARING || state == State.INSTALLING; }
    void listen(Runnable listener) { listeners.add(listener); }
    void unlisten(Runnable listener) { listeners.remove(listener); }
    synchronized String results() { return results.toString(); }
    private synchronized void append(String value) {
        if (results.length() < 32000) results.append(value.length() > 3000 ? value.substring(0, 3000) + "…" : value).append('\n');
    }
    @Override public boolean cancelled() { return cancelled; }
    synchronized void cancel() {
        if (state == State.DONE || state == State.ERROR) return;
        cancelled = true;
        RemoteArchiveDecoder decoder = archiveDecoder;
        if (decoder != null) decoder.cancel();
        if (state == State.PREPARING || state == State.READY) state = State.ERROR;
        stage = state == State.INSTALLING ? "正在停止：本项提交如已开始，将先等待系统返回，再停止后续项目" : "正在取消读取";
        notifyUi(true);
        new Thread(() -> {
            CancellationSignal signal = readSignal;
            if (signal != null) try { signal.cancel(); } catch (RuntimeException ignored) { }
            ParcelFileDescriptor fd = reading; if (fd != null) try { fd.close(); } catch (Exception ignored) {}
        }, "modify-cancel-reader").start();
    }
    @Override public void update(long done, long total, String stage) {
        lastActivity = SystemClock.elapsedRealtime();
        this.done = done; this.total = total;
        if (stage != null && state == State.PREPARING && stage.startsWith("解压 ")) lastEntry = stage.substring(3);
        if (stage != null && state == State.INSTALLING) installStage = stage;
        if (!cancelled) this.stage = stage;
        notifyUi(false);
    }
    private synchronized void notifyUi(boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastNotice < 120) return;
        lastNotice = now;
        Shell.ui(() -> { for (Runnable listener : listeners) listener.run(); });
    }

    private void load(List<Uri> uris) {
        try {
            if (uris.isEmpty() || uris.size() > ArchivePolicy.MAX_INPUTS) throw new IllegalArgumentException("一次请选择 1–64 个安装文件");
            if (!directory.mkdirs()) throw new IllegalStateException("无法建立私有临时目录");
            List<File> inputs = new ArrayList<>(); long allBytes = 0;
            List<String> names = new ArrayList<>(); inputNames = names;
            for (int i = 0; i < uris.size(); i++) {
                if (cancelled) throw new InterruptedIOException("已取消");
                Uri uri = uris.get(i);
                if (uri == null || !"content".equals(uri.getScheme())) throw new IllegalArgumentException("只接受获得读取授权的本地文件，请从文件选择器打开");
                String name = "文件 " + (i + 1); long expected = -1;
                CancellationSignal signal = new CancellationSignal(); readSignal = signal;
                try (Cursor cursor = app.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null, signal)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int ni = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME), si = cursor.getColumnIndex(OpenableColumns.SIZE);
                        if (ni >= 0 && !cursor.isNull(ni)) {
                            String providedName = cursor.getString(ni);
                            if (providedName != null && !providedName.trim().isEmpty()) name = providedName;
                        }
                        if (si >= 0 && !cursor.isNull(si)) expected = cursor.getLong(si);
                    }
                } catch (RuntimeException ignored) { /* size is optional; actual bytes are bounded below */ }
                if (cancelled || signal.isCanceled()) throw new InterruptedIOException("已取消");
                if (name.length() > 200) name = name.substring(0, 200);
                names.add(name); currentFile = name; phase = "读取文件";
                if (expected > ArchivePolicy.MAX_SOURCE || (expected > 0 && expected > directory.getUsableSpace() - 32L*1024*1024))
                    throw new IllegalStateException("文件太大或可用空间不足：" + name);
                File target = new File(directory, "source-" + i + ".apk");
                long copied = 0;
                try (ParcelFileDescriptor fd = app.getContentResolver().openFileDescriptor(uri, "r", signal)) {
                    if (fd == null) throw new IllegalStateException("文件提供者没有返回内容");
                    reading = fd;
                    try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd); FileOutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = in.read(buffer)) != -1;) {
                            if (cancelled) throw new InterruptedIOException("已取消");
                            if (n > ArchivePolicy.MAX_SOURCE - copied || n > ArchivePolicy.MAX_EXPANDED - allBytes)
                                throw new IllegalStateException("输入文件总大小超出安全上限");
                            if (directory.getUsableSpace() < n + 32L*1024*1024) throw new java.io.IOException("空间不足，已停止读取");
                            out.write(buffer, 0, n); copied += n; allBytes += n;
                            update(copied, expected > 0 ? expected : -1, "读取 " + (i + 1) + "/" + uris.size() + "：" + name);
                        }
                    }
                } finally { reading = null; readSignal = null; }
                if (copied == 0) throw new IllegalStateException("选择的文件为空：" + name);
                inputs.add(target);
            }
            phase = "识别与解压"; currentFile = "";
            update(0, -1, "检查压缩包及分包关系");
            Set<String> features = new HashSet<>();
            FeatureInfo[] infos = app.getPackageManager().getSystemAvailableFeatures();
            if (infos != null) for (FeatureInfo info : infos) {
                if (info.name != null) { features.add(info.name); features.add(info.name + "=" + info.version); }
                if (info.reqGlEsVersion > 0) features.add("reqGlEsVersion=" + info.reqGlEsVersion);
            }
            android.os.LocaleList locales = app.getResources().getConfiguration().getLocales();
            String[] languages = new String[locales.size()]; for (int i = 0; i < locales.size(); i++) languages[i] = locales.get(i).getLanguage();
            ArchiveReader.Device device = new ArchiveReader.Device(Build.VERSION.SDK_INT,
                    app.getResources().getDisplayMetrics().densityDpi, Build.SUPPORTED_ABIS, languages, features);
            List<ArchiveReader.InstallSet> sets;
            try (RemoteArchiveDecoder decoder = new RemoteArchiveDecoder(app, this)) {
                archiveDecoder = decoder;
                ArchiveReader reader = new ArchiveReader(directory, device, this, decoder);
                activeReader = reader;
                sets = reader.read(inputs);
            } finally { archiveDecoder = null; }
            activeReader = null; lastEntry = null; currentFile = ""; phase = "安装前检查";
            update(0, -1, "安装前检查：版本、签名、系统要求与空间");
            sets.sort((a,b) -> Boolean.compare(a.pkg.equals(app.getPackageName()), b.pkg.equals(app.getPackageName())));
            StringBuilder summary = new StringBuilder("已识别 " + sets.size() + " 个应用。请核对安装前检查，确认后按顺序安装。\n");
            InstallCheck.Device checkDevice = InstallInspector.device();
            StringBuilder important=new StringBuilder();
            StringBuilder focus=new StringBuilder();
            List<String> checks=new ArrayList<>();
            int blocks=0,warnings=0,unknown=0;
            long required = 0, written = 0; List<String> refused = new ArrayList<>();
            for (ArchiveReader.InstallSet set : sets) {
                if (cancelled) throw new InterruptedIOException("已取消");
                // Never expand untrusted resources.arsc in this process just to
                // decorate a preview. A bounded literal label or package is enough.
                String label = set.parts.get(0).manifest.literalLabel;
                set.label = label == null || label.trim().isEmpty() ? set.pkg : label;
                currentFile = set.label;
                InstallCheck.Report report = InstallCheck.inspect(InstallInspector.candidate(set, checkDevice.sdk),
                        InstallInspector.installed(app, set.pkg), checkDevice);
                required += report.requiredBytes; written += report.apkBytes + report.obbBytes;
                if (report.blocked()) refused.add(set.label);
                for(InstallCheck.Line line:report.lines){
                    if(line.level==InstallCheck.Level.BLOCK)blocks++;
                    else if(line.level==InstallCheck.Level.WARN)warnings++;
                    else if(line.level==InstallCheck.Level.UNKNOWN)unknown++;
                    else continue;
                    focus.append(set.pkg).append(" · ").append(line).append('\n');
                    if(blocks+warnings+unknown<=5)
                        important.append('\n').append(set.pkg).append(" · ").append(line);
                }
                int begin=summary.length();
                summary.append('\n').append(set.label).append('\n').append(set.pkg).append(" · versionCode ")
                        .append(set.version).append("\n").append(set.parts.size()).append(" 个 APK，")
                        .append(String.format(java.util.Locale.ROOT, "%.1f MiB", set.bytes() / 1048576.0));
                if (!set.obbs.isEmpty()) summary.append("，另有 ").append(set.obbs.size()).append(" 个 OBB（不覆盖已有文件）");
                summary.append('\n').append(report.text());
                if (set.pkg.equals(app.getPackageName())) summary.append("更新 Modify 自身时应用可能重启；该项安排在最后。\n");
                checks.add(summary.substring(begin).trim()+"\n\n"+S.get(R.string.ins_usage,
                    InstallCheck.bytes(report.apkBytes),InstallCheck.bytes(report.obbBytes),InstallCheck.bytes(report.requiredBytes)));
            }
            InstallCheck.Line space = InstallCheck.space(required, written, InstallInspector.dataAvailable());
            if(space.level==InstallCheck.Level.BLOCK)blocks++;
            else if(space.level==InstallCheck.Level.WARN)warnings++;
            else if(space.level==InstallCheck.Level.UNKNOWN)unknown++;
            if(space.level!=InstallCheck.Level.OK&&space.level!=InstallCheck.Level.INFO)
                {important.insert(0,"\n"+space);focus.insert(0,space+"\n");}
            issues=focus.toString();
            packageChecks=Collections.unmodifiableList(checks);
            summary.insert(0,S.get(R.string.preflight_totals,blocks,warnings,unknown,InstallCheck.bytes(required))
                    +important+"\n\n");
            summary.append('\n').append(sets.size() > 1 ? "全部项目" : "").append(space).append('\n');
            String refusal = null;
            if (!refused.isEmpty() || space.level == InstallCheck.Level.BLOCK) {
                refusal = (refused.isEmpty() ? "存储空间不足" : "以下项目 Android 会拒绝安装：" + android.text.TextUtils.join("、", refused))
                        + "。已停用安装按钮；请处理标记为“✗ 不能安装”的问题，或移除这些文件后重新选择。";
                summary.append('\n').append(refusal).append('\n');
            }
            if (cancelled) throw new InterruptedIOException("已取消");
            synchronized (this) {
                if (cancelled || active != this) throw new InterruptedIOException("该准备任务已取消或被替换");
                packages = Collections.unmodifiableList(sets); preview = summary.toString(); blocked = refusal; state = State.READY;
                stage = refusal == null ? "准备完成，请核对安装前检查后确认安装" : "安装前检查发现不能安装的项目";
                done = 0; total = -1; notifyUi(true);
            }
        } catch (Exception e) {
            state = State.ERROR; stage = cancelled ? "已取消" : "无法准备安装";
            if (cancelled) append(String.valueOf(e.getMessage()));
            else {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                ArchiveReader reader = activeReader;
                String where = reader != null && reader.currentInput < 0 ? "核对分包关系" : phase;
                append(InstallCheck.failure(failedFile(), where, reason, InstallResult.prepareHint(reason)));
            }
            delete(directory); notifyUi(true);
        }
    }
    private String failedFile() {
        ArchiveReader reader = activeReader; List<String> names = inputNames;
        String file = currentFile;
        if (reader != null) {
            int index = reader.currentInput;
            file = index >= 0 && index < names.size() ? names.get(index) : names.size() == 1 ? names.get(0) : "全部输入文件（分包关系检查）";
        }
        String entry = reader != null && reader.currentInput < 0 ? null : lastEntry;
        return entry == null || file == null || file.isEmpty() ? file : file + " → 压缩包内的 " + entry;
    }

    synchronized void install() {
        if (state != State.READY || packages.isEmpty() || active != this || cancelled) return;
        if (blocked != null) { append(blocked); notifyUi(true); return; }
        if (!Shell.ready()) { append("Shizuku 未连接，请先授权或重新连接。"); notifyUi(true); return; }
        cancelled = false; state = State.INSTALLING; stage = "开始安装"; done = 0; total = -1;
        String serviceError = InstallService.begin(app);
        if (serviceError != null) { foregroundFailed(serviceError); finish(false, "无法启动安装进度服务，未开始安装"); return; }
        notifyUi(true); installNext(0);
    }
    void foregroundFailed(String reason) {
        append("无法启动前台进度服务：" + reason + "。已请求停止；请保持 Modify 在前台后重试。");
        cancel();
    }
    synchronized boolean reserveSystemInstall() {
        if (active != this || cancelled || blocked != null || state != State.READY || packages.size() != 1 || packages.get(0).parts.size() != 1 || !packages.get(0).obbs.isEmpty()) return false;
        state = State.INSTALLING; stage = "等待 Android 系统安装确认"; done = 0; total = -1; notifyUi(true); return true;
    }
    void externalFinished(Shell.Result result) {
        if (result.ok || packages.isEmpty()) append(result.output);
        else append(InstallCheck.failure(packages.get(0).label + "（" + packages.get(0).pkg + "）", "Android 系统安装器",
                result.output, InstallResult.hint(result.output)));
        if (result.ok && !packages.isEmpty()) lastInstalled = packages.get(0).pkg;
        // The durable external lease owns this cache until its journal update
        // succeeds. A failed write must never delete a system installer's input.
        externalId = null; finish(result.ok, result.ok ? "系统安装完成" : "系统安装未确认完成", false);
    }

    private void installNext(int index) {
        if (cancelled || index >= packages.size()) { finish(!cancelled, cancelled ? "已停止后续安装；已完成的项目保留" : "所有项目安装完成"); return; }
        ArchiveReader.InstallSet set = packages.get(index);
        stage = "安装 " + (index + 1) + "/" + packages.size() + "：" + set.label; installStage = null; notifyUi(true);
        ChangeLog.apply(app, set, this, result -> {
            if (result.ok) append(set.pkg + "：安装成功");
            else append(InstallCheck.failure(installFile(set), installPhase(result.output), InstallResult.reason(result.output),
                    InstallResult.hint(result.output)));
            if (!result.ok) { finish(false, "此项安装未确认完成，已停止批次"); return; }
            lastInstalled = set.pkg; importObb(set, 0, () -> installNext(index + 1));
        });
    }
    private void importObb(ArchiveReader.InstallSet set, int index, Runnable next) {
        if (cancelled) { finish(false, "应用已安装，已停止剩余 OBB 导入及后续安装"); return; }
        if (index >= set.obbs.size()) { next.run(); return; }
        ArchiveReader.Obb obb = set.obbs.get(index);
        ChangeLog.apply(app, "导入 OBB " + obb.target, "@file:" + obb.target,
                () -> new ChangeLog.Plan(() -> Shell.importObbNow(obb, this), null), result -> {
                    if (result.ok) append(obb.target + "：" + result.output);
                    else append(InstallCheck.failure(obb.target, "导入 OBB", result.output,
                            "应用本身已安装。确认 Android/obb 可访问且空间足够后，可重新选择安装包导入；同名 OBB 不会被覆盖。"));
                    if (!result.ok) finish(false, "应用已安装，但 OBB 未全部导入；已停止批次");
                    else importObb(set, index + 1, next);
                });
    }
    private String installFile(ArchiveReader.InstallSet set) {
        String file = set.label + "（" + set.pkg + "）";
        String current = installStage;
        java.util.regex.Matcher m = current == null ? null : java.util.regex.Pattern.compile("第 ([0-9]+)/([0-9]+) 个 APK").matcher(current);
        if (m != null && m.find()) {
            int index = Integer.parseInt(m.group(1)) - 1;
            if (index >= 0 && index < set.parts.size()) {
                String split = set.parts.get(index).manifest.split;
                file += "：" + (split.isEmpty() ? "基础 APK" : "分包 " + split);
            }
        }
        return file;
    }
    private String installPhase(String output) {
        String current = installStage;
        if (current == null) return output != null && output.contains("会话") ? "创建安装会话" : "连接 Shizuku／创建安装会话";
        if (current.contains("提交")) return "Android 校验签名并提交安装";
        if (current.contains("写入安装会话")) return "写入安装会话（传输 APK）";
        return current;
    }
    private void finish(boolean success, String text) {
        finish(success, text, true);
    }
    private void finish(boolean success, String text, boolean cleanup) {
        state = success ? State.DONE : State.ERROR; stage = text;
        if (success) { done = 1; total = 1; }
        notifyUi(true);
        if (cleanup) new Thread(() -> delete(directory), "modify-install-cleanup").start();
    }
    static void delete(File file) {
        File[] children = file.listFiles(); if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
