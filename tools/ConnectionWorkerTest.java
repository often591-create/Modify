package com.often591.modify;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Executes the production connection executor with a genuinely blocked task. */
public final class ConnectionWorkerTest {
    private static int checks;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); checks++; }
    private static void await(CountDownLatch latch, String message) throws Exception { check(latch.await(3, TimeUnit.SECONDS), message); }
    public static void main(String[] args) throws Exception {
        ScheduledExecutorService ui = Executors.newSingleThreadScheduledExecutor();
        ConnectionWorker worker = new ConnectionWorker(new ConnectionWorker.Dispatch() {
            public void post(Runnable task) { ui.execute(task); }
            public void later(Runnable task, long millis) { ui.schedule(task, millis, TimeUnit.MILLISECONDS); }
        });
        CountDownLatch release = new CountDownLatch(1), entered = new CountDownLatch(1);
        CountDownLatch expired = new CountDownLatch(1), done = new CountDownLatch(1), heartbeat = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger timeouts = new AtomicInteger(), completions = new AtomicInteger();
        Set<Long> threads = java.util.Collections.synchronizedSet(new HashSet<>());
        try {
            check(worker.execute(() -> {
                threads.add(Thread.currentThread().getId()); entered.countDown(); release.await();
            }, 100, () -> { timeouts.incrementAndGet(); expired.countDown(); }, error -> {
                failure.set(error); completions.incrementAndGet(); done.countDown();
            }), "first connection was not accepted");
            await(entered, "connection did not start"); ui.execute(heartbeat::countDown);
            await(heartbeat, "blocked RPC stalled callback dispatcher");
            await(expired, "deadline could not be observed while RPC was blocked");
            check(worker.busy(), "timeout incorrectly freed the blocked RPC slot");
            check(completions.get() == 0, "timeout falsely completed the RPC");
            for (int i = 0; i < 100; i++) check(!worker.execute(() -> {
                throw new AssertionError("request storm entered the occupied worker");
            }, 1, () -> {}, error -> {}), "request storm created queued RPCs");
            release.countDown(); await(done, "late return did not notify its owner");
            check(failure.get() == null, "timeout interrupted the RPC instead of retaining its slot");
            check(!worker.busy() && completions.get() == 1 && timeouts.get() == 1, "completion/deadline counts are inconsistent");

            CountDownLatch second = new CountDownLatch(1);
            check(worker.execute(() -> { threads.add(Thread.currentThread().getId()); throw new IllegalStateException("expected"); },
                    100, timeouts::incrementAndGet, error -> { failure.set(error); second.countDown(); }), "worker did not recover after the RPC returned");
            await(second, "failure did not complete");
            check(failure.get() instanceof IllegalStateException, "failure was swallowed");
            CountDownLatch settled = new CountDownLatch(1); ui.schedule(settled::countDown, 200, TimeUnit.MILLISECONDS);
            await(settled, "could not observe deadline after a completed request");
            check(timeouts.get() == 1, "completed request produced a late timeout");
            check(threads.size() == 1, "connection worker grew or was replaced after timeout");
            System.out.println("ConnectionWorkerTest: " + checks + " checks passed");
        } finally { release.countDown(); worker.close(); ui.shutdownNow(); }
    }
}
