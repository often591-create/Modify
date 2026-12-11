package com.often591.modify;

import android.content.ComponentName;
import android.content.ServiceConnection;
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
        Result(boolean ok, String output) {
            this.ok = ok; this.output = output == null ? "" : output;
        }
    }
    interface Callback { void done(Result r); }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Shizuku.UserServiceArgs USER_SERVICE_ARGS = new Shizuku.UserServiceArgs(
            new ComponentName(BuildConfig.APPLICATION_ID, ShellService.class.getName()))
            .daemon(false).processNameSuffix("shell").version(BuildConfig.VERSION_CODE);
    private static volatile IShellService service;
    private static final java.util.Set<Runnable> listeners = new java.util.concurrent.CopyOnWriteArraySet<>();
    // Main-thread owned. Keep failed registrations until cleanup succeeds: API
    // 13.1.5 adds the callback before its bind RPC, even when that RPC throws.
    private static ServiceConnection registeredConnection;
    private static boolean binding;
    private static long retryAfter;
    private static int generation;

    static void listen(Runnable r) { listeners.add(r); }
    static void unlisten(Runnable r) { listeners.remove(r); }
    private static void changed() { UI.post(() -> { for (Runnable r : listeners) r.run(); }); }

    static {
        Shizuku.addBinderReceivedListenerSticky(() -> UI.post(() -> {
            retryAfter = 0; connect(); changed();
        }));
        Shizuku.addBinderDeadListener(() -> UI.post(() -> {
            ++generation; binding = false; service = null; retryAfter = 0; changed();
        }));
    }

    static boolean running() {
        try { return Shizuku.pingBinder(); } catch (RuntimeException e) { return false; }
    }
    static boolean granted() {
        try {
            return running() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) { return false; }
    }
    static boolean ready() {
        IShellService s = service;
        try { return granted() && s != null && s.asBinder().pingBinder(); }
        catch (RuntimeException e) { return false; }
    }

    static void connect() {
        if (Looper.myLooper() != Looper.getMainLooper()) { UI.post(Shell::connect); return; }
        if (!granted() || ready() || binding || SystemClock.elapsedRealtime() < retryAfter) return;
        service = null;
        final int token = ++generation;
        if (registeredConnection != null) {
            try {
                // API 13.1.5 clears ALL callbacks for these args, ignoring the
                // connection argument. Retire only before a new bind, never from
                // a stale callback. remove=false does not destroy the service.
                Shizuku.unbindUserService(USER_SERVICE_ARGS, registeredConnection, false);
                registeredConnection = null;
            } catch (RuntimeException e) {
                // A dead/revoked server may prevent even local API cleanup. Do
                // not keep allocating callbacks while the old one is retained.
                retryAfter = SystemClock.elapsedRealtime() + 3000; changed();
                UI.postDelayed(Shell::changed, 3100);
                return;
            }
        }
        binding = true;
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder b) {
                UI.post(() -> {
                    if (token != generation) return;
                    binding = false;
                    service = b != null && granted() ? IShellService.Stub.asInterface(b) : null;
                    if (service == null) {
                        retryAfter = SystemClock.elapsedRealtime() + 3000;
                        UI.postDelayed(Shell::changed, 3100);
                    }
                    changed();
                });
            }
            @Override public void onServiceDisconnected(ComponentName n) {
                UI.post(() -> {
                    if (token != generation) return;
                    binding = false; service = null;
                    retryAfter = SystemClock.elapsedRealtime() + 3000;
                    changed(); UI.postDelayed(Shell::changed, 3100);
                });
            }
        };
        registeredConnection = connection;
        try {
            Shizuku.bindUserService(USER_SERVICE_ARGS, connection);
            UI.postDelayed(() -> {
                if (token == generation && binding) {
                    ++generation;
                    binding = false; retryAfter = SystemClock.elapsedRealtime() + 3000; changed();
                    UI.postDelayed(Shell::changed, 3100);
                }
            }, 15000);
        } catch (RuntimeException e) {
            ++generation;
            binding = false; retryAfter = SystemClock.elapsedRealtime() + 3000; changed();
            UI.postDelayed(Shell::changed, 3100);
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
        if (s == null || !ready()) return new Result(false, "Shizuku 未连接或授权已失效");
        if (cmd == null || cmd.length == 0) return new Result(false, "空指令");
        try { return parse(s.run(cmd)); }
        catch (Exception e) {
            UI.post(() -> { if (!ready()) { service = null; changed(); } });
            return new Result(false, "指令执行结果不确定：" + e);
        }
    }

    private interface RemoteCall { String call(IShellService service) throws Exception; }
    private static Result call(RemoteCall work) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程执行指令");
        IShellService s = service;
        if (s == null || !ready()) return new Result(false, "Shizuku 未连接或授权已失效");
        if (!ChangeLog.primaryUser()) return new Result(false, "当前仅支持主用户");
        try { return parse(work.call(s)); }
        catch (Exception e) { UI.post(Shell::changed); return new Result(false, "指令结果不确定：" + e); }
    }
    static Result fileListNow(String path, int offset) { return call(s -> s.fileList(path, offset)); }
    static Result fileListNow(String path) { return fileListNow(path, 0); }
    static Result fileOperationNow(String op, String source, String destination) { return call(s -> s.fileOperation(op, source, destination)); }
    static Result displayPreviewNow(String token, String kind, String value, String restore) { return call(s -> s.displayPreview(token, kind, value, restore)); }
    static Result displayDecisionNow(String token, boolean keep) { return call(s -> s.displayDecision(token, keep)); }
    static Result displayStatusNow(String token) { return call(s -> s.displayStatus(token)); }

    interface TransferProgress { void update(long done, long total, String stage); boolean cancelled(); }

    static Result installSetNow(java.util.List<File> apks, TransferProgress progress) {
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(false, "禁止在主线程安装");
        IShellService s = service;
        if (s == null || !ready()) return new Result(false, "Shizuku 未连接或授权已失效");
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
                Result write = writeSession(s, session, "part" + i + ".apk", file, completed, total, progress);
                if (!write.ok) return write;
                completed += file.length();
            }
            if (progress.cancelled()) return new Result(false, "已取消，安装会话未提交");
            progress.update(total, total, "系统正在校验签名并提交安装，请稍候");
            Result result = parse(s.installFinish(session, true));
            committed = result.ok && InstallResult.confirmed(result.output);
            return committed ? new Result(true, "Success") : new Result(false, "安装未确认成功：" + result.output);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Result(false, "安装结果不确定，请核对应用状态：" + e);
        } finally {
            if (session >= 0 && !committed) {
                try { s.installFinish(session, false); } catch (Exception ignored) { /* journal remains uncertain */ }
            }
        }
    }

    private static Result writeSession(IShellService s, int session, String name, File file,
                                       long completed, long total, TransferProgress progress) {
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
                        progress.update(completed + sent, total, "写入安装会话");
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
        if (s == null || !ready() || !ChangeLog.primaryUser()) return new Result(false, "Shizuku 未连接或用户不受支持");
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
            try (ParcelFileDescriptor read = pipe[0]) { r = parse(s.importObb(target, read, size)); }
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
        if (s == null || !ready() || !ChangeLog.primaryUser()) return new Result(false, "Shizuku 未连接或用户不受支持");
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
            try (ParcelFileDescriptor write = pipe[1]) { r = parse(seconds == 0 ? s.screenshot(write) : s.record(write, seconds, token)); }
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
        if (s == null || !ready()) return new Result(false, "Shizuku 未连接或授权已失效");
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
        return new Result(raw.substring(0, i).equals("0") &&
                !lower.startsWith("failure") && !lower.startsWith("error:") &&
                !lower.startsWith("exception"), out);
    }

    static void background(Runnable r) { IO.execute(r); }
    static void ui(Runnable r) { UI.post(r); }
}
