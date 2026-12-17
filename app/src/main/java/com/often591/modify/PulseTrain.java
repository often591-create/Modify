package com.often591.modify;

public final class PulseTrain {
    public final long total,on;
    public final int shortest,longest;
    public PulseTrain(int[] intervals){
        if(intervals.length==0)throw new IllegalArgumentException();
        int low=Integer.MAX_VALUE,high=0;
        long sum=0,marks=0;
        for(int i=0;i<intervals.length;i++){
            int us=intervals[i];
            if(us<=0)throw new IllegalArgumentException();
            sum+=us;if(i%2==0)marks+=us;
            low=Math.min(low,us);high=Math.max(high,us);
        }
        total=sum;on=marks;shortest=low;longest=high;
    }
    public static boolean supported(int hz,int min,int max){return hz>0&&hz>=min&&hz<=max;}
}
