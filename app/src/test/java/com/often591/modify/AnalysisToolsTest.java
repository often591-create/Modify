package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;
import java.time.ZoneOffset;
import java.util.*;

public class AnalysisToolsTest {
    @Test public void digestsUseExactUtf8()throws Exception{
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            LocalCodec.run(13,"abc",8,ZoneOffset.UTC));
        assertEquals(128,LocalCodec.run(14,"",8,ZoneOffset.UTC).length());
        assertEquals("cbf43926",LocalCodec.run(15,"123456789",8,ZoneOffset.UTC));
        assertEquals("00000000",LocalCodec.run(15,"",8,ZoneOffset.UTC));
    }
    @Test public void normalizationAndSavedChains()throws Exception{
        assertEquals("é",new TransformChain("0,17,16").apply("é",16,ZoneOffset.UTC));
        assertEquals("A\nB",new TransformChain("1,18,19").apply("Ａ\nＢ",8,ZoneOffset.UTC));
        assertEquals("c3a9",new TransformChain("0,16,6").apply("e\u0301",8,ZoneOffset.UTC));
    }
    @Test public void badChainRejected(){
        try{new TransformChain("1,20");fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void percentileUsesRetainedLaps(){
        SessionClock c=new SessionClock(0);
        c.toggle(0);
        for(int n=1;n<=31;n++)c.lap(n*(n+1)/2);
        assertEquals(2,c.percentile(1));assertEquals(16,c.percentile(50));
        assertEquals(28,c.percentile(90));assertEquals(31,c.percentile(100));
    }
    @Test public void exactMiBBoundaries(){
        long m=1048576;
        ApkFootprint a=new ApkFootprint(new long[]{-1,0,10*m-1,10*m,50*m,100*m,500*m},new int[7]);
        assertEquals(2,a.bands.get(-1).missing);
        assertEquals(10*m-1,a.bands.get(0).bytes);
        assertEquals(10*m,a.bands.get(1).bytes);
        assertEquals(500*m,a.bands.get(4).bytes);
        long sum=0;for(ApkFootprint.Group b:a.bands.values())sum+=b.bytes;
        assertEquals(a.all.bytes,sum);
    }
    @Test public void grantPairsIgnoreUndeterminedAndDenied(){
        List<AccessPolicy.Row> rows=new ArrayList<>();
        for(int mask:new int[]{7,3,1,0})rows.add(new AccessPolicy.Row("org.app"+mask,"",10001,33,false,1,1,15,7,mask));
        int[][] counts=PermissionIntersection.joint(rows);
        assertEquals(2,counts[0][1]);assertEquals(1,counts[1][2]);
        assertEquals(0,counts[0][3]);assertEquals(0,counts[1][0]);
    }
    @Test public void paradeKeepsPositionAndSkipsTransparency(){
        int[] rgb=Waveform.raster(new int[]{0xffff0000,0x00ffffff},2,0,true);
        assertEquals(1536,rgb.length);
        assertEquals(0xff6961,rgb[0]&0xffffff);
        assertEquals(0xff101621,rgb[1]);
        assertEquals(0x55e39e,rgb[255*6+2]&0xffffff);
        assertEquals(0x709cff,rgb[255*6+4]&0xffffff);
    }
    @Test public void lumaMatchesHistogram(){
        int[] pixels={0xff379afe};
        int y=new ToneBins(pixels).percentile(0,50);
        assertNotEquals(0xff101621,Waveform.raster(pixels,1,0,false)[255-y]);
    }
    @Test public void roundTripDuplicateParts(){
        String hash=String.join("",Collections.nCopies(64,"a"));
        List<String> rows=Arrays.asList(hash,hash);
        assertTrue(PackageDigestList.check(rows,String.join("\n",rows)).complete());
        assertFalse(PackageDigestList.check(rows,hash).complete());
    }
}
