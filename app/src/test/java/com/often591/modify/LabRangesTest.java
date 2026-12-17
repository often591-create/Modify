package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public class LabRangesTest {
    private LabRun recording(int length,int split){
        LabRun r=new LabRun(100000,1000);
        for(int i=0;i<length;i++){
            r.phase=i<split?0:1;
            r.append(new LabRun.Row(i*1000L,r.phase,1,i,81,25,4100,2,8,1,0,1));
        }
        return r;
    }
    @Test public void phaseBoundaryAndOriginalIndicesArePreserved(){
        LabRun run=recording(7,2);
        LabRanges ranges=new LabRanges(run);
        assertEquals(1,ranges.at(1));assertEquals(2,ranges.at(2));
        assertEquals(2,ranges.size(0));assertEquals(5,ranges.size(1));assertEquals(0,ranges.skipped());
        assertTrue(ranges.appliesTo(run));assertFalse(ranges.appliesTo(recording(7,2)));
        assertEquals("B #3 · 2.00 s",ranges.label(2));
        LabRun second=ranges.selection(1);
        assertEquals(5,second.rows.size());assertEquals(1,second.phase);
        assertEquals(0,new LabRun.Stats(second.rows,0,0,0).count);
        assertEquals(4,new LabRun.Stats(second.rows,0,1,0).mean,0);
        assertEquals(4000,LabSignals.timingOnly(second,1,-1,80).above);
        second.rows.clear();assertEquals(7,run.rows.size());
        ranges.move(2,4);assertEquals(2,ranges.skipped());
        run.rows.remove(6);assertFalse(ranges.appliesTo(run));
    }
    @Test public void disjointEvenWithExtremeOrRepeatedDragRequests(){
        LabRanges r=new LabRanges(recording(9,9));
        assertEquals(3,r.at(1));assertEquals(4,r.at(2));
        java.util.Random random=new java.util.Random(11);
        for(int i=0;i<2000;i++){
            r.move(random.nextInt(4),random.nextInt(30)-10);
            assertTrue(0<=r.at(0)&&r.at(0)<=r.at(1));
            assertTrue(r.at(1)<r.at(2));
            assertTrue(r.at(2)<=r.at(3)&&r.at(3)<9);
        }
    }
    @Test public void singletonsAndCrossPhaseIntervalsHaveNoInventedTime(){
        assertThrows(IllegalArgumentException.class,()->new LabRanges(recording(1,1)));
        LabRanges r=new LabRanges(recording(4,2));
        r.move(2,3);r.move(1,2);
        assertEquals(1000,LabSignals.timingOnly(r.selection(0),1,-1,0).above);
        assertEquals(0,LabSignals.timingOnly(r.selection(1),1,-1,0).observed);
    }
}
