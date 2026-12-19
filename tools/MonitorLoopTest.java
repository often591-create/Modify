package com.often591.modify;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.BooleanSupplier;

/** Real bounded workers with a deterministic UI clock; blocked Binder behavior needs no Android stub. */
public final class MonitorLoopTest {
    private static int assertions;
    private static void check(boolean value,String message) {
        assertions++; if (!value) throw new AssertionError(message);
    }
    private static final class Task {
        final Runnable work; final long when,order;
        Task(Runnable work,long when,long order) { this.work=work; this.when=when; this.order=order; }
    }
    private static final class Ui implements MonitorLoop.Dispatch,MonitorLoop.Clock {
        private final PriorityQueue<Task> tasks=new PriorityQueue<>(Comparator.comparingLong((Task t)->t.when).thenComparingLong(t->t.order));
        private volatile long now=1000;
        private long sequence;
        public synchronized void post(Runnable work) { later(work,0); }
        public synchronized void later(Runnable work,long millis) { tasks.add(new Task(work,now+millis,sequence++)); }
        public synchronized void remove(Runnable work) { tasks.removeIf(task->task.work==work); }
        synchronized long countScheduledAt(long when) { return tasks.stream().filter(task->task.when==when).count(); }
        public long uptime() { return now; }
        public long wallTime() { return 1700000000000L+now; }
        void run() {
            for (;;) {
                Task task;
                synchronized (this) { task=tasks.peek(); if (task==null || task.when>now) return; tasks.remove(); }
                task.work.run();
            }
        }
        void advance(long millis) { now+=millis; run(); }
        void await(BooleanSupplier condition,String message) throws Exception {
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while (!condition.getAsBoolean() && System.nanoTime()<end) { run(); Thread.sleep(2); }
            run(); check(condition.getAsBoolean(),message);
        }
    }
    private static final class Event {
        final MonitorLoop.Topic topic; final MonitorLoop.Sample sample; final long stamp;
        Event(MonitorLoop.Topic topic,MonitorLoop.Sample sample,long stamp) { this.topic=topic; this.sample=sample; this.stamp=stamp; }
    }
    private static int success(List<Event> events,MonitorLoop.Topic topic) {
        int count=0; for (Event e : events) if (e.topic==topic && e.sample.ok) count++; return count;
    }

    public static void main(String[] args) throws Exception {
        offlineThenConnected(); automaticCadence(); blockedWorkerAcrossInstances(); pausedLateResult(); delayedDeadlineAndFailure(); reentrantRestart();
        System.out.println("Monitor loop regression checks passed: "+assertions);
    }

    private static void offlineThenConnected() throws Exception {
        Ui ui=new Ui();
        AtomicInteger dispatched=new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean online=new java.util.concurrent.atomic.AtomicBoolean();
        List<Event> events=new ArrayList<>();
        MonitorLoop.Source source=new MonitorLoop.Source(){
            public MonitorLoop.Sample unavailable(MonitorLoop.Topic topic){
                return online.get()||topic==MonitorLoop.Topic.DEVICE||topic==MonitorLoop.Topic.NETWORK
                        ?null:MonitorLoop.Sample.failure("offline");
            }
            public MonitorLoop.Sample read(MonitorLoop.Topic topic,java.util.concurrent.atomic.AtomicBoolean cancelled){
                dispatched.incrementAndGet();
                return MonitorLoop.Sample.text("ok");
            }
        };
        try(MonitorLoop.Workers workers=new MonitorLoop.Workers(ui)){
            MonitorLoop loop=new MonitorLoop(ui,ui,workers,source,(topic,sample,stamp)->events.add(new Event(topic,sample,stamp)));
            loop.start();
            ui.await(()->events.size()==MonitorLoop.Topic.values().length,"show every status offline");
            check(dispatched.get()==2,"only device and network need workers without a service");
            ui.advance(1000);
            ui.await(()->success(events,MonitorLoop.Topic.DEVICE)==2&&success(events,MonitorLoop.Topic.NETWORK)==2,"local metrics continue");
            check(dispatched.get()==4,"offline retries must not schedule privileged work");
            loop.stop();online.set(true);events.clear();loop.start();
            ui.await(()->events.size()==MonitorLoop.Topic.values().length,"resume every topic on reconnect");
            for(Event event:events)check(event.sample.ok,"no stale offline status");
            loop.stop();
        }
    }

    private static void automaticCadence() throws Exception {
        Ui ui=new Ui(); Thread main=Thread.currentThread();
        AtomicIntegerArray reads=new AtomicIntegerArray(MonitorLoop.Topic.values().length);
        AtomicInteger wrongThread=new AtomicInteger(); List<Event> events=new ArrayList<>();
        try (MonitorLoop.Workers workers=new MonitorLoop.Workers(ui)) {
            MonitorLoop loop=new MonitorLoop(ui,ui,workers,(topic,cancelled)-> {
                if (Thread.currentThread()==main) wrongThread.incrementAndGet();
                return MonitorLoop.Sample.text("sample-"+reads.incrementAndGet(topic.ordinal()));
            },(topic,sample,stamp)->events.add(new Event(topic,sample,stamp)));
            loop.start();
            ui.await(()->events.size()==MonitorLoop.Topic.values().length,"all topics start without a tap");
            check(wrongThread.get()==0,"no read executes on UI thread");
            for (Event e : events) check(e.stamp==ui.wallTime(),"per-topic completion time is preserved");
            ui.advance(750);
            check(events.size()==MonitorLoop.Topic.values().length,"no poll before its completion-based interval");
            ui.advance(250);
            ui.await(()->success(events,MonitorLoop.Topic.DEVICE)==2 && success(events,MonitorLoop.Topic.LOGS)==2 && success(events,MonitorLoop.Topic.NETWORK)==2,
                    "1-second ordinary and log topics repeat automatically");
            check(reads.get(MonitorLoop.Topic.POWER.ordinal())==1,"power read stays on slower cadence");
            ui.advance(1000);
            ui.await(()->success(events,MonitorLoop.Topic.THERMAL)==2 && success(events,MonitorLoop.Topic.PROCESSES)==2
                    && success(events,MonitorLoop.Topic.TOP)==2,"2-second topics repeat automatically");
            ui.advance(3000);
            ui.await(()->success(events,MonitorLoop.Topic.POWER)==2,"5-second cumulative power topic repeats automatically");
            loop.stop();
            ui.await(()-> {
                for (MonitorLoop.Topic topic : MonitorLoop.Topic.values()) if (workers.get(topic).busy()) return false;
                return true;
            },"already-started reads settle after pause without publishing");
            int completed=events.size(); int[] counts=new int[MonitorLoop.Topic.values().length];
            for (int i=0;i<counts.length;i++) counts[i]=reads.get(i);
            ui.advance(20000); ui.run();
            check(events.size()==completed,"paused screen receives no delayed publications");
            for (int i=0;i<counts.length;i++) check(reads.get(i)==counts[i],"paused screen dispatches no new topic "+i);
            loop.start();
            ui.await(()->events.size()>=completed+MonitorLoop.Topic.values().length,"resume samples every topic immediately");
            loop.stop();
        }
    }

    private static void blockedWorkerAcrossInstances() throws Exception {
        Ui ui=new Ui(); CountDownLatch release=new CountDownLatch(1),entered=new CountDownLatch(1);
        AtomicInteger blockedReads=new AtomicInteger(); List<Event> firstEvents=new ArrayList<>(),nextEvents=new ArrayList<>();
        try (MonitorLoop.Workers workers=new MonitorLoop.Workers(ui)) {
            MonitorLoop first=new MonitorLoop(ui,ui,workers,(topic,cancelled)-> {
                if (topic==MonitorLoop.Topic.LOGS) {
                    blockedReads.incrementAndGet(); entered.countDown(); release.await();
                    return MonitorLoop.Sample.text("stale blocked result");
                }
                return MonitorLoop.Sample.text("normal");
            },(topic,sample,stamp)->firstEvents.add(new Event(topic,sample,stamp)));
            first.start(); check(entered.await(2,TimeUnit.SECONDS),"blocked read entered its worker");
            ui.await(()->firstEvents.size()==MonitorLoop.Topic.values().length-1,"blocked log read cannot block the other topics");
            ui.advance(4000);
            ui.await(()->firstEvents.stream().anyMatch(e->e.topic==MonitorLoop.Topic.LOGS && !e.sample.ok && e.sample.text.contains("超时")),
                    "visible timeout invalidates old data");
            check(workers.get(MonitorLoop.Topic.LOGS).busy(),"timeout does not release occupied Binder worker");
            ui.await(()->success(firstEvents,MonitorLoop.Topic.DEVICE)>=2,"ordinary metrics still refresh during a blocked privileged read");
            first.stop();
            AtomicInteger replacementReads=new AtomicInteger();
            MonitorLoop replacement=new MonitorLoop(ui,ui,workers,(topic,cancelled)-> {
                if (topic==MonitorLoop.Topic.LOGS) replacementReads.incrementAndGet();
                return MonitorLoop.Sample.text("new session");
            },(topic,sample,stamp)->nextEvents.add(new Event(topic,sample,stamp)));
            replacement.start();
            ui.await(()->nextEvents.size()==MonitorLoop.Topic.values().length,"new Activity shows the occupied category and updates remaining categories");
            for (int i=0;i<20;i++) { replacement.refresh(); ui.advance(250); }
            check(blockedReads.get()==1 && replacementReads.get()==0,"rotation and refresh cannot spawn replacement blocked reads");
            release.countDown(); ui.await(()->!workers.get(MonitorLoop.Topic.LOGS).busy(),"real completion frees occupied worker");
            ui.advance(250);
            ui.await(()->replacementReads.get()==1 && success(nextEvents,MonitorLoop.Topic.LOGS)==1,"sampling resumes after the original read actually returns");
            check(success(firstEvents,MonitorLoop.Topic.LOGS)==0,"timed-out old result is never published as fresh");
            check(nextEvents.stream().noneMatch(e->e.sample.text.contains("stale blocked result")),"new Activity never receives old Activity's result");
            replacement.stop();
        } finally { release.countDown(); }
    }

    private static void pausedLateResult() throws Exception {
        Ui ui=new Ui(); CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicInteger observedCancellation=new AtomicInteger(); List<Event> events=new ArrayList<>();
        try (MonitorLoop.Workers workers=new MonitorLoop.Workers(ui)) {
            MonitorLoop loop=new MonitorLoop(ui,ui,workers,(topic,cancelled)-> {
                if (topic==MonitorLoop.Topic.CPU) {
                    entered.countDown(); release.await();
                    if (cancelled.get()) observedCancellation.incrementAndGet();
                }
                return MonitorLoop.Sample.text("late");
            },(topic,sample,stamp)->events.add(new Event(topic,sample,stamp)));
            loop.start(); check(entered.await(2,TimeUnit.SECONDS),"CPU entered in-flight read before pause");
            ui.await(()->events.size()==MonitorLoop.Topic.values().length-1,"unblocked topics completed before pause");
            loop.stop(); int count=events.size(); release.countDown();
            ui.await(()->!workers.get(MonitorLoop.Topic.CPU).busy(),"paused read eventually returns");
            check(observedCancellation.get()==1,"source sees lifecycle cancellation before any following sub-read");
            check(events.size()==count,"late result cannot update paused Activity");
            ui.advance(20000); check(events.size()==count,"late deadlines cannot restart a stopped loop");
        } finally { release.countDown(); }
    }

    private static void delayedDeadlineAndFailure() throws Exception {
        Ui ui=new Ui(); CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        List<Event> events=new ArrayList<>();
        try (MonitorLoop.Workers workers=new MonitorLoop.Workers(ui)) {
            MonitorLoop loop=new MonitorLoop(ui,ui,workers,(topic,cancelled)-> {
                if (topic==MonitorLoop.Topic.CPU) { entered.countDown(); release.await(); }
                if (topic==MonitorLoop.Topic.FREQUENCY) throw new IllegalStateException("driver unavailable");
                return MonitorLoop.Sample.text("finished");
            },(topic,sample,stamp)->events.add(new Event(topic,sample,stamp)));
            loop.start(); check(entered.await(2,TimeUnit.SECONDS),"CPU is pending while UI dispatcher is delayed");
            ui.await(()->events.size()==MonitorLoop.Topic.values().length-1,"other categories finish including a handled failure");
            check(events.stream().anyMatch(e->e.topic==MonitorLoop.Topic.FREQUENCY && !e.sample.ok && e.sample.text.contains("driver unavailable")),
                    "source failure is a readable category error");
            // Move time without dispatching the deadline, like a delayed main loop.
            ui.now+=MonitorLoop.Topic.CPU.timeoutMillis+1;
            release.countDown();
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while (workers.get(MonitorLoop.Topic.CPU).busy() && System.nanoTime()<end) Thread.sleep(2);
            check(!workers.get(MonitorLoop.Topic.CPU).busy(),"late underlying completion occurred before dispatcher resumed");
            ui.run();
            check(success(events,MonitorLoop.Topic.CPU)==0,"completed-but-over-budget response is still rejected");
            check(events.stream().anyMatch(e->e.topic==MonitorLoop.Topic.CPU && e.sample.text.contains("超时")),
                    "late completion visibly reports timeout even when deadline runnable was delayed");
            loop.stop();
        } finally { release.countDown(); }
    }

    private static void reentrantRestart() throws Exception {
        Ui ui=new Ui(); CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicInteger reentered=new AtomicInteger();
        try (MonitorLoop.Workers workers=new MonitorLoop.Workers(ui)) {
            MonitorLoop first=new MonitorLoop(ui,ui,workers,(topic,cancelled)-> {
                if (topic==MonitorLoop.Topic.DEVICE) { entered.countDown(); release.await(); }
                return MonitorLoop.Sample.text("first");
            },(topic,sample,stamp)->{});
            first.start(); check(entered.await(2,TimeUnit.SECONDS),"first session owns blocked device lane");
            first.stop();
            MonitorLoop[] holder=new MonitorLoop[1];
            holder[0]=new MonitorLoop(ui,ui,workers,(topic,cancelled)->MonitorLoop.Sample.text("next"),(topic,sample,stamp)-> {
                if (topic==MonitorLoop.Topic.DEVICE && reentered.getAndIncrement()==0) {
                    holder[0].stop(); holder[0].start();
                }
            });
            holder[0].start();
            long ticks=ui.countScheduledAt(ui.uptime()+250);
            check(ticks==1,"reentrant stop/start schedules exactly one recurring tick");
            for (int i=0;i<4;i++) ui.advance(250);
            ticks=ui.countScheduledAt(ui.uptime()+250);
            check(ticks==1,"reentrant restart never creates duplicate permanent polling chains");
            holder[0].stop(); release.countDown();
            ui.await(()->!workers.get(MonitorLoop.Topic.DEVICE).busy(),"blocked worker released after reentrant lifecycle case");
        } finally { release.countDown(); }
    }
}

