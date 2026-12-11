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
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY)) {
            Result r = parse(s.install(fd, apk.length()));
            if (r.ok && !InstallResult.confirmed(r.output)) return new Result(false, "系统未返回明确安装成功结果：" + r.output);
            return r;
        } catch (Exception e) { return new Result(false, "安装结果不确定：" + e); }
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
