package com.often591.modify;

/** Monotonic time and total interface counters. Negative values and resets make real gaps. */
final class TrafficHistory {
    static final long WINDOW=60000L;
    static final int N=64;
    final long[] time=new long[N],down=new long[N],up=new long[N];
    int count;
    private long then=-1,received=-1,sent=-1;
    void breakLine(){then=-1;}
    static long rate(long before,long after,long ms){
        if(before<0||after<before||ms<=0||ms>4000)return -1;
        return Math.round(1000d*(after-before)/ms);
    }
    void add(long now,long rx,long tx){
        long delta=then<0?0:now-then;
        if(count>0&&now<=time[count-1]){count=0;delta=0;}
        int skip=count==N?1:0;
        while(skip<count&&now-time[skip]>WINDOW)skip++;
        if(skip>0){
            count-=skip;
            System.arraycopy(time,skip,time,0,count);
            System.arraycopy(down,skip,down,0,count);
            System.arraycopy(up,skip,up,0,count);
        }
        time[count]=now;
        down[count]=rate(received,rx,delta);up[count]=rate(sent,tx,delta);
        then=now;received=rx;sent=tx;count++;
    }
    long latest(long[] data){return count==0?-1:data[count-1];}
    long peak(long[] data){
        long v=-1;
        for(int i=0;i<count;i++)v=Math.max(data[i],v);
        return v;
    }
}
