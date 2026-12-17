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
        public final long duration,zero,longest,received;
        public final int longestStart,longestEnd;
        public final int attempts;
        Window(Interval[] samples){
            this.samples=samples;
            long total=0,idle=0,streak=0,peak=0;
            int runs=0,prior=-1,first=-1,last=-1,streakStart=0;
            long sum=0;
            for(int index=0;index<samples.length;index++){
                Interval sample=samples[index];
                if(sample.attempt!=prior){prior=sample.attempt;runs++;streak=0;}
                total+=sample.nanos;
                sum+=sample.bytes;
                if(sample.bytes==0){
                    if(streak==0)streakStart=index;
                    idle+=sample.nanos;streak+=sample.nanos;
                    if(streak>peak){peak=streak;first=streakStart;last=index;}
                }else streak=0;
            }
            duration=total;zero=idle;longest=peak;attempts=runs;
            received=sum;longestStart=first;longestEnd=last;
            mean=total==0?0:sum*1e9/total;
        }
        public Window slice(int first,int last){
            if(first<0||last<first||last>=samples.length)throw new IllegalArgumentException("Sample range");
            return new Window(java.util.Arrays.copyOfRange(samples,first,last+1));
        }
        /** Nearest rank by elapsed receive time, not by number of callbacks. */
        public double percentile(int percent){
            if(percent<0||percent>100)throw new IllegalArgumentException("Percentile");
            if(samples.length==0)return 0;
            Interval[] sorted=samples.clone();
            java.util.Arrays.sort(sorted,java.util.Comparator.comparingDouble(Interval::rate));
            long target=duration/100*percent+(duration%100*percent+99)/100;
            long elapsed=0;
            for(Interval row:sorted){
                elapsed+=row.nanos;
                if(elapsed>=target)return row.rate();
            }
            return sorted[sorted.length-1].rate();
        }
        /** Inclusive source offsets sorted by duration. Never splice attempts. */
        public java.util.List<int[]> slow(double bytesPerSecond){
            if(!Double.isFinite(bytesPerSecond)||bytesPerSecond<0)throw new IllegalArgumentException();
            java.util.List<int[]> out=new java.util.ArrayList<>();
            for(int i=0;i<samples.length;i++){
                if(samples[i].rate()>bytesPerSecond)continue;
                int start=i;
                while(i+1<samples.length&&samples[i+1].attempt==samples[i].attempt
                        &&samples[i+1].rate()<=bytesPerSecond)i++;
                out.add(new int[]{start,i});
            }
            out.sort((a,b)->Long.compare(slice(b[0],b[1]).duration,slice(a[0],a[1]).duration));
            return out;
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
