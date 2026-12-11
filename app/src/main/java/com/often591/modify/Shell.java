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
    private static volatile IShellService service;
    private static Runnable onChange;
    private static boolean binding;
    private static long retryAfter;
    private static int generation;

    static void listen(Runnable r) { onChange = r; }
    static void unlisten(Runnable r) { if (onChange == r) onChange = null; }
    private static void changed() { UI.post(() -> { if (onChange != null) onChange.run(); }); }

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
        binding = true;
        final int token = ++generation;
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
        try {
            Shizuku.bindUserService(new Shizuku.UserServiceArgs(
                    new ComponentName(BuildConfig.APPLICATION_ID, ShellService.class.getName()))
                    .daemon(false).processNameSuffix("shell").version(BuildConfig.VERSION_CODE), connection);
            UI.postDelayed(() -> {
                if (token == generation && binding) {
                    binding = false; retryAfter = SystemClock.elapsedRealtime() + 3000; changed();
                    UI.postDelayed(Shell::changed, 3100);
                }
            }, 15000);
        } catch (RuntimeException e) {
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
