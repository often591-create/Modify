package com.often591.modify;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** A blocked system read must not create unbounded threads or queued refreshes. */
final class BluetoothReadWorker {
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "modify-bluetooth-read");
                thread.setDaemon(true);
                return thread;
            });

    BluetoothReadWorker() {
        executor.allowCoreThreadTimeOut(true);
    }

    FutureTask<Void> submit(Runnable read) {
        FutureTask<Void> task = new FutureTask<>(read, null);
        executor.execute(task);
        return task;
    }

    void cancel(FutureTask<?> task) {
        if (task == null) return;
        task.cancel(true);
        // A cancelled queued FutureTask otherwise remains until the blocked read exits.
        executor.remove(task);
    }
}
