package com.often591.modify;

import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class UpgradeTest {
    @Test public void wholeSessionHistogramRetainsEarlierSlowFrames(){
        FrameSession s=new FrameSession();
        long[] normal=new long[100];Arrays.fill(normal,10000000L);
        assertTrue(Double.isNaN(s.low(100)));
        s.add(new long[]{0,-4,1000000001,100000000L});
        for(int i=0;i<99;i++)s.add(normal);
        assertEquals(9901,s.intervals());
        assertEquals(100,s.windows());
        assertEquals(9901/99.1,s.fps(),.0001);
        assertEquals(10/.19,s.low(1000),.0001);
        assertEquals(100/1.09,s.low(100),.0001);
        assertEquals(100d/9901,s.slowPercent(),.0001);
        s.clear();assertEquals(0,s.intervals());assertTrue(Double.isNaN(s.fps()));
    }
    @Test public void comparisonUsesCoverageAndElapsedTime(){
        List<double[]> data=new ArrayList<>();
        for(int i=0;i<21;i++){
            double[] d=new double[30];d[3]=i<10?30:33;d[21]=i<10?60:40;d[26]=1;
            data.add(d);
        }
        data.get(10)[21]=1000;
        TraceRanges r=new TraceRanges(data);assertTrue(r.warmerDrop());assertFalse(r.gain());
        assertEquals(60,r.first.fps(),0);assertEquals(40,r.last.fps(),0);
        data.get(11)[3]=Double.NaN;assertFalse(new TraceRanges(data).warmerDrop());
        Collections.reverse(data);assertTrue(new TraceRanges(data).gain());
        for(int i=0;i<3;i++)data.get(i)[26]=Double.NaN;
        assertFalse(new TraceRanges(data).comparable);
    }

    @Test public void acceptedIntervalsNotWindowAverages(){
        FrameTail tail=new FrameTail(2);
        long[] first=new long[99];Arrays.fill(first,10000000L);
        tail.add(first);assertTrue(Double.isNaN(tail.result().one));
        tail.add(new long[]{50000000L});assertEquals(20,tail.result().one,.0001);
        assertTrue(Double.isNaN(tail.result().tenth));
        long[] next=new long[999];Arrays.fill(next,10000000L);
        tail.add(next);
        assertEquals(1000,tail.result().count);
        assertEquals(20,tail.result().tenth,.001);
        assertEquals(1000d/14,tail.result().one,.001);
        tail.clear();assertEquals(0,tail.result().count);
    }
    @Test public void rollingLossAndReplacement(){
        FrameTail tail=new FrameTail(60);
        for(int i=0;i<61;i++){tail.add(null);tail.replaceLatest(new long[]{10000000});}
        assertEquals(60,tail.result().count);
        for(int i=0;i<60;i++)tail.add(null);
        assertEquals(0,tail.result().count);
    }
    @Test public void historiesDoNotMix(){
        FleetHistory history=new FleetHistory();
        for(int i=0;i<8;i++)history.add("phone","time\nmodel\nlevel"+i);
        history.add("tablet","time\nmodel\nother");
        String report=history.report();
        assertTrue(report.contains("level2 → level7"));
        assertFalse(report.contains("level0"));assertFalse(report.contains("→ other"));
        for(int i=0;i<13;i++)history.add("test"+i,"data");
        assertEquals(12,history.size());assertFalse(history.report().contains("phone"));
        history.clear();assertTrue(history.isEmpty());
    }
    @Test public void invalidHudPreferencesHaveDeterministicFallback(){
        assertEquals(Arrays.asList(3,0,1,2,4),HudOptions.order("3,3,-1,6,abc"));
    }
    @Test public void temporaryFailureRecoversWithoutReplayingGoodFiles()throws Exception{
        int[] calls=new int[3];
        List<BatchFlow.Row> rows=BatchFlow.run(new BatchFlow.Source(){
            public String name(int i){return "f"+i;}
            public InputStream open(int i)throws IOException{
                calls[i]++;
                if(i==2)throw new FileNotFoundException();
                if(i==1&&calls[i]<4)throw new IOException();
                return new ByteArrayInputStream(new byte[]{1,2});
            }
        },3,4,new HashMap<>(),()->false,i->{},new BatchFlow.Recovery(){
            public int limit(){return 3;}
            public void waitBeforeRetry(){}
        });
        assertArrayEquals(new int[]{1,4,1},calls);
        assertEquals(1,rows.get(1).duplicate);assertEquals(3,rows.get(1).retries);
        assertFalse(rows.get(2).ok());
    }
}
