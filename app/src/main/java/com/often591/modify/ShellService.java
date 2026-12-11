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
    private static final long MAX_APK = 4L * 1024 * 1024 * 1024;
    private final java.util.Set<Integer> sessions = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    public ShellService() { /* Old Shizuku may not provide Context; native capability fails closed. */ }
    public ShellService(android.content.Context context) { NativeFiles.init(context); }

    @Override public void destroy() {
        RemoteCapture.shutdown();
        Integer[] pending;
        synchronized (sessions) { pending = sessions.toArray(new Integer[0]); }
        for (int id : pending) execute(new String[]{"/system/bin/pm", "install-abandon", String.valueOf(id)}, null, 0, 5);
        System.exit(0);
    }

    @Override public String fileList(String path, int offset) { return RemoteFiles.list(path, offset); }
    @Override public String fileOperation(String operation, String source, String destination) {
        return RemoteFiles.operation(operation, source, destination);
    }
    @Override public String importObb(String target, ParcelFileDescriptor source, long size) { return RemoteFiles.importObb(target, source, size); }
    @Override public String screenshot(ParcelFileDescriptor output) { return RemoteCapture.screenshot(output); }
    @Override public String record(ParcelFileDescriptor output, int seconds, String token) { return RemoteCapture.record(output, seconds, token); }
    @Override public String stopCapture(String token) { return RemoteCapture.stop(token); }
    @Override public String displayPreview(String token, String kind, String value, String restoreValue) {
        return DisplayWatchdog.preview(token, kind, value, restoreValue);
    }
    @Override public String displayDecision(String token, boolean keep) { return DisplayWatchdog.decide(token, keep); }
    @Override public String displayStatus(String token) { return DisplayWatchdog.status(token); }

    @Override public String installCreate(long totalSize) {
        if (totalSize <= 0 || totalSize > 16L * 1024 * 1024 * 1024) return "-1\n安装包总大小超出范围";
        String result = execute(new String[]{"/system/bin/pm", "install-create", "--user", "0", "-r", "-S", String.valueOf(totalSize)}, null, 0, 30);
        int id = InstallSessionPolicy.sessionId(result);
        if (id >= 0) sessions.add(id);
        return result;
    }

    @Override public String installWrite(int session, String name, ParcelFileDescriptor apk, long size) {
        if (apk == null) return "-1\nAPK 输入为空";
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(apk)) {
            if (!sessions.contains(session) || !InstallSessionPolicy.entryName(name) || size <= 0 || size > MAX_APK)
                return "-1\n安装会话、分包名或大小无效";
            return execute(new String[]{"/system/bin/pm", "install-write", "-S", String.valueOf(size),
                    String.valueOf(session), name, "-"}, input, size, 300);
        } catch (Exception e) { return "-1\n" + e; }
    }

    @Override public String installFinish(int session, boolean commit) {
        if (!sessions.contains(session)) return "-1\n安装会话已失效";
        String result = execute(new String[]{"/system/bin/pm", commit ? "install-commit" : "install-abandon", String.valueOf(session)}, null, 0, 300);
        if (!commit || (result.startsWith("0\n") && InstallResult.confirmed(result.substring(2)))) sessions.remove(session);
        return result;
    }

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
