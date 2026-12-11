package com.often591.modify;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Bounded IPC adapter that isolates native parsing errors from Modify's UI process. */
final class RemoteArchiveDecoder implements ArchiveDecoder, AutoCloseable {
    private static final long BIND_TIMEOUT_MS = 10000, RPC_TIMEOUT_MS = 30000;
    // A stuck Binder call cannot grow an unbounded collection of worker threads.
    private static final ThreadPoolExecutor RPC = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), runnable -> {
                Thread thread = new Thread(runnable, "modify-archive-ipc"); thread.setDaemon(true); return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private final Context context;
    private final ArchiveReader.Progress progress;
    private final long rpcTimeoutMs;
    private final String owner = UUID.randomUUID().toString().replace("-", "");
    private final CountDownLatch connected = new CountDownLatch(1);
    private volatile IArchiveService remote;
    private volatile IOException connectionFailure;
    private volatile boolean cancelled, closed, aborted;
    private boolean bound, began;
    private int processId;
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (closed) return;
            remote = IArchiveService.Stub.asInterface(binder); connected.countDown();
        }
        @Override public void onServiceDisconnected(ComponentName name) { disconnected(); }
        @Override public void onBindingDied(ComponentName name) { disconnected(); }
        @Override public void onNullBinding(ComponentName name) { disconnected(); }
        private void disconnected() {
            connectionFailure = new IOException("扩展解压进程已停止；文件可能损坏、过于复杂或设备内存不足，请重新选择文件");
            connected.countDown();
        }
    };

    RemoteArchiveDecoder(Context context, ArchiveReader.Progress progress) {
        this(context, progress, RPC_TIMEOUT_MS);
    }
    // A shorter bounded deadline permits a real stopped-process instrumentation
    // regression without making the production 30-second timeout configurable.
    RemoteArchiveDecoder(Context context, ArchiveReader.Progress progress, long rpcTimeoutMs) {
        if (rpcTimeoutMs < 100 || rpcTimeoutMs > RPC_TIMEOUT_MS) throw new IllegalArgumentException("RPC timeout");
        this.context = context.getApplicationContext(); this.progress = progress; this.rpcTimeoutMs = rpcTimeoutMs;
    }
    /** Safe from UI callbacks: the worker notices within 100 ms and aborts its own lease. */
    void cancel() { cancelled = true; }
    int processId() { return processId; }
    private static void workerOnly() throws IOException {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("解压必须在后台线程执行");
    }
    private boolean stopping() { return cancelled || progress.cancelled() || Thread.currentThread().isInterrupted(); }
    private void check() throws IOException {
        if (closed || aborted) throw new IOException("解压会话已经结束");
        if (stopping()) { abort(); throw new InterruptedIOException("已取消解压"); }
        if (connectionFailure != null) { abort(); throw connectionFailure; }
    }
    private void connect() throws IOException {
        workerOnly(); check();
        if (began) return;
        if (!bound) {
            try { bound = context.bindService(new Intent(context, ArchiveService.class), connection, Context.BIND_AUTO_CREATE); }
            catch (RuntimeException e) { throw new IOException("无法启动独立解压进程", e); }
            if (!bound) throw new IOException("设备拒绝启动独立解压进程");
        }
        long deadline = SystemClock.elapsedRealtime() + BIND_TIMEOUT_MS;
        try {
            while (!connected.await(100, TimeUnit.MILLISECONDS)) {
                check();
                if (SystemClock.elapsedRealtime() >= deadline) { abort(); throw new IOException("启动解压进程超过 10 秒，请重试"); }
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); abort(); throw new InterruptedIOException("已停止连接解压进程"); }
        check();
        IArchiveService service = remote;
        if (service == null) throw new IOException("解压进程没有返回可用连接");
        Bundle result = call(() -> service.begin(owner));
        processId = result.getInt("pid");
        if (processId <= 0 || processId == Process.myPid() || !owner.equals(result.getString("owner"))) {
            abort(); throw new IOException("解压进程隔离验证失败");
        }
        began = true;
    }
    private Bundle call(Callable<Bundle> action) throws IOException {
        workerOnly(); check();
        final Future<Bundle> future;
        try { future = RPC.submit(action); }
        catch (RejectedExecutionException e) { abort(); throw new IOException("解压模块正在结束旧任务，请稍后重试", e); }
        long deadline = SystemClock.elapsedRealtime() + rpcTimeoutMs;
        try {
            while (true) {
                check();
                long remaining = deadline - SystemClock.elapsedRealtime();
                if (remaining <= 0) { abort(); throw new IOException("解压模块超过 30 秒未响应，已终止本次任务"); }
                try {
                    Bundle result = future.get(Math.min(100, remaining), TimeUnit.MILLISECONDS);
                    if (result == null) throw new IOException("解压模块未返回结果");
                    String error = result.getString("error");
                    if (error != null) throw new IOException(error);
                    return result;
                } catch (TimeoutException ignored) { /* poll cancellation without blocking the UI */ }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); abort(); throw new InterruptedIOException("已停止等待解压结果");
        } catch (ExecutionException e) {
            abort(); Throwable cause = e.getCause();
            throw new IOException("扩展解压进程读取失败或已经停止，请检查文件及可用内存", cause);
        } finally {
            if (!future.isDone()) future.cancel(true);
            RPC.purge();
        }
    }
    private void abort() {
        if (aborted) return;
        aborted = true;
        IArchiveService service = remote;
        if (service != null) {
            // oneway, token-fenced, and executed off the UI thread. A cancelled old
            // owner cannot terminate a newer task even if the service was reused.
            try { service.abort(owner); } catch (RemoteException | RuntimeException ignored) {}
        }
    }
    @Override public Reader open(File file, ArchiveFormat format) throws IOException {
        connect();
        IArchiveService service = remote;
        final int session;
        try (ParcelFileDescriptor source = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) {
            session = call(() -> service.open(owner, source, format.ordinal())).getInt("session");
        }
        if (session <= 0) { abort(); throw new IOException("解压模块返回无效会话"); }
        return new Reader() {
            private boolean ended;
            @Override public Entry next() throws IOException {
                if (ended) throw new IOException("解压会话已关闭");
                Bundle result = call(() -> service.next(owner, session));
                if (!result.getBoolean("present")) return null;
                String name = result.getString("name");
                if (name == null || name.length() > 4096) { abort(); throw new IOException("解压器返回无效文件名"); }
                return new Entry(name, result.getLong("size", -1), result.getBoolean("directory"), result.getBoolean("raw"));
            }
            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                if (bytes == null || offset < 0 || length < 0 || offset > bytes.length - length) throw new IndexOutOfBoundsException();
                if (ended) throw new IOException("解压会话已关闭");
                if (length == 0) return 0;
                int requested = Math.min(65536, length);
                Bundle result = call(() -> service.read(owner, session, requested));
                if (result.getBoolean("eof")) return -1;
                byte[] data = result.getByteArray("bytes");
                if (data == null || data.length == 0 || data.length > requested) { abort(); throw new IOException("解压器返回异常长度"); }
                System.arraycopy(data, 0, bytes, offset, data.length); return data.length;
            }
            @Override public void close() throws IOException {
                if (ended) return;
                ended = true;
                if (closed || aborted) return;
                if (stopping() || connectionFailure != null) { abort(); return; }
                call(() -> service.close(owner, session));
            }
        };
    }
    @Override public void close() throws IOException {
        workerOnly();
        if (closed) return;
        try {
            if (!aborted && began && !stopping() && connectionFailure == null) {
                IArchiveService service = remote;
                try { call(() -> service.finish(owner)); }
                catch (IOException e) { abort(); throw e; }
            } else if (bound) abort();
        } finally {
            closed = true;
            if (bound) {
                bound = false;
                try { context.unbindService(connection); } catch (RuntimeException ignored) {}
            }
        }
    }
}
