package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;

public class ApkFootprintTest {
    @Test public void ordersBySizeAndKeepsOriginalIndices(){
        ApkFootprint f=new ApkFootprint(new long[]{-1,5,20,5,10},new int[]{23,23,34,23,23});
        assertEquals(40,f.all.bytes);
        assertEquals(1,f.all.missing);
        assertEquals(Arrays.asList(2,4,1),f.largest.rows);
        assertEquals(Arrays.asList(4,1,3,0),f.targets.get(23).rows);
        assertEquals(20,f.targets.get(23).bytes);
    }
    @Test public void exactThresholdAndUnknown(){
        assertEquals(1,new ApkFootprint(new long[]{4,1},new int[]{34,34}).largest.rows.size());
        ApkFootprint f=new ApkFootprint(new long[]{0,-1},new int[]{-1,0});
        assertTrue(f.largest.rows.isEmpty());
        assertEquals(2,f.targets.get(0).missing);
    }
}
