package com.often591.modify;

import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Bounded user-initiated capture only; never enables secure-surface capture or audio. */
final class RemoteCapture {
    private static final Object LOCK = new Object();
    private static final LinkedHashMap<String,Long> CANCELLED = new LinkedHashMap<>();
    private static Job active;
    private static final class Job {
        final String token;
        volatile Process process;
        volatile boolean cancelled;
        boolean stopSent;
        File file;
        ParcelFileDescriptor backing;
        Set<Integer> priorChildren;
        Job(String token) { this.token = token; }
    }
    private RemoteCapture() {}

    static String screenshot(ParcelFileDescriptor output) {
        if (output == null) return "-1\n没有截图输出流";
        Process process = null;
        ExecutorService io = workers();
        try (OutputStream destination = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
            final Process command = new ProcessBuilder("/system/bin/screencap","-p").start();
            process = command; command.getOutputStream().close();
            Future<String> error = io.submit(() -> readText(command.getErrorStream(),16000));
            Future<Long> transfer = io.submit(() -> {
                try (InputStream source = command.getInputStream()) {
                    byte[] signature = new byte[8]; int position = 0;
                    while (position < signature.length) {
                        int count = source.read(signature,position,signature.length-position);
                        if (count < 0) throw new java.io.IOException("截图没有返回完整 PNG 数据");
                        if (count > 0) position += count;
                    }
                    byte[] png = {(byte)137,80,78,71,13,10,26,10};
                    if (!java.util.Arrays.equals(signature,png)) throw new java.io.IOException("截图返回格式不是 PNG");
                    destination.write(signature);
                    return copy(source,destination,100L*1024*1024) + signature.length;
                }
            });
            if (!command.waitFor(30,TimeUnit.SECONDS)) throw new java.io.IOException("截图超时，已停止");
            String diagnostic = error.get(3,TimeUnit.SECONDS);
            if (command.exitValue() != 0) throw new java.io.IOException("系统拒绝截图：" + diagnostic);
            long count = transfer.get(10,TimeUnit.SECONDS);
            destination.flush();
            return "0\n截图已输出（" + count + " 字节）。安全窗口可能按系统规则显示为空白。";
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return "-1\n截图未完成：" + reason(e) + "。目标文件可能为空或不完整。";
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            io.shutdownNow();
        }
    }

    static String record(ParcelFileDescriptor output,int seconds,String token) {
        if (output == null) return "-1\n没有录屏输出流";
        Job job = new Job(token); ExecutorService io = workers(); boolean acquired = false;
        try (OutputStream destination = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
            if (!CapturePolicy.token(token) || !CapturePolicy.seconds(seconds))
                throw new java.io.IOException("录屏参数无效（时长为 1–180 秒）");
            synchronized (LOCK) {
                prune();
                if (CANCELLED.containsKey(token)) throw new java.io.IOException("录屏已取消，未启动");
                if (active != null) throw new java.io.IOException("已有录屏正在执行");
                active = job; acquired = true;
            }
            // Unlink the temporary inode before recording starts. The encoder and this
            // service keep descriptors, so even a hard process kill leaves no named video.
            File temporary = File.createTempFile(".modify-capture-",".mp4",new File("/data/local/tmp"));
            try {
                Os.chmod(temporary.getAbsolutePath(),0600);
                job.backing = ParcelFileDescriptor.open(temporary,ParcelFileDescriptor.MODE_READ_WRITE);
                Os.unlink(temporary.getAbsolutePath());
                job.file = new File("/proc/"+Os.getpid()+"/fd/"+job.backing.getFd());
            } finally { temporary.delete(); }
            synchronized (LOCK) {
                if (job.cancelled || CANCELLED.containsKey(token)) throw new java.io.IOException("录屏已取消，未启动");
                job.priorChildren = children();
                job.process = new ProcessBuilder("/system/bin/screenrecord","--bit-rate","8000000",
                        "--time-limit",String.valueOf(seconds),job.file.getAbsolutePath()).redirectErrorStream(true).start();
            }
            job.process.getOutputStream().close();
            Future<String> diagnostics = io.submit(() -> readText(job.process.getInputStream(),32000));
            if (!job.process.waitFor(seconds+15L,TimeUnit.SECONDS)) {
                stop(token);
                if (!job.process.waitFor(10,TimeUnit.SECONDS)) job.process.destroyForcibly();
                throw new java.io.IOException("录屏没有按时结束，已停止");
            }
            String diagnostic = diagnostics.get(3,TimeUnit.SECONDS);
            if (job.process.exitValue() != 0 || !CapturePolicy.finalizedMp4(job.file))
                throw new java.io.IOException("系统未生成完整 MP4；可能不支持编码或录制受保护画面。" + diagnostic);
            Future<Long> transfer = io.submit(() -> {
                try (InputStream source = new FileInputStream(job.file)) {
                    return copy(source,destination,CapturePolicy.MAX_RECORDING_BYTES);
                }
            });
            transfer.get(60,TimeUnit.SECONDS);
            destination.flush();
            return "0\n录屏已保存" + (job.cancelled ? "（已按要求提前停止）" : "")
                    + "；无音频，安全窗口可能按系统规则显示为空白。";
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return "-1\n录屏未完成：" + reason(e) + "。目标文件可能为空或不完整。";
        } finally {
            if (job.process != null && job.process.isAlive()) job.process.destroyForcibly();
            io.shutdownNow();
            if (job.backing != null) try { job.backing.close(); } catch (Exception ignored) {}
            if (acquired) synchronized (LOCK) { if (active == job) active = null; }
        }
    }

    static String stop(String token) {
        if (!CapturePolicy.token(token)) return "-1\n无效录屏标识";
        final Job job;
        synchronized (LOCK) {
            prune(); CANCELLED.put(token,System.nanoTime());
            job = active;
            if (job == null || !job.token.equals(token)) return "0\n已取消尚未启动的录屏";
            job.cancelled = true;
            if (job.stopSent) return "0\n停止请求已发送，正在封装 MP4";
            if (job.process != null && job.process.isAlive()) job.stopSent = true;
        }
        Process process = job.process;
        if (process == null || !process.isAlive()) return "0\n录屏已停止或尚未启动";
        try {
            Integer pid = childPid(job);
            if (pid != null && process.isAlive()) {
                Os.kill(pid,OsConstants.SIGINT);
                return "0\n已请求停止，正在封装 MP4";
            }
            process.destroy();
            return "-1\n无法核实录屏进程，已终止自己的子进程；本次视频可能无法完成封装";
        } catch (Exception e) {
            process.destroy();
            return "-1\n停止录屏时发生错误：" + reason(e);
        }
    }

    /** Called from UserService.destroy so an app/service disconnect does not leave a recorder. */
    static void shutdown() {
        Job job;
        synchronized (LOCK) { job = active; }
        if (job == null) return;
        stop(job.token);
        try {
            if (job.process != null && !job.process.waitFor(3,TimeUnit.SECONDS)) job.process.destroyForcibly();
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (job.backing != null) try { job.backing.close(); } catch (Exception ignored) {}
    }

    private static void prune() {
        long now = System.nanoTime();
        java.util.Iterator<Map.Entry<String,Long>> iterator = CANCELLED.entrySet().iterator();
        while (iterator.hasNext()) if (now-iterator.next().getValue() > TimeUnit.MINUTES.toNanos(15)) iterator.remove();
        while (CANCELLED.size() > 128) CANCELLED.remove(CANCELLED.keySet().iterator().next());
    }

    private static Integer childPid(Job job) throws Exception {
        if (job.file == null || job.priorChildren == null) return null;
        Set<Integer> current = children(); if (current == null) return null;
        String self = String.valueOf(Os.getpid());
        for (Integer pid : current) {
            if (job.priorChildren.contains(pid)) continue;
            String value = String.valueOf(pid),cmdline,status;
            try (InputStream input = new FileInputStream("/proc/"+value+"/cmdline")) { cmdline = readText(input,16000); }
            catch (Exception e) { continue; }
            String[] arguments = cmdline.split("\u0000");
            if (arguments.length < 2 || !arguments[0].equals("/system/bin/screenrecord")
                    || !arguments[arguments.length-1].equals(job.file.getAbsolutePath())) continue;
            try (InputStream input = new FileInputStream("/proc/"+value+"/status")) { status = readText(input,32000); }
            boolean own = false;
            for (String line : status.split("\n")) if (line.startsWith("PPid:") && line.substring(5).trim().equals(self)) own = true;
            if (own) return pid;
        }
        return null;
    }

    private static Set<Integer> children() {
        File[] tasks = new File("/proc/self/task").listFiles();
        if (tasks == null || tasks.length > 1024) return null;
        Set<Integer> result = new HashSet<>(); boolean read = false;
        for (File task : tasks) {
            String children;
            try (InputStream input = new FileInputStream(new File(task,"children"))) { children = readText(input,32000); read = true; }
            catch (Exception e) { continue; }
            for (String value : children.trim().split("\\s+")) {
                if (value.matches("[0-9]{1,9}")) result.add(Integer.parseInt(value));
            }
        }
        return read ? result : null;
    }

    private static ExecutorService workers() {
        return Executors.newFixedThreadPool(2,r -> { Thread thread = new Thread(r,"modify-capture-io"); thread.setDaemon(true); return thread; });
    }
    private static long copy(InputStream input,OutputStream output,long limit) throws Exception {
        byte[] buffer = new byte[65536]; long total = 0;
        for (int count; (count=input.read(buffer)) != -1;) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.IOException("传输已中断");
            if (count == 0) continue;
            total += count; if (total > limit) throw new java.io.IOException("输出超过安全大小限制");
            output.write(buffer,0,count);
        }
        return total;
    }
    private static String readText(InputStream input,int limit) throws Exception {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count=stream.read(buffer)) != -1;) {
                int keep = Math.min(count,limit-output.size()); if (keep > 0) output.write(buffer,0,keep);
            }
            return new String(output.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static String reason(Exception error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        String message = cause.getMessage(); return message == null ? cause.getClass().getSimpleName() : message;
    }
}
