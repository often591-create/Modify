package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class GeneralDepthTest {
    private static String repeated(String c,int n){return String.join("",Collections.nCopies(n,c));}
    private final String a=repeated("a",64),b=repeated("b",128),c=repeated("c",64);
    private final FileIntegrity.Result one=new FileIntegrity.Result(8,a,b);
    private final FileIntegrity.Result two=new FileIntegrity.Result(9,c,b);

    @Test public void benchKeepDifferentCopiesInEachSet(){
        BenchPolicy.Groups g=BenchPolicy.group(Arrays.asList(one,two,one,null,two,one));
        int[] picks=BenchPolicy.keepers(g);
        assertArrayEquals(new boolean[]{false,false,true,false,true,true},BenchPolicy.deselect(g,picks));
        picks[g.group[0]]=5;picks[g.group[1]]=4;
        assertArrayEquals(new boolean[]{true,true,true,false,false,false},BenchPolicy.deselect(g,picks));
        picks[g.group[0]]=3;
        assertThrows(IllegalArgumentException.class,()->BenchPolicy.deselect(g,picks));
    }
    @Test public void installTracksInputLinesAndDuplicateMultiplicity(){
        PackageDigestList.Result r=PackageDigestList.check(Arrays.asList(a,c,a),"\ufeff"+a+"\n\nbad\n"+a+"  base.apk\n"+a);
        assertEquals(Integer.valueOf(0),r.byLine.get(1));assertFalse(r.byLine.containsKey(2));
        assertEquals(Integer.valueOf(-2),r.byLine.get(3));assertEquals(Integer.valueOf(2),r.byLine.get(4));
        assertEquals(Integer.valueOf(-1),r.byLine.get(5));assertEquals(Arrays.asList(1),r.unlisted);
        assertFalse(r.complete());
    }
    @Test public void convertUsesCurrentPositionsAndAtomicUndo(){
        BatchOrder d=new BatchOrder(Arrays.asList("c","a","a","b"));
        d.move(3,0);d.arrange("3-1，4");assertEquals(Arrays.asList(1,0,3,2),d.indices());
        for(String bad:new String[]{"1,1","0","1-3,2","5","2,","-3","1-100","1,,2",""}){
            assertThrows(IllegalArgumentException.class,()->d.arrange(bad));
        }
        d.restore(false);assertEquals(Arrays.asList(3,0,1,2),d.indices());
        d.restore(true);d.arrange("4,1");assertEquals(Arrays.asList(2,1),d.indices());
    }
    @Test public void integrityDualRequiresIndependentEvidence(){
        String input=a+"  A\n"+b+"  A\n"+a+"  B\n"+a+"  B\n"+a+"  C\n"+c+"  C\n"+c+"  D\n"+b+"  D\nbad";
        Map<String,FileIntegrity.Identity> ids=FileIntegrity.identities(FileIntegrity.review(one,input));
        assertEquals(4,ids.size());assertEquals(0,ids.get("A").state());assertEquals(1,ids.get("B").state());
        assertEquals(3,ids.get("C").state());assertEquals(2,ids.get("D").state());
    }
    @Test public void photoUsesIdenticalOpaquePixelsAndBounds(){
        int[] left={0xff000000,0xffff0000,0x00ffffff,0xff00ff00};
        int[] right={0xff112233,0x00ff0000,0xffffffff,0xff00ff00};
        RegionStats s=new RegionStats(left,right,2,0,100,0,100);
        assertEquals(2,s.count);assertEquals(8.5,s.mean(1,1),0);
        assertEquals(2,s.clipped[0][1]);assertEquals(1,s.clipped[1][1]);
        assertEquals(0,new RegionStats(left,right,2,50,100,0,50).count);
        assertThrows(IllegalArgumentException.class,()->new RegionStats(left,right,2,20,20,0,50));
    }
    @Test public void networkOverlapsCountEachMillisecondOnce(){
        SessionCoverage s=new SessionCoverage(new long[]{1,2,4,5,8,9},new long[]{5,7,5,8,0,9});
        assertEquals(7,s.union);assertEquals(5,s.overlap);assertEquals(3,s.peak);assertEquals(2,s.excluded);
        assertEquals(Arrays.asList(0,1,2),s.spans.get(0).rows);
        assertEquals(0,new SessionCoverage(new long[]{1,5},new long[]{5,7}).overlap);
    }
    @Test public void audioBreaksAtPauseOrMissingAndEvicts(){
        AudioTimeline t=new AudioTimeline();
        AudioSnapshot x=new AudioSnapshot("1","A\n\nB"),y=new AudioSnapshot("2","B\n\nA");
        t.add(1,x);t.add(5,y);t.pause();t.add(9,y);t.add(10,null);t.add(11,x);
        assertEquals(4,t.spans().size());assertEquals(2,t.spans().get(3).count);
        for(int i=0;i<80;i++)t.add(50+i,x);
        assertEquals(1,t.spans().size());assertEquals(60,t.spans().get(0).count);
        t.clear();assertTrue(t.spans().isEmpty());
    }
    @Test public void incidentRequiresRecurrenceAndDistinctSourceLines(){
        List<IncidentIndex.Event> data=new ArrayList<>();
        for(int i=0;i<3;i++){
            String stamp="12-16 01:0"+i+":08";
            data.add(new IncidentIndex.Event(0,10*i+1,0,stamp,"a"));
            data.add(new IncidentIndex.Event(1,10*i+1,0,stamp,"b"));
            if(i>0)data.add(new IncidentIndex.Event(1,10*i+2,0,stamp,"b"));
        }
        assertEquals(2,IncidentWindows.recurring(new IncidentWindows(data,60,false).buckets).get(0).hits.size());
        assertTrue(IncidentWindows.recurring(new IncidentWindows(data,60,true).buckets).isEmpty());
        assertTrue(IncidentWindows.recurring(new IncidentWindows(data,300,false).buckets).isEmpty());
    }
    @Test public void tvPulseAlternationCarrierEdgesAndInvalidTiming(){
        PulseTrain t=new PulseTrain(new int[]{600,800,100,200,20});
        assertEquals(1720,t.total);assertEquals(720,t.on);
        assertTrue(PulseTrain.supported(38000,38000,40000));assertFalse(PulseTrain.supported(40001,38000,40000));
        assertThrows(IllegalArgumentException.class,()->new PulseTrain(new int[]{1,0}));
    }
    @Test public void clockPausePhaseBoundariesAndNoTrailingRest(){
        SessionClock c=new SessionClock(0,3,3,2);
        c.toggle(100);assertEquals(13000,c.duration);assertEquals(1,c.round(3000));
        assertTrue(c.resting(3000));assertEquals(2000,c.phaseLeft(3000));
        c.toggle(4100);assertEquals(9000,c.shown(10000));c.toggle(20000);
        assertEquals(2,c.round(c.passed(21000)));assertEquals(3000,c.phaseLeft(5000));
        assertEquals(0,c.shown(29000));assertFalse(c.running);assertFalse(c.resting(13000));
        assertEquals(13000,c.reset().duration);
        assertThrows(IllegalArgumentException.class,()->new SessionClock(1440,0,2,0));
        assertThrows(IllegalArgumentException.class,()->new SessionClock(0,0,2,1));
    }
}
