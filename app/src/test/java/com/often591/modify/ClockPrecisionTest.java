package com.often591.modify;
import static org.junit.Assert.*;
import org.junit.Test;
public class ClockPrecisionTest {
    @Test public void resetDoesNotTruncateSeconds(){
        SessionClock c=new SessionClock(0,9);c.toggle(100);
        assertEquals(1,c.shown(9099));assertEquals(0,c.shown(9100));
        assertFalse(c.running);assertEquals(9000,c.reset().duration);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsOverOneDay(){new SessionClock(1440,1);}
    @Test public void bestLapsUseOriginalNumbers(){
        SessionClock c=new SessionClock(0);c.toggle(0);long t=0;
        for(int i=1;i<=35;i++){t+=i<6?1:i>=12&&i<=14?10:100;c.lap(t);}
        assertArrayEquals(new long[]{12,30},c.bestWindow(3));assertNull(c.bestWindow(31));
    }
}
