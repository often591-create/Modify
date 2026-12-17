package com.often591.modify.wifi.core;

import java.util.*;

/** Consecutive observations only. Never infer how long signal stayed below a threshold. */
public final class SignalRuns {
    public static final class Span {
        public final long start;
        public long end;
        public int count,minimum=Integer.MAX_VALUE;
        private Span(long time){start=time;}
    }
    private final int threshold;
    private Span active;
    private final List<Span> top=new ArrayList<>();
    public int valid,missing,weak,episodes;
    public SignalRuns(int threshold){this.threshold=threshold;}
    public void add(long time,Integer dbm){
        if(dbm==null||time<=0){missing++;finish();return;}
        valid++;
        if(dbm>threshold){finish();return;}
        if(active!=null&&time<=active.end)finish();
        if(active==null){active=new Span(time);episodes++;}
        weak++;active.count++;active.minimum=Math.min(active.minimum,dbm);active.end=time;
    }
    private void finish(){
        if(active==null)return;
        top.add(active);active=null;
        top.sort(Comparator.comparingInt((Span s)->s.count).reversed()
                .thenComparingInt(s->s.minimum).thenComparingLong(s->s.start));
        if(top.size()>10)top.remove(10);
    }
    public List<Span> complete(){finish();return Collections.unmodifiableList(top);}
}
