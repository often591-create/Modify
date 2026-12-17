package com.often591.modify.wifi.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class SignalRunsTest {
    @Test public void separatesMissingAndOutOfOrder(){
        SignalRuns runs=new SignalRuns(-72);
        runs.add(1,-72);runs.add(2,-81);runs.add(3,null);
        runs.add(4,-80);runs.add(3,-99);runs.add(5,-60);
        assertEquals(3,runs.complete().size());
        assertEquals(4,runs.weak);assertEquals(1,runs.missing);assertEquals(5,runs.valid);
        assertEquals(-81,runs.complete().get(0).minimum);
        assertEquals(-99,runs.complete().get(1).minimum);
    }
    @Test public void boundedByLongestTen(){
        SignalRuns runs=new SignalRuns(-105);
        for(int i=1;i<=20;i++){runs.add(2*i,-105-i);runs.add(2*i+1,-90);}
        assertEquals(10,runs.complete().size());
        assertEquals(20,runs.episodes);assertEquals(-125,runs.complete().get(0).minimum);
    }
}
