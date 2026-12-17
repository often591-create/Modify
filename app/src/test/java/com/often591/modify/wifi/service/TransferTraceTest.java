package com.often591.modify.wifi.service;

import org.junit.Test;
import static org.junit.Assert.*;

public class TransferTraceTest {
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
