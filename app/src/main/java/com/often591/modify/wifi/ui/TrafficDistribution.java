package com.often591.modify.wifi.ui;

import java.util.*;

/** Device-wide rates. Percentiles are by observation, averages by observed time. */
final class TrafficDistribution {
    static final class Sample {
        final long at,duration,down,up;
        Sample(long at,long duration,long down,long up){
            if(duration<=0||down<0||up<0)throw new IllegalArgumentException();
            this.at=at;this.duration=duration;this.down=down;this.up=up;
        }
        double rate(boolean receive){return (receive?down:up)*1000d/duration;}
    }
    static final class Stats {
        final double mean,median,p95,peak;
        final long millis,idle,over;
        Stats(List<Sample> data,boolean receive,double threshold){
            if(data.isEmpty())throw new IllegalArgumentException();
            double[] values=new double[data.size()];double bytes=0;
            int n=0;long time=0,quiet=0,high=0;
            for(Sample s:data){
                time+=s.duration;bytes+=receive?s.down:s.up;
                double rate=s.rate(receive);values[n++]=rate;
                if(rate==0)quiet+=s.duration;
                if(rate>=threshold)high+=s.duration;
            }
            Arrays.sort(values);
            mean=bytes*1000d/time;median=(values[(n-1)/2]+values[n/2])/2;
            p95=values[(int)Math.ceil(.95*n)-1];peak=values[n-1];
            idle=quiet;over=high;millis=time;
        }
    }
    final Deque<Sample> readings=new ArrayDeque<>();
    void add(Sample sample){
        if(readings.size()>=120)readings.removeFirst();
        readings.addLast(sample);
    }
    List<Sample> recent(int count){
        List<Sample> snapshot=new ArrayList<>(readings);
        return new ArrayList<>(snapshot.subList(Math.max(0,snapshot.size()-count),snapshot.size()));
    }
}
