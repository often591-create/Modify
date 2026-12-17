package com.often591.modify;

import java.util.*;
/** Elapsed realtime, independent of wall-clock or time-zone changes. */
final class SessionClock {
    final long duration;
    long base,started,previous;
    int laps;
    boolean running;
    final Deque<String> history=new ArrayDeque<>();
    final Deque<long[]> splits=new ArrayDeque<>();
    long fastest=Long.MAX_VALUE,slowest,last,delta;
    String csv(){
        StringBuilder out=new StringBuilder("lap,elapsed_ms,split_ms\r\n");
        Iterator<long[]> rows=splits.descendingIterator();
        while(rows.hasNext()){
            long[] row=rows.next();
            out.append(row[0]).append(',').append(row[1]).append(',').append(row[2]).append("\r\n");
        }
        return out.toString();
    }
    SessionClock(int minutes){
        this(minutes,0);
    }
    SessionClock(int minutes,int seconds){
        if(minutes<0||minutes>1440||seconds<0||seconds>=60||minutes==1440&&seconds>0)
            throw new IllegalArgumentException();
        duration=minutes*60000L+seconds*1000L;
    }
    SessionClock reset(){return new SessionClock((int)(duration/60000),(int)(duration/1000%60));}
    long[] bestWindow(int count){
        if(count<1||count>splits.size())return null;
        long best=Long.MAX_VALUE,total=0;
        int first=0;
        ArrayDeque<Long> recent=new ArrayDeque<>();
        Iterator<long[]> rows=splits.descendingIterator();
        while(rows.hasNext()){
            long[] row=rows.next();
            recent.addLast(row[2]);total+=row[2];
            if(recent.size()>count)total-=recent.removeFirst();
            if(recent.size()==count&&total<best){best=total;first=(int)row[0]-count+1;}
        }
        return new long[]{first,best};
    }
    long percentile(int p){
        if(splits.isEmpty()||p<1||p>100)throw new IllegalArgumentException();
        long[] values=new long[splits.size()];
        int i=0;
        for(long[] row:splits)values[i++]=row[2];
        Arrays.sort(values);
        return values[(values.length*p-1)/100];
    }
    long passed(long now){
        long elapsed=base+(running?Math.max(0,now-started):0);
        if(duration>0&&elapsed>=duration){running=false;base=duration;return duration;}
        return elapsed;
    }
    void toggle(long now){
        base=passed(now);
        if(duration>0&&base==duration)return;
        running=!running;started=now;
    }
    long shown(long now){
        long elapsed=passed(now);
        return duration==0?elapsed:duration-elapsed;
    }
    static String label(long millis){
        long secs=millis/1000;
        return String.format(Locale.ROOT,"%02d:%02d:%02d.%d",secs/3600,(secs/60)%60,secs%60,(millis/100)%10);
    }
    void lap(long now){
        if(!running||duration!=0)return;
        long elapsed=passed(now);
        if(elapsed<=previous)return;
        history.addFirst("#"+(++laps)+"   "+label(elapsed)+" / "+label(elapsed-previous));
        if(history.size()>30)history.removeLast();
        long split=elapsed-previous;
        delta=split-last;last=split;
        fastest=Math.min(fastest,split);slowest=Math.max(slowest,split);
        splits.addFirst(new long[]{laps,elapsed,split});
        if(splits.size()>30)splits.removeLast();
        previous=elapsed;
    }
}
