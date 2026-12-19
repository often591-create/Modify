package com.often591.modify;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class TraceSummaryTest {
    @Test public void extremesKeepTimestampsAndIgnoreGaps(){
        List<double[]> data=Arrays.asList(new double[]{Double.NaN},new double[]{-3},new double[]{4},new double[]{4},new double[]{1});
        TraceSummary s=new TraceSummary(data,0);
        assertEquals(1,s.low);assertEquals(2,s.high);assertEquals(4,s.count);
        assertEquals(2.5,s.median,0);assertEquals(4,s.p95,0);
        assertEquals(-3,data.get(1)[0],0);
    }
    @Test public void nearestRankAndAllUnknown(){
        List<double[]> data=new ArrayList<>();
        for(int i=20;i>0;i--)data.add(new double[]{i,Double.POSITIVE_INFINITY});
        assertEquals(19,new TraceSummary(data,0).p95,0);
        TraceSummary s=new TraceSummary(data,1);
        assertEquals(-1,s.high);assertEquals(0,s.count);assertTrue(Double.isNaN(s.median));
    }
    @Test public void overlayIsBoundedAndClearable(){
        TraceReview log=new TraceReview();
        for(int i=0;i<85;i++)log.add(i,new double[]{i});
        assertEquals(60,log.times.size());assertEquals(25L,(long)log.times.get(0));
        assertEquals(84,log.rows.get(59)[0],0);
        log.clear();assertTrue(log.times.isEmpty());assertTrue(log.rows.isEmpty());
    }
}
