package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class ClipMapTest {
    @Test public void ignoresOldClippingAndTransparency(){
        ClipMap map=new ClipMap(new int[]{0xff222222,0xffeeeeee,-1,0,0xff000000},
                new int[]{0xff000000,-1,-1,-1,0xff000000},0);
        assertEquals(4,map.valid);assertEquals(1,map.high);assertEquals(1,map.low);
        assertEquals(0,map.overlay[3]);assertEquals(ClipMap.LOW,map.overlay[0]);
    }
    @Test public void separatesChannels(){
        int[] a={0xff303030},b={0xffff3000};
        assertEquals(1,new ClipMap(a,b,1).high);
        assertEquals(0,new ClipMap(a,b,2).high);
        assertEquals(1,new ClipMap(a,b,3).low);
        assertEquals(0,new ClipMap(a,b,0).low);
    }
}
