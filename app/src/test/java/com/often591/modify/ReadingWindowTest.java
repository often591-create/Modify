package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReadingWindowTest {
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
