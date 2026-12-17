package com.often591.modify;

import java.util.*;

final class FrameSeries {
    static final int LIMIT=4096;
    static final class Frame {
        final String page;
        final long total,budget,layout,draw;
        final int lost;
        final boolean initial,actual,boundary;
        Frame(String page,long total,long budget,long layout,long draw,int lost,boolean initial,boolean actual){
            this(page,total,budget,layout,draw,lost,initial,actual,false);
        }
        private Frame(String page,long total,long budget,long layout,long draw,int lost,boolean initial,boolean actual,boolean boundary){
            this.boundary=boundary;
            this.page=page;this.total=total;this.budget=budget;this.layout=layout;
            this.draw=draw;this.lost=Math.max(0,lost);this.initial=initial;this.actual=actual;
        }
    }
    static final class Stats {
        int longest;
        double ratio(){return count==0?Double.NaN:100d*slow/count;}
        final int count;
        long lost,slow,estimated,initial,max,p50,p95,p99,layout=-1,draw=-1;
        Stats(List<Frame> values){
            count=values.size();long[] durations=new long[count];int i=0;
            int streak=0;
            for(Frame v:values){
                if(v.initial||v.lost>0||v.boundary)streak=0;
                if(v.total>v.budget)longest=Math.max(longest,++streak);
                else streak=0;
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
        String previous=null;
        for(Frame f:rows){
            if(skipFirst&&f.initial){previous=null;continue;}
            List<Frame> page=pages.computeIfAbsent(f.page,k->new ArrayList<>());
            page.add(!page.isEmpty()&&!f.page.equals(previous)?
                new Frame(f.page,f.total,f.budget,f.layout,f.draw,f.lost,f.initial,f.actual,true):f);
            previous=f.page;
        }
        return pages;
    }
}
