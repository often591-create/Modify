package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class FrameSeriesTest {
    @Test public void independentDeadlinesAndMissingCallbacks(){
        FrameSeries b=new FrameSeries();
        b.add(new FrameSeries.Frame("a",10,10,5,5,0,false,true));
        b.add(new FrameSeries.Frame("b",11,10,5,6,4,true,false));
        b.add(new FrameSeries.Frame("b",-1,10,5,6,0,false,true));
        FrameSeries.Stats s=new FrameSeries.Stats(b.snapshot());
        assertEquals(2,s.count);assertEquals(1,s.slow);assertEquals(4,s.lost);
        assertEquals(1,s.estimated);assertEquals(11,s.p95);assertEquals(10,s.p50);
        assertEquals(1,FrameSeries.byPage(b.snapshot(),true).size());
    }
    @Test public void boundedFrameHistory(){
        FrameSeries b=new FrameSeries();
        for(int i=0;i<5000;i++)b.add(new FrameSeries.Frame("test",i,10,0,0,0,false,true));
        assertEquals(4096,b.snapshot().size());assertEquals(904,b.evicted);
        assertEquals(904,b.snapshot().get(0).total);
    }
}
