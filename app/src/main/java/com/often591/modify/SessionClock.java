package com.often591.modify;

import java.util.*;
/** Elapsed realtime, independent of wall-clock or time-zone changes. */
final class SessionClock {
    final long duration,work,rest;
    final int rounds;
    int round(long elapsed){return rounds==1?1:Math.min(rounds,1+(int)(elapsed/(work+rest)));}
    boolean resting(long elapsed){return rounds>1&&elapsed<duration&&elapsed%(work+rest)>=work;}
    long phaseLeft(long elapsed){
        if(elapsed>=duration)return 0;
        return (resting(elapsed)?work+rest:work)-elapsed%(work+rest);
    }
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
    SessionClock(int minutes,int seconds){this(minutes,seconds,1,0);}
    SessionClock(int minutes,int seconds,int rounds,int restSeconds){
        if(minutes<0||minutes>1440||seconds<0||seconds>=60||minutes==1440&&seconds>0)
            throw new IllegalArgumentException();
        work=minutes*60000L+seconds*1000L;
        if(rounds<1||rounds>99||restSeconds<0||restSeconds>3600||
                rounds>1&&work==0||rounds==1&&restSeconds!=0)throw new IllegalArgumentException();
        this.rounds=rounds;rest=restSeconds*1000L;
        duration=work*rounds+rest*(rounds-1);
        if(duration>86400000L)throw new IllegalArgumentException();
    }
    SessionClock reset(){return new SessionClock((int)(work/60000),(int)(work/1000%60),rounds,(int)(rest/1000));}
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
        if(millis<0)return String.format(Locale.ROOT,"%02d:%02d:%02d.%d",secs/3600,(secs/60)%60,secs%60,(millis/100)%10);
        long hours=secs/3600;
        int minutes=(int)(secs/60%60),seconds=(int)(secs%60);
        StringBuilder text=new StringBuilder(12);
        if(hours<10)text.append('0');
        return text.append(hours).append(':').append(minutes/10).append(minutes%10)
                .append(':').append(seconds/10).append(seconds%10).append('.').append(millis/100%10).toString();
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
