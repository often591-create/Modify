package com.often591.modify;

import java.util.*;

/** Single-threaded rolling window. Vendor arrays must be copied before returning from onSensorChanged. */
final class SignalWindow {
    static final int LIMIT=300;
    final ArrayDeque<Point> points=new ArrayDeque<>();
    int axes;
    static final class Point {
        final long at;
        final float[] value;
        Point(long t,float[] v,int n){at=t;value=Arrays.copyOf(v,n);}
    }
    boolean add(long time,float[] values){
        if(time<0||values==null||values.length==0||!points.isEmpty()&&time<=points.getLast().at)return false;
        int n=Math.min(3,values.length);
        for(int i=0;i<n;i++)if(!Float.isFinite(values[i]))return false;
        if(n!=axes){points.clear();axes=n;}
        if(points.size()==LIMIT)points.removeFirst();
        points.addLast(new Point(time,values,n));return true;
    }
    double hz(){
        if(points.size()<2)return Double.NaN;
        return (points.size()-1)*1e9/(points.getLast().at-points.getFirst().at);
    }
    double[] axis(int index,double zero){
        double mean=0,squares=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        int n=0;
        for(Point p:points){
            double v=p.value[index]-zero;
            min=Math.min(min,v);max=Math.max(max,v);
            double d=v-mean;mean+=d/(++n);squares+=d*(v-mean);
        }
        if(n==0)throw new IllegalStateException();
        return new double[]{points.getLast().value[index]-zero,min,max,mean,Math.sqrt(Math.max(0,squares/n))};
    }
}
