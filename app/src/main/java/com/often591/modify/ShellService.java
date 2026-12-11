package com.often591.modify;

import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Shizuku UserService. Commands use argv, not shell-string interpolation. */
public class ShellService extends IShellService.Stub {
    private static final int LIMIT = 200_000;
    private static final long MAX_APK = 1024L * 1024 * 1024;

    @Override public void destroy() { System.exit(0); }

    @Override public String run(String[] cmd) {
        if (cmd == null || cmd.length == 0) return "-1\n空指令";
        for (String arg : cmd) if (arg == null) return "-1\n无效参数";
        return execute(cmd, null, 0, 30);
    }

    @Override public String install(ParcelFileDescriptor apk, long size) {
        if (apk == null) return "-1\nAPK 文件无效";
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(apk)) {
            if (size <= 0 || size > MAX_APK) return "-1\nAPK 大小超出限制";
            return execute(new String[]{"/system/bin/pm", "install", "--user", "0", "-r", "-S", String.valueOf(size), "-"},
                    in, size, 180);
        } catch (Exception e) { return "-1\n" + e; }
    }

    private static String execute(String[] cmd, InputStream input, long size, int seconds) {
        Process process = null;
        ExecutorService threads = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "modify-shell-io");
            t.setDaemon(true);
            return t;
        });
        try {
            final Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            process = p;
            Future<String> reader = threads.submit(() -> {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                boolean truncated = false;
                try (InputStream in = p.getInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) != -1;) {
                        int keep = Math.min(n, LIMIT - out.size());
                        if (keep > 0) out.write(buf, 0, keep);
                        if (keep < n) truncated = true;
                    }
                }
                return out.toString("UTF-8") + (truncated ? "\n[输出已截断]" : "");
            });
            Future<?> writer = threads.submit(() -> {
                try (OutputStream out = p.getOutputStream()) {
                    if (input != null) {
                        byte[] buf = new byte[65536];
                        long left = size;
                        while (left > 0) {
                            int n = input.read(buf, 0, (int)Math.min(buf.length, left));
                            if (n < 0) throw new java.io.EOFException("APK 内容不足");
                            if (n == 0) continue;
                            out.write(buf, 0, n);
                            left -= n;
                        }
                        if (input.read() != -1) throw new java.io.IOException("APK 大小发生变化");
                    }
                }
                return null;
            });
            if (!p.waitFor(seconds, TimeUnit.SECONDS)) throw new TimeoutException("指令超时，结果可能不确定");
            String output = reader.get(3, TimeUnit.SECONDS);
            try { writer.get(3, TimeUnit.SECONDS); }
            catch (Exception e) {
                if (p.exitValue() == 0) throw e;
            }
            return p.exitValue() + "\n" + output;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return "-1\n" + e;
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            threads.shutdownNow();
        }
    }
}
