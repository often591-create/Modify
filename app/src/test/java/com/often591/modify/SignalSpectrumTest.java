package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class SignalSpectrumTest {
    @Test public void resolvesTwoAxesAndRejectsDc(){
        SignalWindow data=new SignalWindow();
        for(int n=0;n<200;n++)data.add(500L+n*20000000L,new float[]{
            (float)(12+2*Math.sin(2*Math.PI*n/10)),(float)Math.cos(2*Math.PI*n/5),9});
        SignalSpectrum s=new SignalSpectrum(data);
        assertEquals(5,s.resolution*s.peak[0],1e-6);assertEquals(2,s.amplitudes[0][s.peak[0]],.001);
        assertEquals(10,s.resolution*s.peak[1],1e-6);assertEquals(0,s.peak[2]);
        assertTrue(SignalSpectrum.csv(data).startsWith("elapsed_ns,x,y,z\r\n0,"));
    }
    @Test public void timingGapSuppressesPeaks(){
        SignalWindow data=new SignalWindow();
        for(int n=0;n<50;n++)data.add(n*1000L+(n>=20?3000:0),new float[]{n});
        SignalSpectrum s=new SignalSpectrum(data);
        assertTrue(s.jitter>.2);assertEquals(0,s.peak[0]);
    }
}
