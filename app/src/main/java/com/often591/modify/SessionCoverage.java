package com.often591.modify;

import java.util.*;

public final class SessionCoverage {
    public static final class Span {
        public final List<Integer> rows=new ArrayList<>();
        public final long start,end;
        Span(long start,long end,Collection<Integer> active){
            this.start=start;this.end=end;rows.addAll(active);
        }
    }
    public final List<Span> spans=new ArrayList<>();
    public long union,overlap;
    public int peak,excluded;
    public SessionCoverage(long[] starts,long[] ends){
        if(starts.length!=ends.length||starts.length>500)throw new IllegalArgumentException();
        Map<Long,List<Integer>> changes=new TreeMap<>();
        for(int i=0;i<starts.length;i++){
            if(starts[i]<=0||ends[i]<=starts[i]){excluded++;continue;}
            changes.computeIfAbsent(starts[i],k->new ArrayList<>()).add(i+1);
            changes.computeIfAbsent(ends[i],k->new ArrayList<>()).add(-i-1);
        }
        long previous=0;
        Set<Integer> active=new TreeSet<>();
        for(Map.Entry<Long,List<Integer>> step:changes.entrySet()){
            long t=step.getKey();
            if(!active.isEmpty()){
                union+=t-previous;
                if(active.size()>1)overlap+=t-previous;
                peak=Math.max(peak,active.size());
                spans.add(new Span(previous,t,active));
            }
            for(int event:step.getValue())if(event>0)active.add(event-1);else active.remove(-event-1);
            previous=t;
        }
        spans.sort(Comparator.<Span>comparingInt(s->s.rows.size()).reversed().thenComparingLong(s->s.start));
    }
}
