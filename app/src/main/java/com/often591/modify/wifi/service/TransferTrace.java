package com.often591.modify.wifi.service;

import java.util.ArrayDeque;

/** In-memory receive intervals. The only identifiers are attempt sequence numbers. */
public final class TransferTrace {
    private final ArrayDeque<Interval> history=new ArrayDeque<>();
    private long lastTime,lastBytes;
    private int attempt;
    private boolean active;

    public static final class Interval {
        public final long nanos,bytes;
        public final int attempt;
        Interval(long nanos,long bytes,int attempt){
            this.nanos=nanos;this.bytes=bytes;this.attempt=attempt;
        }
        public double rate(){return bytes*1e9/nanos;}
    }
    public static final class Window {
        public final Interval[] samples;
        public final double mean;
        public final long duration,zero,longest;
        public final int attempts;
        Window(Interval[] samples){
            this.samples=samples;
            long total=0,idle=0,streak=0,peak=0;
            int runs=0,prior=-1;
            double sum=0;
            for(Interval sample:samples){
                if(sample.attempt!=prior){prior=sample.attempt;runs++;streak=0;}
                total+=sample.nanos;
                sum+=sample.bytes;
                if(sample.bytes==0){
                    idle+=sample.nanos;streak+=sample.nanos;
                    peak=Math.max(peak,streak);
                }else streak=0;
            }
            duration=total;zero=idle;longest=peak;attempts=runs;
            mean=total==0?0:sum*1e9/total;
        }
        public String csv(){
            StringBuilder out=new StringBuilder("attempt,active_end_ns,interval_ns,received_bytes,bytes_per_second\r\n");
            long elapsed=0;
            for(Interval row:samples){
                elapsed+=row.nanos;
                out.append(row.attempt).append(',').append(elapsed).append(',').append(row.nanos).append(',')
                    .append(row.bytes).append(',').append(Math.round(row.rate())).append("\r\n");
            }
            return out.toString();
        }
    }
    synchronized void reset(){history.clear();attempt=0;active=false;}
    synchronized void start(long time,long alreadyReceived){
        lastTime=time;lastBytes=alreadyReceived;attempt++;active=true;
    }
    synchronized void record(long now,long received,boolean end){
        if(!active)return;
        long elapsed=now-lastTime;
        if(elapsed<=0||received<lastBytes){if(end)active=false;return;}
        if(!end&&elapsed<250_000_000L)return;
        active=!end;
        if(history.size()==60)history.removeFirst();
        history.addLast(new Interval(elapsed,received-lastBytes,attempt));
        lastTime=now;lastBytes=received;
    }
    synchronized Window window(int limit){
        int n=Math.min(history.size(),Math.max(0,limit));
        Interval[] rows=new Interval[n];int skip=history.size()-n,index=0;
        for(Interval interval:history)if(skip--<=0)rows[index++]=interval;
        return new Window(rows);
    }
}
