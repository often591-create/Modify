package com.often591.modify.wifi.service;

import org.junit.Test;
import static org.junit.Assert.*;

public class TransferTraceTest {
    @Test public void weightedRatesRespectLongSamplesWithoutReorderingCsv(){
        TransferTrace t=new TransferTrace();
        t.start(0,0);t.record(S,800,false);t.record(9*S,1600,false);t.record(10*S,1600,true);
        TransferTrace.Window w=t.window(60);
        String before=w.csv();
        assertEquals(0,w.percentile(10),0);
        assertEquals(100,w.percentile(50),0);
        assertEquals(100,w.percentile(90),0);
        assertEquals(800,w.percentile(91),0);
        assertEquals(before,w.csv());
        assertEquals(1600,w.received);
        assertEquals(800,w.slice(1,2).received);
        assertEquals(9*S,w.slice(1,2).duration);
    }
    @Test public void selectsLongestContiguousStallWithinOneAttempt(){
        TransferTrace t=new TransferTrace();
        t.start(0,0);t.record(S,4,false);t.record(2*S,4,false);t.record(4*S,4,true);
        t.start(9*S,4);t.record(11*S,4,true);
        TransferTrace.Window w=t.window(60);
        assertEquals(1,w.longestStart);assertEquals(2,w.longestEnd);
        assertEquals(3*S,w.slice(w.longestStart,w.longestEnd).zero);
        assertEquals(-1,w.slice(0,0).longestStart);
        assertEquals(0,w.slice(1,1).percentile(100),0);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsEmptySlice(){
        new TransferTrace().window(60).slice(0,0);
    }
    private static final long S=1_000_000_000L;
    @Test public void retriesExcludeWaitAndSplitZeroRuns(){
        TransferTrace t=new TransferTrace();
        t.start(0,100);
        t.record(S,400,false);
        t.record(3*S,400,true);
        t.start(100*S,400);
        t.record(101*S,400,false);
        t.record(103*S,700,true);
        TransferTrace.Window w=t.window(60);
        assertEquals(6*S,w.duration);assertEquals(3*S,w.zero);
        assertEquals(2*S,w.longest);assertEquals(2,w.attempts);
        assertEquals(100,w.mean,.0001);
        assertTrue(w.csv().contains("2,6000000000,2000000000,300,150\r\n"));
        assertEquals(150,t.window(1).mean,.0001);
    }
    @Test public void immediateCallbacksDoNotSwallowBytesAndLateReportsAreIgnored(){
        TransferTrace t=new TransferTrace();
        t.start(0,1000);t.record(10,1001,false);t.record(S/10,1090,true);t.record(S,1100,false);
        assertEquals(1,t.window(60).samples.length);
        assertEquals(900,t.window(60).mean,.0001);
    }
    @Test public void rollingWindowAndReset(){
        TransferTrace t=new TransferTrace();t.start(0,0);
        for(int i=1;i<=75;i++)t.record(i*S,i*2,false);
        TransferTrace.Window snapshot=t.window(100);t.reset();
        assertEquals(0,t.window(60).samples.length);
        assertEquals(60,snapshot.samples.length);assertEquals(60*S,snapshot.duration);
        assertEquals(2,snapshot.mean,.0001);
    }
}
