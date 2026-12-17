package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;
public class SignalWindowTest {
    @Test public void copiedSensorArrayAndTime(){
        SignalWindow w=new SignalWindow();float[] values={1,2,3};
        assertTrue(w.add(10,values));values[0]=5;
        assertFalse(w.add(10,values));assertTrue(w.add(100000010L,values));
        assertEquals(10,w.hz(),1e-8);
        assertArrayEquals(new double[]{4,0,4,2,2},w.axis(0,1),0);
        assertFalse(w.add(100000020L,new float[]{Float.NaN}));
    }
    @Test public void boundAndReset(){
        SignalWindow w=new SignalWindow();
        for(int i=0;i<1000;i++)assertTrue(w.add(i,new float[]{i}));
        assertEquals(300,w.points.size());assertEquals(700,w.axis(0,0)[1],0);
        w.add(1000,new float[]{0,1});assertEquals(1,w.points.size());assertTrue(Double.isNaN(w.hz()));
    }
}
