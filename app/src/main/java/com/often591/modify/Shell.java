package com.often591.modify;

import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

/** Privileged IPC is serialized off the main thread. Never retry a mutation automatically. */
final class Shell {
    static final class Result {
        final boolean ok;
        final String output;
        /** The service refused before modifying anything (reply code "-2"). */
        final boolean unchanged;
        Result(boolean ok, String output) { this(ok, output, false); }
        private Result(boolean ok, String output, boolean unchanged) {
            this.ok = ok; this.output = output == null ? "" : output; this.unchanged = unchanged;
        }
    }
    static Result refused(String reason){return new Result(false,reason,true);}
    interface Callback { void done(Result r); }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ComponentName COMPONENT = new ComponentName(BuildConfig.APPLICATION_ID, ShellService.class.getName());
    private static final ConnectionWorker CONNECTION = new ConnectionWorker(new ConnectionWorker.Dispatch() {
        public void post(Runnable work) { UI.post(work); }
        public void later(Runnable work, long millis) { UI.postDelayed(work, millis); }
    });
    private static final java.util.Set<Runnable> listeners = new java.util.concurrent.CopyOnWriteArraySet<>();
    private static volatile IShellService service;
    private static volatile int generation;
    /** Identity of the published Shizuku server: 0 = root, 2000 = ADB shell, -1 = not connected. */
    private static volatile int serviceUid = -1;
    private static volatile Snapshot snapshot = new Snapshot(null, false, false, "Shizuku 未启动：请先打开 Shizuku 启动服务");
    // UI-owned lifecycle; activeJob is retained until the RPC really returns.
    private static IBinder knownServer;
    private static Attempt activeJob, bindingAttempt, handleOwner;
    private static long retryAfter, lastProbe;
    // Accessed only by the one connection worker, including after a timeout.
    private static Attempt registered;
    private static final Runnable POLL = () -> { connect(); schedulePoll(); };

    private static final class Snapshot {
        final IBinder server; final boolean running, granted; final String message;
        Snapshot(IBinder server, boolean running, boolean granted, String message) {
            this.server = server; this.running = running; this.granted = granted; this.message = message;
        }
    }
    private static final class Link implements IBinder.DeathRecipient {
        final Attempt owner; final IBinder binder;
        Link(Attempt owner, IBinder binder) { this.owner = owner; this.binder = binder; }
        public void binderDied() { UI.post(() -> lost(owner)); }
        void close() {
            try { binder.unlinkToDeath(this, 0); } catch (RuntimeException ignored) { /* already dead */ }
        }
    }
    private static final class Attempt {
        final int token, requestCode; final IBinder server; final boolean bind;
        final moe.shizuku.server.IShizukuService remote;
        final java.util.concurrent.atomic.AtomicReference<Link> link = new java.util.concurrent.atomic.AtomicReference<>();
        volatile boolean retired, allowed, probed, finished;
        int version, patch, uid;
        final moe.shizuku.server.IShizukuServiceConnection callback = new moe.shizuku.server.IShizukuServiceConnection.Stub() {
            public void connected(IBinder binder) {
                if (binder == null || !valid(Attempt.this)) return;
                Link next = new Link(Attempt.this, binder);
                try { binder.linkToDeath(next, 0); }
                catch (android.os.RemoteException dead) { UI.post(() -> lost(Attempt.this)); return; }
                // An attempt owns one service handle. A duplicate callback must
                // not replace the death link of the handle already published.
                if (!link.compareAndSet(null, next)) { next.close(); return; }
                if (!valid(Attempt.this)) { if (link.compareAndSet(next, null)) next.close(); return; }
                UI.post(() -> publishReady(Attempt.this));
            }
            public void died() { UI.post(() -> lost(Attempt.this)); }
        };
        Attempt(int token, IBinder server, boolean bind, int requestCode) {
            this.token = token; this.server = server; this.bind = bind; this.requestCode = requestCode;
            this.remote = moe.shizuku.server.IShizukuService.Stub.asInterface(server);
        }
        void closeLink() { Link old = link.getAndSet(null); if (old != null) old.close(); }
    }

    static void listen(Runnable r) { listeners.add(r); UI.post(() -> { connect(); schedulePoll(); }); }
    static void unlisten(Runnable r) { listeners.remove(r); if (listeners.isEmpty()) UI.post(() -> UI.removeCallbacks(POLL)); }
    private static void schedulePoll() {
        UI.removeCallbacks(POLL);
        if (!listeners.isEmpty()) UI.postDelayed(POLL, 5000);
    }
    private static void changed() { UI.post(() -> { for (Runnable r : listeners) r.run(); }); }
    private static boolean alive(IBinder binder) {
        try { return binder != null && binder.isBinderAlive(); } catch (RuntimeException dead) { return false; }
    }
    private static boolean valid(Attempt attempt) {
        return !attempt.retired && attempt.token == generation && attempt.server == Shizuku.getBinder();
    }
    private static void clearService() {
        service = null; serviceUid = -1;
        Attempt old = handleOwner; handleOwner = null;
        if (old != null) old.closeLink();
    }
    private static void invalidate(String message) {
        ++generation; bindingAttempt = null; clearService(); lastProbe = 0;
        snapshot = new Snapshot(Shizuku.getBinder(), alive(Shizuku.getBinder()), false, message);
    }
    static {
        Shizuku.addBinderReceivedListenerSticky(() -> UI.post(() -> {
            invalidate("正在检查 Shizuku 连接与授权…"); retryAfter = 0; connect(); changed();
        }));
        Shizuku.addBinderDeadListener(() -> UI.post(() -> {
            invalidate("Shizuku 已断开，请重新启动服务"); retryAfter = 0; changed();
        }));
        Shizuku.addRequestPermissionResultListener((code, result) -> UI.post(() -> {
            invalidate(result == PackageManager.PERMISSION_GRANTED ? "正在连接已授权的 Shizuku…" : "Shizuku 授权未通过");
            retryAfter = 0; connect(); changed();
        }));
    }

    // These UI-facing reads perform no Binder transaction. isBinderAlive only
    // reads local Binder liveness; worker-side checks below authorize operations.
    static boolean running() {
        Snapshot state = snapshot;
        return state.running && state.server == Shizuku.getBinder() && alive(state.server);
    }
    static boolean granted() { return running() && snapshot.granted; }
    /** True only when Shizuku is known to run as root; unknown counts as the restricted ADB shell. */
    static boolean rootServer() { return serviceUid == 0; }

    static boolean ready() {
        IShellService current = service;
        return granted() && current != null && alive(current.asBinder());
    }
    static String connectionMessage() { return snapshot.message; }
    // Stable across status probes; monitor samples use identity only, never this handle for IPC.
    static Object connectionIdentity() { return ready() ? service : null; }

    static void connect() {
        if (Looper.myLooper() != Looper.getMainLooper()) { UI.post(Shell::connect); return; }
        IBinder server = Shizuku.getBinder();
        if (server != knownServer) {
            knownServer = server; retryAfter = 0;
            invalidate(alive(server) ? "正在检查 Shizuku 连接与授权…" : "Shizuku 未启动：请先打开 Shizuku 启动服务");
        }
        if (!alive(server)) {
            if (snapshot.running || service != null) invalidate("Shizuku 未启动：请先打开 Shizuku 启动服务");
            return;
        }
        if (activeJob != null || CONNECTION.busy() || bindingAttempt != null) return;
        long now = SystemClock.elapsedRealtime();
        if (now < retryAfter || (lastProbe != 0 && now - lastProbe < 3000)) return;
        begin(server, !ready(), -1);
    }
    static void requestPermission(int code) {
        if (Looper.myLooper() != Looper.getMainLooper()) { UI.post(() -> requestPermission(code)); return; }
        IBinder server = Shizuku.getBinder();
        if (!alive(server)) { connect(); return; }
        if (activeJob != null || CONNECTION.busy() || bindingAttempt != null) { changed(); return; }
        begin(server, false, code);
    }
    private static void begin(IBinder server, boolean bind, int requestCode) {
        Attempt attempt = new Attempt(++generation, server, bind, requestCode);
        activeJob = attempt;
        if (bind) { clearService(); bindingAttempt = attempt; }
        snapshot = new Snapshot(server, true, snapshot.server == server && snapshot.granted,
                requestCode >= 0 ? "正在请求 Shizuku 授权…" : ready()
                        ? "Shizuku / ADB 权限已就绪" : "正在检查并连接 Shizuku…");
        // Covers both the RPC and a missing asynchronous service callback.
        UI.postDelayed(() -> timeout(attempt), 15000);
        boolean queued = CONNECTION.execute(() -> probeAndConnect(attempt), 15000,
                () -> timeout(attempt), failure -> complete(attempt, failure));
        if (!queued) {
            activeJob = null; invalidate("连接请求仍在等待响应，请稍后重试或重新启动 Shizuku");
            retryAfter = SystemClock.elapsedRealtime() + 3000;
        }
        changed();
    }
    private static void timeout(Attempt attempt) {
        if (!valid(attempt) || (activeJob != attempt && bindingAttempt != attempt)) return;
        attempt.retired = true; attempt.closeLink();
        invalidate("Shizuku 响应超时，界面仍可使用；请停止并重新启动 Shizuku 后重连");
        retryAfter = SystemClock.elapsedRealtime() + 3000; changed();
        // Do not clear activeJob or replace its thread while Binder is blocked.
    }
    private static android.os.Bundle addOptions() {
        android.os.Bundle options = new android.os.Bundle();
        options.putParcelable(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT, COMPONENT);
        options.putBoolean(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_DEBUGGABLE, false);
        options.putInt(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_VERSION_CODE, BuildConfig.VERSION_CODE);
        options.putBoolean(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_DAEMON, false);
        options.putBoolean(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_USE_32_BIT_APP_PROCESS, false);
        options.putString(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_PROCESS_NAME, "shell");
        return options;
    }
    private static android.os.Bundle retireOptions() {
        android.os.Bundle options = new android.os.Bundle();
        options.putParcelable(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT, COMPONENT);
        options.putBoolean(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_REMOVE, false);
        return options;
    }
    @android.annotation.SuppressLint("RestrictedApi")
    private static int localServerPatch() {
        // Pinned API 13.1.5's public local getter is needed to preserve its
        // remove=false compatibility gate; this does not perform a Binder RPC.
        return Shizuku.getServerPatchVersion();
    }
    private static void probeAndConnect(Attempt attempt) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IllegalStateException("禁止在主线程连接 Shizuku");
        if (!valid(attempt)) return;
        attempt.version = attempt.remote.getVersion();
        if (!valid(attempt)) return;
        attempt.uid = attempt.remote.getUid();
        if (attempt.version < 11 || (attempt.uid != 2000 && attempt.uid != 0))
            throw new IllegalStateException("Shizuku 版本或服务身份不受支持");
        if (!valid(attempt)) return;
        attempt.patch = localServerPatch();
        attempt.allowed = attempt.remote.checkSelfPermission(); // Bypass the SDK's cached true value.
        attempt.probed = true;
        if (!valid(attempt)) return;
        if (attempt.requestCode >= 0) {
            if (!attempt.allowed) attempt.remote.requestPermission(attempt.requestCode);
            return;
        }
        if (!attempt.allowed || !attempt.bind) return;
        // Raw public AIDL avoids 13.1.5's unsynchronized UI callback HashSet.
        // The same worker retires only its own previous callback, never from a
        // stale callback. On old servers, remove=false must not destroy a service.
        if (registered != null) {
            Attempt previous = registered; previous.retired = true; previous.closeLink();
            if (previous.server == attempt.server && alive(previous.server)) {
                if (!(previous.version >= 14 || (previous.version == 13 && previous.patch >= 4)))
                    throw new IllegalStateException("当前 Shizuku 版本不能安全清理旧连接，请重新启动或更新 Shizuku");
                previous.remote.removeUserService(previous.callback, retireOptions());
            }
            registered = null;
        }
        if (!valid(attempt)) return;
        registered = attempt;
        attempt.remote.addUserService(attempt.callback, addOptions());
    }
    private static void complete(Attempt attempt, Throwable failure) {
        if (activeJob == attempt) activeJob = null;
        if (!valid(attempt)) { attempt.closeLink(); connect(); changed(); return; }
        attempt.finished = true; lastProbe = SystemClock.elapsedRealtime();
        if (failure != null || !attempt.probed) {
            String detail = failure == null ? "连接已失效" : failure.getClass().getSimpleName() + ": " + failure.getMessage();
            if (detail.length() > 240) detail = detail.substring(0, 240);
            attempt.retired = true; attempt.closeLink();
            invalidate("Shizuku 连接未完成：" + detail);
            retryAfter = SystemClock.elapsedRealtime() + 3000;
        } else if (!attempt.allowed) {
            bindingAttempt = null; clearService();
            retryAfter = SystemClock.elapsedRealtime() + 3000;
            snapshot = new Snapshot(attempt.server, true, false,
                    attempt.requestCode >= 0 ? "已请求授权，请在 Shizuku 提示中确认" : "Shizuku 已启动，尚未授权");
        } else {
            snapshot = new Snapshot(attempt.server, true, true, "Shizuku 已授权，正在连接命令服务…");
            if (attempt.bind) publishReady(attempt);
            else if (ready()) snapshot = new Snapshot(attempt.server, true, true, "Shizuku / ADB 权限已就绪");
            else { lastProbe = 0; UI.post(Shell::connect); }
        }
        changed();
    }
    private static void publishReady(Attempt attempt) {
        if (!valid(attempt) || !attempt.finished || !attempt.allowed || bindingAttempt != attempt) return;
        Link link = attempt.link.get();
        if (link == null) return;
        if (!alive(link.binder)) { lost(attempt); return; }
        service = IShellService.Stub.asInterface(link.binder); handleOwner = attempt; bindingAttempt = null;
        serviceUid = attempt.uid;
        snapshot = new Snapshot(attempt.server, true, true, "Shizuku / ADB 权限已就绪");
        changed();
    }
    private static void lost(Attempt attempt) {
        if (handleOwner != attempt && bindingAttempt != attempt) return;
        attempt.retired = true; attempt.closeLink();
        invalidate("Shizuku 命令服务已断开，正在等待重新连接…");
        retryAfter = SystemClock.elapsedRealtime() + 1000; changed();
    }

    /** Every privileged operation rechecks the live server permission off UI. */
    private static boolean freshReady(IShellService expected) {
        if (Looper.myLooper() == Looper.getMainLooper()) return false;
        Snapshot before = snapshot; IBinder server = Shizuku.getBinder();
        if (expected == null || expected != service || server != before.server || !before.granted
                || !alive(server) || !alive(expected.asBinder())) return false;
        try {
            boolean allowed = moe.shizuku.server.IShizukuService.Stub.asInterface(server).checkSelfPermission();
            if (!allowed) UI.post(() -> {
                if (expected == service && server == Shizuku.getBinder()) {
                    invalidate("Shizuku 授权已撤销，请重新授权"); retryAfter = 0; changed();
                }
            });
            return allowed && expected == service && server == Shizuku.getBinder()
                    && alive(server) && alive(expected.asBinder());
        } catch (Exception failure) {
            UI.post(() -> {
                if (expected == service && server == Shizuku.getBinder()) {
                    invalidate("无法核实 Shizuku 授权，请重新连接"); retryAfter = 0; changed();
                }
            });
            return false;
        }
    }

    static void run(Callback cb, String... cmd) {
        IO.execute(() -> {
            Result r = runNow(cmd);
            UI.post(() -> cb.done(r));
        });
    }

    static Result runNow(String... cmd) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程执行指令");
        IShellService s = service;
        if (s == null || !freshReady(s)) return new Result(false, "Shizuku 未连接或授权已失效");
        if (cmd == null || cmd.length == 0) return new Result(false, "空指令");
        try { return parse(s.run(cmd)); }
        catch (Exception e) {
            UI.post(() -> { if (service == s && !ready()) { clearService(); changed(); } });
            return new Result(false, "指令执行结果不确定：" + e);
        }
    }

    private interface RemoteCall { String call(IShellService service) throws Exception; }
    private static Result call(RemoteCall work) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程执行指令");
        IShellService s = service;
        if (s == null || !freshReady(s)) return new Result(false, "Shizuku 未连接或授权已失效");
        if (!ChangeLog.primaryUser()) return new Result(false, "当前仅支持主用户");
        try { return parse(work.call(s)); }
        catch (Exception e) { UI.post(Shell::changed); return new Result(false, "指令结果不确定：" + e); }
    }
    static Result fileListNow(String path, int offset) { return call(s -> s.fileList(path, offset)); }
    static Result fileListNow(String path) { return fileListNow(path, 0); }
    static Result fileOperationNow(String op, String source, String destination) { return call(s -> s.fileOperation(op, source, destination)); }
    static Result displayDecisionNow(String token, boolean keep) { return call(s -> s.displayDecision(token, keep)); }
    static Result displayStatusNow(String token) { return call(s -> s.displayStatus(token)); }

    interface TransferProgress { void update(long done, long total, String stage); boolean cancelled(); }

    static Result installSetNow(java.util.List<File> apks, TransferProgress progress) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程安装");
        IShellService s = service;
        if (s == null || !freshReady(s)) return new Result(false, "Shizuku 未连接或授权已失效");
        long total = 0;
        for (File f : apks) {
            if (!f.isFile() || f.length() <= 0 || f.length() > 4L*1024*1024*1024) return new Result(false, "APK 文件无效或过大");
            total += f.length();
        }
        if (apks.isEmpty() || apks.size() > 256 || total > 16L*1024*1024*1024) return new Result(false, "安装包数量或大小超出限制");
        int session = -1; boolean committed = false;
        try {
            if (progress.cancelled()) return new Result(false, "已取消，未开始安装");
            String create = s.installCreate(total);
            session = InstallSessionPolicy.sessionId(create);
            if (session < 0) return new Result(false, "无法创建安装会话：" + parse(create).output);
            long completed = 0;
            for (int i = 0; i < apks.size(); i++) {
                if (progress.cancelled()) return new Result(false, "已取消，正在放弃尚未提交的安装会话");
                File file = apks.get(i);
                Result write = writeSession(s, session, "part" + i + ".apk", file, completed, total, progress,
                        "写入安装会话：第 " + (i + 1) + "/" + apks.size() + " 个 APK");
                if (!write.ok) return write;
                completed += file.length();
            }
            if (progress.cancelled()) return new Result(false, "已取消，安装会话未提交");
            if (!freshReady(s)) return new Result(false, "Shizuku 授权已失效，安装会话未提交");
            progress.update(total, total, "系统正在校验签名并提交安装，请稍候");
            Result result = parse(s.installFinish(session, true));
            committed = result.ok && InstallResult.confirmed(result.output);
            return committed ? new Result(true, "Success") : new Result(false, "安装未确认成功：" + result.output);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Result(false, "安装结果不确定，请核对应用状态：" + e);
        } finally {
            if (session >= 0 && !committed && freshReady(s)) {
                try { s.installFinish(session, false); } catch (Exception ignored) { /* journal remains uncertain */ }
            }
        }
    }

    private static Result writeSession(IShellService s, int session, String name, File file,
                                       long completed, long total, TransferProgress progress, String stage) {
        if (!freshReady(s)) return new Result(false, "Shizuku 授权已失效，未写入安装会话");
        ParcelFileDescriptor[] pipe = null;
        ExecutorService transfer = Executors.newSingleThreadExecutor();
        Future<?> producer = null;
        try {
            pipe = ParcelFileDescriptor.createReliablePipe();
            final ParcelFileDescriptor write = pipe[1];
            final long size = file.length();
            producer = transfer.submit(() -> {
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(write);
                     InputStream in = new FileInputStream(file)) {
                    byte[] buf = new byte[65536]; long sent = 0;
                    while (sent < size) {
                        if (progress.cancelled()) throw new java.io.InterruptedIOException("用户取消传输");
                        int n = in.read(buf, 0, (int)Math.min(buf.length, size - sent));
                        if (n < 0) throw new java.io.EOFException("APK 提前结束");
                        if (n == 0) continue;
                        out.write(buf, 0, n); sent += n;
                        progress.update(completed + sent, total, stage);
                    }
                    if (in.read() != -1) throw new java.io.IOException("APK 大小发生变化");
                }
                return null;
            });
            Result r;
            try (ParcelFileDescriptor read = pipe[0]) { r = parse(s.installWrite(session, name, read, size)); }
            if (!r.ok) return r;
            producer.get(5, TimeUnit.SECONDS);
            return r;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Result(false, "APK 传输失败：" + e);
        } finally {
            if (pipe != null) for (ParcelFileDescriptor fd : pipe) try { fd.close(); } catch (Exception ignored) {}
            if (producer != null) producer.cancel(true);
            transfer.shutdownNow();
        }
    }

    static Result importObbNow(File file, String target, TransferProgress progress) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程导入");
        IShellService s = service;
        if (s == null || !freshReady(s) || !ChangeLog.primaryUser()) return new Result(false, "Shizuku 未连接或用户不受支持");
        ParcelFileDescriptor[] pipe = null; Future<?> producer = null;
        ExecutorService transfer = Executors.newSingleThreadExecutor();
        try {
            pipe = ParcelFileDescriptor.createReliablePipe(); final ParcelFileDescriptor write = pipe[1];
            long size = file.length();
            producer = transfer.submit(() -> {
                try (InputStream in = new FileInputStream(file); OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(write)) {
                    long copied = 0; byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) != -1;) {
                        if (progress.cancelled()) throw new java.io.InterruptedIOException("用户取消导入");
                        out.write(buffer, 0, n); copied += n; progress.update(copied, size, "导入 OBB 数据");
                    }
                    if (copied != size) throw new java.io.IOException("OBB 大小改变");
                }
                return null;
            });
            Result r;
            try (ParcelFileDescriptor read = pipe[0]) {
                if (!freshReady(s)) return new Result(false, "Shizuku 授权已失效，未导入 OBB");
                r = parse(s.importObb(target, read, size));
            }
            if (!r.ok) return r;
            producer.get(5, TimeUnit.SECONDS); return r;
        } catch (Exception e) { return new Result(false, "OBB 导入结果待确认：" + e); }
        finally {
            if (pipe != null) for (ParcelFileDescriptor fd : pipe) try { fd.close(); } catch (Exception ignored) {}
            if (producer != null) producer.cancel(true); transfer.shutdownNow();
        }
    }

    static Result stopCaptureNow(String token) { return call(s -> s.stopCapture(token)); }

    static Result captureNow(android.content.Context app, android.net.Uri destination, int seconds, String token) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程录制");
        IShellService s = service;
        if (s == null || !freshReady(s) || !ChangeLog.primaryUser()) return new Result(false, "Shizuku 未连接或用户不受支持");
        ParcelFileDescriptor[] pipe = null; Future<Long> consumer = null;
        ExecutorService transfer = Executors.newSingleThreadExecutor();
        try {
            OutputStream destinationStream = app.getContentResolver().openOutputStream(destination, "wt");
            if (destinationStream == null) return new Result(false, "无法打开保存目标");
            try {
                pipe = ParcelFileDescriptor.createReliablePipe(); final ParcelFileDescriptor read = pipe[0];
                consumer = transfer.submit(() -> {
                    long copied = 0;
                    try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(read); OutputStream out = destinationStream) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = in.read(buffer)) != -1;) {
                            copied += n;
                            if (copied > 4L*1024*1024*1024) throw new java.io.IOException("录制输出超过安全上限");
                            out.write(buffer, 0, n);
                        }
                    }
                    return copied;
                });
            } catch (Exception e) { destinationStream.close(); throw e; }
            Result r;
            try (ParcelFileDescriptor write = pipe[1]) {
                if (!freshReady(s)) return new Result(false, "Shizuku 授权已失效，未开始录制");
                r = parse(seconds == 0 ? s.screenshot(write) : s.record(write, seconds, token));
            }
            long bytes = consumer.get(15, TimeUnit.SECONDS);
            if (!r.ok) return r;
            return bytes > 0 ? new Result(true, "已保存，" + bytes + " 字节。" + r.output) : new Result(false, "系统没有输出内容，文件为空");
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Result(false, "保存未确认完成，文件可能不完整：" + e);
        } finally {
            if (pipe != null) for (ParcelFileDescriptor fd : pipe) try { fd.close(); } catch (Exception ignored) {}
            if (consumer != null) consumer.cancel(true); transfer.shutdownNow();
        }
    }

    static Result installNow(File apk) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程安装");
        IShellService s = service;
        if (s == null || !freshReady(s)) return new Result(false, "Shizuku 未连接或授权已失效");
        if (apk == null || !apk.isFile() || apk.length() <= 0) return new Result(false, "APK 文件无效");
        // Pass a pipe, not a private app-data file descriptor, across the UID boundary.
        // The app reads its own file; the shell service receives only the selected APK bytes.
        final long size = apk.length();
        ExecutorService transfer = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "modify-apk-transfer");
            t.setDaemon(true);
            return t;
        });
        ParcelFileDescriptor[] pipe = null;
        Future<?> producer = null;
        try {
            pipe = ParcelFileDescriptor.createPipe();
            final ParcelFileDescriptor write = pipe[1];
            producer = transfer.submit(() -> {
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(write);
                     InputStream in = new FileInputStream(apk)) {
                    byte[] buf = new byte[65536];
                    long left = size;
                    while (left > 0) {
                        int n = in.read(buf, 0, (int)Math.min(left, buf.length));
                        if (n < 0) throw new java.io.EOFException("APK 文件提前结束");
                        if (n == 0) continue;
                        out.write(buf, 0, n);
                        left -= n;
                    }
                    if (in.read() != -1) throw new java.io.IOException("APK 大小已变化");
                }
                return null;
            });
            Result result;
            try (ParcelFileDescriptor read = pipe[0]) {
                if (!freshReady(s)) return new Result(false, "Shizuku 授权已失效，未开始安装");
                result = parse(s.install(read, size));
            }
            if (!result.ok) return result;
            producer.get(3, TimeUnit.SECONDS);
            if (!InstallResult.confirmed(result.output))
                return new Result(false, "系统未返回明确安装成功结果：" + result.output);
            return result;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            UI.post(Shell::changed);
            return new Result(false, "APK 传输或安装结果不确定：" + e);
        } finally {
            if (pipe != null) {
                for (ParcelFileDescriptor fd : pipe) {
                    try { fd.close(); } catch (Exception ignored) {}
                }
            }
            if (producer != null) producer.cancel(true);
            transfer.shutdownNow();
        }
    }

    static Result parse(String raw) {
        if (raw == null) return new Result(false, "服务返回空结果");
        int i = raw.indexOf('\n');
        if (i <= 0) return new Result(false, "服务返回格式错误");
        String out = raw.substring(i + 1).trim();
        String lower = out.toLowerCase(java.util.Locale.ROOT);
        String code = raw.substring(0, i);
        return new Result(code.equals("0") &&
                !lower.startsWith("failure") && !lower.startsWith("error:") &&
                !lower.startsWith("exception"), out, code.equals("-2"));
    }

    static void background(Runnable r) { IO.execute(r); }
    static void ui(Runnable r) { UI.post(r); }
}
