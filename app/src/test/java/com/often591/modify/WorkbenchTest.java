package com.often591.modify;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class WorkbenchTest {
    private static FileIntegrity.Result read(byte...bytes)throws Exception{
        return FileIntegrity.read(new ByteArrayInputStream(bytes),()->false,n->{});
    }
    @Test public void duplicatesRequireAllThreeProperties()throws Exception{
        FileIntegrity.Result a=read((byte)1),b=read((byte)2);
        BenchPolicy.Groups g=BenchPolicy.group(Arrays.asList(a,b,null,
                new FileIntegrity.Result(1,a.sha256,b.sha512),
                new FileIntegrity.Result(2,a.sha256,a.sha512),
                new FileIntegrity.Result(1,b.sha256,a.sha512),null));
        assertEquals(0,g.sets);assertEquals(0,g.copies);
    }
    @Test public void copiesAreCountedOnceInInputOrder()throws Exception{
        FileIntegrity.Result a=read((byte)7,(byte)8),b=read();
        BenchPolicy.Groups g=BenchPolicy.group(Arrays.asList(a,null,b,a,b,a));
        assertArrayEquals(new boolean[]{false,false,false,true,true,true},g.extra);
        assertArrayEquals(new int[]{1,0,2,1,2,1},g.group);
        assertEquals(2,g.sets);assertEquals(3,g.copies);assertEquals(4,g.bytes);
    }
    @Test public void resultSummaryNeverWrapsNegative(){
        FileIntegrity.Result r=new FileIntegrity.Result(Long.MAX_VALUE,"a","b");
        assertEquals(Long.MAX_VALUE,BenchPolicy.group(Arrays.asList(r,r,r)).bytes);
    }
    @Test public void namesCannotForgeAdditionalReportLines(){
        assertEquals("A__B_C__D",BenchPolicy.clean(" A\r\nB\u202eC/\\D "));
        assertEquals("",BenchPolicy.clean(null));
        assertEquals(256,BenchPolicy.clean(new String(new char[320]).replace('\0','x')).length());
    }
    @Test public void ratesUseActualElapsedTimeAndRejectCounterResets(){
        assertEquals(1000,TrafficHistory.rate(12,1512,1500));
        assertEquals(-1,TrafficHistory.rate(100,20,1000));
        assertEquals(-1,TrafficHistory.rate(-1,9,1000));
        assertEquals(-1,TrafficHistory.rate(1,2,0));
        assertEquals(-1,TrafficHistory.rate(0,20,8000));
        assertEquals(0,TrafficHistory.rate(15,15,999));
    }
    @Test public void gapsAndOldPeaksLeaveTheWindow(){
        TrafficHistory h=new TrafficHistory();
        h.add(1,0,0);h.add(1001,9000,1);
        assertEquals(9000,h.latest(h.down));
        h.breakLine();h.add(2001,30000,2);
        assertEquals(-1,h.latest(h.down));
        for(int i=3;i<=100;i++)h.add(1000L*i+1,30000+i,2*i);
        assertEquals(61,h.count);assertEquals(1,h.peak(h.down));assertEquals(2,h.peak(h.up));
        h.add(1,0,0);assertEquals(1,h.count);assertEquals(-1,h.latest(h.up));
    }
}
