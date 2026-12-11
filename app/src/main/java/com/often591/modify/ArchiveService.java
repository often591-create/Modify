package com.often591.modify;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.system.Os;
import android.system.OsConstants;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Native parsers run only in the private :archive process, never in the UI process. */
public final class ArchiveService extends Service {
    private static final int MAX_SESSIONS = 5;
    private static final class Lease {
        final String token;
        final Map<Integer, ArchiveDecoder.Reader> readers = new LinkedHashMap<>();
        int sequence;
        Lease(String token) { this.token = token; }
    }
    // A terminal state fences begin()/finish() while abort() terminates this process.
    private static final Lease ABORTING = new Lease("");
    private final AtomicReference<Lease> owner = new AtomicReference<>();
    private final Object operationLock = new Object();
    private final LinkedHashSet<String> cancelledOwners = new LinkedHashSet<>();
    private volatile boolean retired;

    private static Bundle ok() { return new Bundle(); }
    private static Bundle error(String message) {
        Bundle result = new Bundle();
        result.putString("error", message == null || message.isEmpty() ? "解压模块返回未知错误" : message);
        return result;
    }
    private static void caller() {
        if (Binder.getCallingUid() != Process.myUid()) throw new SecurityException("Private archive service");
        if (Binder.getCallingPid() == Process.myPid()) throw new SecurityException("Archive service must use a separate process");
    }
    private interface Operation { Bundle run(Lease lease) throws Exception; }
    private Bundle invoke(String token, Operation operation) {
        caller();
        synchronized (operationLock) {
            Lease lease = owner.get();
            if (retired || lease == null || lease == ABORTING || !lease.token.equals(token))
                return error("解压会话已经结束，请重新选择文件");
            try { return operation.run(lease); }
            catch (Exception | LinkageError e) {
                String message = e.getMessage();
                if (message != null && message.length() > 1000) message = message.substring(0, 1000);
                return error("解压失败：" + (message == null ? e.getClass().getSimpleName() : message));
            }
        }
    }
    private static ArchiveDecoder.Reader reader(Lease lease, int session) throws IOException {
        ArchiveDecoder.Reader reader = lease.readers.get(session);
        if (reader == null) throw new IOException("解压会话不存在或已经关闭");
        return reader;
    }
    private void terminate(Lease expected) {
        // Never kill a process now serving a different owner. The CAS also prevents
        // finish() from releasing an old owner and letting a new one enter mid-abort.
        if (expected != null && expected != ABORTING && owner.compareAndSet(expected, ABORTING))
            Process.killProcess(Process.myPid());
    }

    private final IArchiveService.Stub binder = new IArchiveService.Stub() {
        @Override public Bundle begin(String token) {
            caller();
            if (token == null || !token.matches("[0-9a-f]{32}")) return error("解压会话标识无效");
            if (retired) return error("解压模块正在重新启动，请重试");
            Lease lease = new Lease(token);
            synchronized (cancelledOwners) {
                if (cancelledOwners.contains(token)) return error("该解压任务已经取消");
                if (!owner.compareAndSet(null, lease)) return error("上一个解压任务尚未结束，请稍后重试");
            }
            if (retired) { terminate(lease); return error("解压模块已经关闭"); }
            Bundle result = ok(); result.putInt("pid", Process.myPid()); result.putString("owner", token);
            return result;
        }
        @Override public Bundle open(String token, ParcelFileDescriptor source, int format) {
            // AIDL transfers a new descriptor into this process; always close it,
            // including bad tokens and unsupported formats. libarchive reopens
            // /proc/self/fd/N while this descriptor is still alive and owns that fd.
            try (ParcelFileDescriptor descriptor = source) {
                return invoke(token, lease -> {
                    if (descriptor == null || !OsConstants.S_ISREG(Os.fstat(descriptor.getFileDescriptor()).st_mode))
                        throw new IOException("解压来源必须是已复制的普通文件");
                    long length = descriptor.getStatSize();
                    if (length <= 0 || length > ArchivePolicy.MAX_SOURCE) throw new IOException("解压来源大小无效");
                    ArchiveFormat[] formats = ArchiveFormat.values();
                    if (format < 0 || format >= formats.length || formats[format] == ArchiveFormat.ZIP
                            || formats[format] == ArchiveFormat.UNKNOWN) throw new IOException("扩展压缩格式无效");
                    if (lease.readers.size() >= MAX_SESSIONS) throw new IOException("压缩包嵌套超过安全上限");
                    File file = new File("/proc/self/fd/" + descriptor.getFd());
                    if (ArchiveFormat.detect(file) != formats[format]) throw new IOException("压缩包格式在读取前发生变化");
                    ArchiveDecoder.Reader opened = new NativeArchiveDecoder().open(file, formats[format]);
                    int session = ++lease.sequence;
                    lease.readers.put(session, opened);
                    Bundle result = ok(); result.putInt("session", session); return result;
                });
            } catch (IOException e) { return error("无法关闭解压来源：" + e.getMessage()); }
        }
        @Override public Bundle next(String token, int session) {
            return invoke(token, lease -> {
                ArchiveDecoder.Entry entry = reader(lease, session).next();
                Bundle result = ok(); result.putBoolean("present", entry != null);
                if (entry != null) {
                    result.putString("name", entry.name); result.putLong("size", entry.size);
                    result.putBoolean("directory", entry.directory); result.putBoolean("raw", entry.raw);
                }
                return result;
            });
        }
        @Override public Bundle read(String token, int session, int length) {
            return invoke(token, lease -> {
                if (length < 1 || length > 65536) throw new IOException("解压读取大小无效");
                byte[] bytes = new byte[length];
                int count = reader(lease, session).read(bytes, 0, bytes.length);
                Bundle result = ok();
                if (count == -1) result.putBoolean("eof", true);
                else {
                    if (count <= 0 || count > length) throw new IOException("解压器返回异常长度");
                    result.putByteArray("bytes", count == length ? bytes : Arrays.copyOf(bytes, count));
                }
                return result;
            });
        }
        @Override public Bundle close(String token, int session) {
            return invoke(token, lease -> {
                ArchiveDecoder.Reader closed = lease.readers.remove(session);
                if (closed != null) closed.close();
                return ok();
            });
        }
        @Override public Bundle finish(String token) {
            return invoke(token, lease -> {
                IOException failure = null;
                for (ArchiveDecoder.Reader reader : lease.readers.values()) {
                    try { reader.close(); }
                    catch (IOException e) { if (failure == null) failure = e; else failure.addSuppressed(e); }
                }
                lease.readers.clear();
                if (failure != null) throw failure;
                if (!owner.compareAndSet(lease, null)) throw new IOException("解压任务已取消");
                return ok();
            });
        }
        @Override public void abort(String token) {
            caller();
            if (token == null) return;
            Lease lease;
            synchronized (cancelledOwners) {
                cancelledOwners.add(token);
                if (cancelledOwners.size() > 64) cancelledOwners.remove(cancelledOwners.iterator().next());
                lease = owner.get();
            }
            if (lease != null && lease != ABORTING && lease.token.equals(token)) terminate(lease);
        }
    };
    @Override public IBinder onBind(Intent intent) {
        if (owner.get() == null) retired = false;
        return binder;
    }
    @Override public boolean onUnbind(Intent intent) {
        retired = true;
        terminate(owner.get());
        return false;
    }
    @Override public void onDestroy() {
        retired = true;
        terminate(owner.get());
        super.onDestroy();
    }
}
