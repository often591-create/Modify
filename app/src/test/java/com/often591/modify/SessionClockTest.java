package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class SessionClockTest {
    @Test public void pauseAndResumeExcludePausedTime(){
        SessionClock c=new SessionClock(1);
        c.toggle(100);c.toggle(1100);
        assertEquals(59000,c.shown(2100));c.toggle(2100);
        assertEquals(1,c.shown(61099));assertEquals(0,c.shown(61100));assertFalse(c.running);
        c.toggle(62000);assertFalse(c.running);
    }
    @Test public void boundedLaps(){
        SessionClock c=new SessionClock(0);c.toggle(10);
        for(int i=1;i<=31;i++)c.lap(i*1000+10);
        assertEquals(30,c.history.size());assertEquals("#31   00:00:31.0 / 00:00:01.0",c.history.getFirst());
        assertEquals("24:00:00.0",SessionClock.label(86400000));
    }
}
