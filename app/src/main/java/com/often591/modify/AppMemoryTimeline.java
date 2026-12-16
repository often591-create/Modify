package com.often591.modify;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bounded foreground monitor: unavailable/no-process observations are gaps, never 0 KiB. */
final class AppMemoryTimeline {
    static final int LIMIT=60;
    static final long INTERVAL_MS=5000;
    static final class Point {
        final long at,pssKib;
        Point(long at,long pssKib){this.at=at;this.pssKib=pssKib;}
        boolean valid(){return pssKib>=0;}
    }
    static final class Summary {
        final int points,valid;
        final long min,max;
        final double mean;
        Summary(int points,int valid,long min,long max,double mean){this.points=points;this.valid=valid;this.min=min;this.max=max;this.mean=mean;}
    }
    private final ArrayDeque<Point> history=new ArrayDeque<>();
    boolean add(long at,long pssKib){
        if(at<0||pssKib< -1||!history.isEmpty()&&at<=history.peekLast().at)return false;
        history.addLast(new Point(at,pssKib));
        if(history.size()>LIMIT)history.removeFirst();
        return true;
    }
    void clear(){history.clear();}
    List<Point> points(){return Collections.unmodifiableList(new ArrayList<>(history));}
    Summary summary(){
        int n=0;long min=Long.MAX_VALUE,max=Long.MIN_VALUE;double mean=0;
        for(Point p:history)if(p.valid()){n++;min=Math.min(min,p.pssKib);max=Math.max(max,p.pssKib);mean+=(p.pssKib-mean)/n;}
        return new Summary(history.size(),n,n==0?-1:min,n==0?-1:max,n==0?Double.NaN:mean);
    }
}
