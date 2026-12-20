package com.often591.modify;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Foreground-only, bounded read scheduling. A timed-out Binder still owns its worker. */
final class MonitorLoop {
    enum Topic {
        DEVICE(1000,3000), CPU(1000,3000), FREQUENCY(1000,4000),
        THERMAL(2000,5000), PROCESSES(2000,5000), TOP(2000,5000),
        LOGS(1000,4000), POWER(5000,8000), NETWORK(1000,4000);
        final long intervalMillis, timeoutMillis;
        Topic(long interval,long timeout) { intervalMillis=interval; timeoutMillis=timeout; }
    }

    static final class Sample {
        final boolean ok;
        final String text, secondary;
        final MonitorData.Cpu cpu;
        final Double memoryPercent,systemCpuPercent;
        final NetworkTraffic.Snapshot network;
        Sample(boolean ok,String text,String secondary,MonitorData.Cpu cpu) { this(ok,text,secondary,cpu,null); }
        Sample(boolean ok,String text,String secondary,MonitorData.Cpu cpu,Double ram) {
            this(ok,text,secondary,cpu,ram,null);
        }
        private Sample(boolean ok,String text,String secondary,MonitorData.Cpu cpu,Double ram,Double systemCpu) {
            this(ok,text,secondary,cpu,ram,systemCpu,null);
        }
        private Sample(boolean ok,String text,String secondary,MonitorData.Cpu cpu,Double ram,Double systemCpu,NetworkTraffic.Snapshot network) {
            memoryPercent=ram;systemCpuPercent=systemCpu;this.network=network;
            this.ok=ok; this.text=text == null ? "系统没有返回数据。" : text;
            this.secondary=secondary; this.cpu=cpu;
        }
        static Sample systemCpu(String text,Double percent) {
            return new Sample(true,text,null,null,null,percent);
        }
        static Sample network(NetworkTraffic.Snapshot snapshot){return new Sample(true,"",null,null,null,null,snapshot);}
        static Sample text(String text) { return new Sample(true,text,null,null); }
        static Sample failure(String reason) { return new Sample(false,reason,null,null); }
    }

    interface Source {
        Sample read(Topic topic,AtomicBoolean cancelled) throws Exception;
        // UI thread: only consult already published state, never perform a read here.
        default Sample unavailable(Topic topic){ return null; }
    }
    interface Sink { void update(Topic topic,Sample sample,long sampledAt); }
    interface Clock { long uptime(); long wallTime(); }
    interface Dispatch extends ConnectionWorker.Dispatch { void remove(Runnable work); }

    /** Shared by every Activity instance, so rotation cannot create replacement blocked threads. */
    static final class Workers implements AutoCloseable {
        private final ConnectionWorker[] workers = new ConnectionWorker[Topic.values().length];
        Workers(ConnectionWorker.Dispatch dispatch) {
            for (int i=0;i<workers.length;i++) workers[i]=new ConnectionWorker(dispatch);
        }
        ConnectionWorker get(Topic topic) { return workers[topic.ordinal()]; }
        @Override public void close() { for (ConnectionWorker worker : workers) worker.close(); }
    }

    private static final class Reading {
        final long generation, started;
        final Topic topic;
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicReference<Sample> result = new AtomicReference<>();
        volatile long completed, wallTime;
        Reading(long generation,Topic topic,long started) {
            this.generation=generation; this.topic=topic; this.started=started;
        }
    }

    private final Dispatch dispatch;
    private final Clock clock;
    private final Workers workers;
    private final Source source;
    private final Sink sink;
    private static final Topic[] TOPICS=Topic.values();
    private final Reading[] pending = new Reading[Topic.values().length];
    private final long[] next = new long[Topic.values().length];
    private final boolean[] waiting = new boolean[Topic.values().length];
    private final Runnable tick = this::tick;
    private boolean active;
    private int multiplier=1;
    void setMultiplier(int factor){
        if(factor!=1&&factor!=2&&factor!=5)throw new IllegalArgumentException();
        multiplier=factor;
    }
    private long generation;

    MonitorLoop(Dispatch dispatch,Clock clock,Workers workers,Source source,Sink sink) {
        this.dispatch=dispatch; this.clock=clock; this.workers=workers; this.source=source; this.sink=sink;
    }

    /** These lifecycle methods and Sink callbacks belong to the supplied UI dispatcher. */
    void start() {
        if (active) return;
        active=true; generation++;
        for (int i=0;i<next.length;i++) { next[i]=0; waiting[i]=false; }
        tick();
    }

    void stop() {
        active=false; generation++; dispatch.remove(tick);
        for (int i=0;i<pending.length;i++) {
            if (pending[i] != null) pending[i].cancelled.set(true);
            pending[i]=null;
        }
    }

    /** A read-only reconnect may retry promptly; it never queues behind an unfinished read. */
    void refresh() {
        if (!active) return;
        for (int i=0;i<next.length;i++) next[i]=0;
        dispatch.remove(tick); tick();
    }

    private void tick() {
        if (!active) return;
        long epoch=generation, now=clock.uptime();
        for (Topic topic : TOPICS) {
            int i=topic.ordinal();
            if (pending[i] != null || next[i]>now) continue;
            if (workers.get(topic).busy()) {
                if (!waiting[i]) {
                    waiting[i]=true;
                    sink.update(topic,Sample.failure("前一次系统读取尚未返回；旧数据已失效，正在等待，不会堆积新任务。"),0);
                    if (!active || generation!=epoch) return;
                }
                continue;
            }
            waiting[i]=false;
            begin(topic,now);
            if (!active || generation!=epoch) return;
        }
        if (active && generation==epoch) {
            // A Sink may reenter stop/start/refresh when a connection changes during publication.
            dispatch.remove(tick); dispatch.later(tick,250);
        }
    }

    private void begin(Topic topic,long now) {
        Sample unavailable=source.unavailable(topic);
        if(unavailable!=null){
            next[topic.ordinal()]=now+topic.intervalMillis*multiplier;
            sink.update(topic,unavailable,clock.wallTime());
            return;
        }
        Reading reading=new Reading(generation,topic,now);
        pending[topic.ordinal()]=reading;
        // No job or deadline retains an Activity (or this controller) while a Binder is blocked.
        WeakReference<MonitorLoop> owner=new WeakReference<>(this);
        Source backend=source; Clock time=clock;
        boolean accepted=workers.get(topic).execute(() -> {
            if (!reading.cancelled.get()) reading.result.set(backend.read(topic,reading.cancelled));
            reading.completed=time.uptime(); reading.wallTime=time.wallTime();
        },topic.timeoutMillis,() -> {
            MonitorLoop loop=owner.get(); if (loop != null) loop.timeout(reading);
        },failure -> {
            MonitorLoop loop=owner.get(); if (loop != null) loop.complete(reading,failure);
        });
        if (!accepted) {
            pending[topic.ordinal()]=null;
            next[topic.ordinal()]=now+topic.intervalMillis*multiplier;
            sink.update(topic,Sample.failure("采样线程忙，等待下一次自动读取。"),0);
        }
    }

    private boolean current(Reading reading) {
        return active && reading.generation==generation && pending[reading.topic.ordinal()]==reading;
    }

    private void timeout(Reading reading) {
        if (!current(reading)) return;
        reading.cancelled.set(true);
        pending[reading.topic.ordinal()]=null;
        next[reading.topic.ordinal()]=clock.uptime()+reading.topic.intervalMillis*multiplier;
        sink.update(reading.topic,Sample.failure("读取超时；旧数据已失效。系统调用返回后会自动重试，不会堆积采样。"),clock.wallTime());
    }

    private void complete(Reading reading,Throwable failure) {
        if (!current(reading)) return;
        if (reading.completed-reading.started>reading.topic.timeoutMillis) { timeout(reading); return; }
        pending[reading.topic.ordinal()]=null;
        next[reading.topic.ordinal()]=clock.uptime()+reading.topic.intervalMillis*multiplier;
        Sample sample=reading.result.get();
        if (failure != null) sample=Sample.failure("读取失败："+failure.getClass().getSimpleName()
                +(failure.getMessage()==null ? "" : " · "+failure.getMessage()));
        if (sample==null) sample=Sample.failure("本次采样未返回数据，将自动重试。");
        sink.update(reading.topic,sample,reading.wallTime==0 ? clock.wallTime() : reading.wallTime);
    }
}

