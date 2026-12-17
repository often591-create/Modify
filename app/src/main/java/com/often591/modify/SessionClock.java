package com.often591.modify;

import java.util.*;
/** Elapsed realtime, independent of wall-clock or time-zone changes. */
final class SessionClock {
    final long duration;
    long base,started,previous;
    int laps;
    boolean running;
    final Deque<String> history=new ArrayDeque<>();
    SessionClock(int minutes){
        if(minutes<0||minutes>1440)throw new IllegalArgumentException();
        duration=minutes*60000L;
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
        previous=elapsed;
    }
}
