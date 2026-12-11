package com.often591.modify;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

/** 所有二级指令都从这里走。 */
final class Shell {
    static final class Result {
        final boolean ok; final String output;
        Result(boolean ok, String output) { this.ok = ok; this.output = output; }
    }
    interface Callback { void done(Result r); }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static IShellService service;
    private static Runnable onChange;

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = IShellService.Stub.asInterface(b); changed();
        }
        @Override public void onServiceDisconnected(ComponentName n) { service = null; changed(); }
    };

    static void listen(Runnable r) { onChange = r; }
    private static void changed() { if (onChange != null) UI.post(onChange); }

    static boolean running() { return Shizuku.pingBinder(); }
    static boolean granted() {
        return running() && !Shizuku.isPreV11()
                && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }
    static boolean ready() { return service != null && running(); }

    static void connect() {
        if (!granted() || ready()) return;
        Shizuku.bindUserService(new Shizuku.UserServiceArgs(
                new ComponentName(BuildConfig.APPLICATION_ID, ShellService.class.getName()))
                .daemon(false).processNameSuffix("shell").version(BuildConfig.VERSION_CODE),
                CONNECTION);
    }

    static void run(Callback cb, String... cmd) {
        IO.execute(() -> {
            Result r = runNow(cmd);
            UI.post(() -> cb.done(r));
        });
    }

    /** 只能在背景线程呼叫。 */
    static Result runNow(String... cmd) {
        IShellService s = service;
        if (s == null) return new Result(false, "Shizuku 未连接");
        try {
            return parse(s.run(cmd));
        } catch (Exception e) {
            return new Result(false, e.toString());
        }
    }

    static void install(File apk, Callback cb) {
        IO.execute(() -> {
            Result r;
            IShellService s = service;
            if (s == null) {
                r = new Result(false, "Shizuku 未连接");
            } else {
                try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(
                        apk, ParcelFileDescriptor.MODE_READ_ONLY)) {
                    r = parse(s.install(fd, apk.length()));
                } catch (Exception e) {
                    r = new Result(false, e.toString());
                }
            }
            Result done = r;
            UI.post(() -> cb.done(done));
        });
    }

    private static Result parse(String raw) {
        int i = raw.indexOf('\n');
        String out = raw.substring(i + 1).trim();
        return new Result(raw.substring(0, i).equals("0") && !out.startsWith("Failure"), out);
    }

    static void background(Runnable r) { IO.execute(r); }
    static void ui(Runnable r) { UI.post(r); }
}
