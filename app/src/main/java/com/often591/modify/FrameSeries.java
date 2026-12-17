package com.often591.modify;

import java.util.*;

final class FrameSeries {
    static final int LIMIT=4096;
    static final class Frame {
        final String page;
        final long total,budget,layout,draw;
        final int lost;
        final boolean initial,actual;
        Frame(String page,long total,long budget,long layout,long draw,int lost,boolean initial,boolean actual){
            this.page=page;this.total=total;this.budget=budget;this.layout=layout;
            this.draw=draw;this.lost=Math.max(0,lost);this.initial=initial;this.actual=actual;
        }
    }
    static final class Stats {
        final int count;
        long lost,slow,estimated,initial,max,p50,p95,p99,layout=-1,draw=-1;
        Stats(List<Frame> values){
            count=values.size();long[] durations=new long[count];int i=0;
            for(Frame v:values){
                durations[i++]=v.total;
                if(v.total>v.budget)slow++;
                if(v.initial)initial++;
                if(!v.actual)estimated++;
                lost+=v.lost;layout=Math.max(layout,v.layout);draw=Math.max(draw,v.draw);
            }
            if(count==0)return;
            Arrays.sort(durations);max=durations[count-1];p50=durations[(count-1)/2];
            p95=durations[(int)Math.ceil(count*.95)-1];p99=durations[(int)Math.ceil(count*.99)-1];
        }
    }
    private final Deque<Frame> rows=new ArrayDeque<>();
    volatile long evicted;
    synchronized void add(Frame f){
        if(f.total<0||f.budget<=0)return;
        if(rows.size()>=LIMIT){rows.removeFirst();evicted++;}
        rows.addLast(f);
    }
    synchronized List<Frame> snapshot(){return new ArrayList<>(rows);}
    static Map<String,List<Frame>> byPage(List<Frame> rows,boolean skipFirst){
        Map<String,List<Frame>> pages=new TreeMap<>();
        for(Frame f:rows)if(!skipFirst||!f.initial)pages.computeIfAbsent(f.page,k->new ArrayList<>()).add(f);
        return pages;
    }
}
