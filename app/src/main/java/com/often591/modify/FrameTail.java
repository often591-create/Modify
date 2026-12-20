package com.often591.modify;

import java.util.Arrays;

/** Each accepted window contributes its own presentation intervals, never a percentile of percentiles. */
final class FrameTail {
    private final long[][] windows;
    private int next;
    FrameTail(int capacity){windows=new long[capacity][];}
    void clear(){Arrays.fill(windows,null);next=0;}
    void replaceLatest(long[] gaps){windows[(next+windows.length-1)%windows.length]=gaps;}
    void add(long[] gaps){
        windows[next]=gaps;
        next=(next+1)%windows.length;
    }
    static final class Result {
        final int count;
        final double one,tenth;
        Result(long[] sorted){
            count=sorted.length;
            one=low(sorted,100);
            tenth=low(sorted,1000);
        }
        private static double low(long[] sorted,int divisor){
            if(sorted.length<divisor)return Double.NaN;
            int n=(sorted.length+divisor-1)/divisor;
            double sum=0;
            for(int i=sorted.length-n;i<sorted.length;i++)sum+=sorted[i];
            return n*1e9/sum;
        }
    }
    Result result(){
        int count=0;
        for(long[] w:windows)if(w!=null)count+=w.length;
        long[] all=new long[count];
        int i=0;
        for(long[] w:windows)if(w!=null){
            System.arraycopy(w,0,all,i,w.length);i+=w.length;
        }
        Arrays.sort(all);
        return new Result(all);
    }
}
