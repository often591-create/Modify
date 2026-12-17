package com.often591.modify.wifi.ui;
import org.junit.Test;
import static org.junit.Assert.*;
public class TrafficPeriodTest {
    @Test public void ratesUseElapsedTimeAndRejectResets(){
        TrafficPeriod start=new TrafficPeriod(1000,400,100);
        TrafficPeriod end=new TrafficPeriod(3000,2400,400);
        assertEquals(1000,end.after(start).down(),0);
        assertEquals(150,end.after(start).up(),0);
        assertNull(start.after(end));assertNull(start.after(start));
        assertNull(new TrafficPeriod(4000,20,401).after(end));
    }
    @Test public void capRoundsUpWithoutOverflow(){
        assertEquals(2,TrafficPeriod.floorSeconds(1025,1024));
        assertEquals(0,TrafficPeriod.floorSeconds(10,0));
        assertEquals(Long.MAX_VALUE,TrafficPeriod.floorSeconds(Long.MAX_VALUE,1));
    }
}
