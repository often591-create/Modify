package com.often591.modify;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** One connection RPC at a time, including after its visible timeout. */
final class ConnectionWorker implements AutoCloseable {
    interface Dispatch {
        void post(Runnable work);
        void later(Runnable work, long millis);
    }
    interface Work { void run() throws Exception; }
    interface Completion { void done(Throwable failure); }

    private final Dispatch dispatch;
    private final AtomicBoolean occupied = new AtomicBoolean();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), work -> {
                Thread thread = new Thread(work, "modify-connection");
                thread.setDaemon(true); return thread;
            });

    ConnectionWorker(Dispatch dispatch) { this.dispatch = dispatch; }
    boolean busy() { return occupied.get(); }

    boolean execute(Work work, long timeoutMillis, Runnable timeout, Completion completion) {
        if (!occupied.compareAndSet(false, true)) return false;
        AtomicBoolean completed = new AtomicBoolean();
        try {
            // Install the deadline before sending any possibly blocking Binder RPC.
            dispatch.later(() -> { if (!completed.get()) timeout.run(); }, timeoutMillis);
            worker.execute(() -> {
                Throwable failure = null;
                try { work.run(); } catch (Throwable error) { failure = error; }
                finally { completed.set(true); occupied.set(false); }
                Throwable result = failure;
                dispatch.post(() -> completion.done(result));
            });
            return true;
        } catch (RuntimeException rejected) {
            completed.set(true); occupied.set(false); return false;
        }
    }

    @Override public void close() { worker.shutdownNow(); }
}
