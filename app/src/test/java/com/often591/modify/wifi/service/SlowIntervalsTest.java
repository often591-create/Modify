package com.often591.modify.wifi.service;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class SlowIntervalsTest {
    @Test public void downloadRanksSlowSpansWithoutJoiningRetries(){
        TransferTrace trace=new TransferTrace();
        trace.start(0,0);trace.record(1000000000L,1024,false);trace.record(2000000000L,1024,true);
        trace.start(3000000000L,1024);trace.record(6000000000L,1024,false);
        trace.record(7000000000L,4096,true);
        TransferTrace.Window w=trace.window(60);
        List<int[]> runs=w.slow(1024);
        assertEquals(2,runs.size());assertArrayEquals(new int[]{2,2},runs.get(0));assertArrayEquals(new int[]{0,1},runs.get(1));
        String selected=w.slice(runs.get(0)[0],runs.get(0)[1]).csv();
        assertTrue(selected.endsWith("\r\n2,3000000000,3000000000,0,0\r\n"));
        assertEquals(2,selected.split("\r\n").length);
        assertEquals(2,w.slow(0).size());assertEquals(1,w.slice(0,1).slow(0).size());
        assertThrows(IllegalArgumentException.class,()->w.slow(Double.NaN));
    }
}
