package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReadingWindowTest {
    @Test public void changingCpuSourceSplitsRunsAndDoesNotChangeFrozenSnapshot(){
        int[] sources={1,1,2,2};
        ReadingWindow w=new ReadingWindow(new float[]{80,90,95,85},
                new long[]{1,1001,2001,3001},sources);
        sources[2]=1;
        ReadingWindow.Runs r=w.runs(80,1000);
        assertEquals(1,r.sourceBreaks);assertEquals(2,r.count);
        assertEquals(2000,r.observedMs);assertEquals(2000,r.aboveMs);
        assertEquals(2,w.recent.get(1).source);
        assertEquals(1,r.segments.get(0).source);assertEquals(2,r.segments.get(1).source);
    }
    @Test public void gapsAndClockReversalSplitThresholdRuns(){
        ReadingWindow w=new ReadingWindow(new float[]{0,80,90,Float.NaN,85,90,95,70,91},
                new long[]{0,10,20,30,40,50,49,60,70});
        ReadingWindow.Runs r=w.runs(80,10);
        assertEquals(1,w.missing());assertEquals(4,r.count);assertEquals(2,r.longest);
        assertEquals(40,r.start);assertEquals(50,r.end);
        assertEquals(0,w.runs(100,10).longest);
        assertEquals(1,r.clockBreaks);
        assertEquals(20,r.aboveMs);
        assertEquals(41,r.observedMs);
    }
    @Test public void longPausesDoNotInflateObservedTime(){
        ReadingWindow w=new ReadingWindow(new float[]{81,93,99,90,70,85},
                new long[]{1000,3000,9000,10000,11000,12000});
        ReadingWindow.Runs r=w.runs(80,1000);
        assertEquals(1,r.delays);assertEquals(3,r.count);
        assertEquals(3000,r.aboveMs);assertEquals(5000,r.observedMs);
        assertEquals(93,r.segments.get(0).peak,0);
        assertEquals(9000,r.segments.get(1).start);
        assertEquals(12000,r.segments.get(2).end);
        assertEquals(9000,w.runs(80,5000).aboveMs);
        assertEquals(0,w.runs(80,5000).delays);
    }
    @Test public void isolatedAndRepeatedTimesNeverContributeDuration(){
        ReadingWindow w=new ReadingWindow(new float[]{100,100,Float.NaN,101,80},
                new long[]{1,1,2,3,4});
        ReadingWindow.Runs r=w.runs(80,1000);
        assertEquals(3,r.count);assertEquals(1,r.clockBreaks);
        assertEquals(0,r.aboveMs);assertEquals(0,r.observedMs);
        assertEquals(2,w.missing());
        assertFalse(ReadingWindow.connects(0,1,1000));
        assertFalse(ReadingWindow.connects(1,Long.MAX_VALUE,5000));
    }
    @Test public void copyHasIndependentOrdersAndIgnoresMissingReadings(){
        float[] readings={Float.NaN,20,80,100,50};
        ReadingWindow w=new ReadingWindow(readings,new long[]{1,2,3,4,5});
        readings[4]=0;
        assertEquals(4,w.recent.size());assertEquals(5,w.recent.get(0).time);
        assertEquals(4,w.highest.get(0).time);
        assertEquals(50,w.percentile(50),0);assertEquals(100,w.percentile(95),0);
        assertEquals(2,w.atLeast(80));
        assertTrue(Float.isNaN(new ReadingWindow(new float[]{Float.NaN},new long[]{0}).percentile(95)));
    }
}
