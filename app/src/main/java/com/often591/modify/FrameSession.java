package com.often591.modify;

import java.util.Arrays;

/** Fixed storage; never retains package names, frame timestamps or a list of past windows. */
final class FrameSession {
    private static final int STEP=100_000;
    private final int[] count=new int[10_001];
    private final long[] duration=new long[count.length];
    private long nanos;
    private int intervals,slow,windows;
    void clear(){
        Arrays.fill(count,0);Arrays.fill(duration,0);
        nanos=0;intervals=slow=windows=0;
    }
    void add(long[] gaps){
        int prior=intervals;
        for(long gap:gaps){
            if(gap<=0||gap>1_000_000_000L)continue;
            int bin=(int)(gap/STEP);
            count[bin]++;duration[bin]+=gap;
            intervals++;nanos+=gap;
            if(gap>33_333_333L)slow++;
        }
        if(intervals!=prior)windows++;
    }
    int intervals(){return intervals;}
    int windows(){return windows;}
    double seconds(){return nanos/1e9;}
    double fps(){return intervals==0?Double.NaN:intervals*1e9/nanos;}
    double slowPercent(){return intervals==0?Double.NaN:100d*slow/intervals;}
    double low(int scale){
        if(scale<=0||intervals<scale)return Double.NaN;
        int take=(intervals+scale-1)/scale;
        int left=take;
        double sum=0;
        for(int i=count.length-1;i>=0&&left>0;i--){
            if(count[i]==0)continue;
            int n=Math.min(count[i],left);
            sum+=duration[i]*(double)n/count[i];left-=n;
        }
        return take*1e9/sum;
    }
}
