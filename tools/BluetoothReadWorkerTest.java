package com.often591.modify;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class BluetoothReadWorkerTest {
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
    public static void main(String[] args) throws Exception {
        BluetoothReadWorker worker = new BluetoothReadWorker();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        FutureTask<Void> active = worker.submit(() -> {
            entered.countDown();
            // Model a Binder call that does not respond to Thread.interrupt().
            for (;;) {
                try { release.await(); return; }
                catch (InterruptedException ignored) { }
            }
        });
        try {
            check(entered.await(2, TimeUnit.SECONDS), "worker started");
            worker.cancel(active);
            check(active.isCancelled(), "active marked cancelled");
            FutureTask<Void> queued = worker.submit(ran::incrementAndGet);
            try {
                worker.submit(ran::incrementAndGet);
                throw new AssertionError("unbounded queue");
            } catch (RejectedExecutionException expected) { }
            worker.cancel(queued);
            check(queued.isCancelled(), "queued cancelled");
            for (int i = 0; i < 1000; i++) {
                worker.cancel(worker.submit(ran::incrementAndGet));
            }
            FutureTask<Void> latest = worker.submit(ran::incrementAndGet);
            release.countDown();
            latest.get(2, TimeUnit.SECONDS);
            check(ran.get() == 1, "only latest queued read executed");
            worker.submit(ran::incrementAndGet).get(2, TimeUnit.SECONDS);
            check(ran.get() == 2, "worker recovers after blocked call returns");
            System.out.println("PASS: bounded queue, rejection, active cancellation, queued cancellation, 1000 refreshes, latest-only, recovery");
        } finally { release.countDown(); }
    }
}
