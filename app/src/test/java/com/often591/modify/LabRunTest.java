package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class LabRunTest {
    private LabRun.Row row(int t,int p,double n){return new LabRun.Row(t,p,0,n,0,0,0,0,0,0,0,0);}
    @Test public void splitAndMissing(){
        LabRun run=new LabRun(1000,1000);
        for(int i=1;i<=20;i++)run.append(row(i,0,i));
        run.append(row(21,0,Double.NaN));
        run.phase=1;run.append(row(22,1,0));
        LabRun.Stats a=new LabRun.Stats(run.rows,0,0,15);
        assertEquals(20,a.count);assertEquals(1,a.missing);assertEquals(6,a.above);
        assertEquals(19,a.p95,0);assertEquals(10.5,a.median,0);assertEquals(a.mean,a.median,0);
        assertEquals(0,new LabRun.Stats(run.rows,0,1,1).mean,0);
        assertTrue(run.csv().contains("1000,1000,21,A,,,0.0"));
        assertFalse(run.csv().contains("NaN"));
    }
    @Test public void discontinuitiesAndSignedPower(){
        assertEquals(1,LabRun.rate(0,2048,2000),0);
        assertTrue(Double.isNaN(LabRun.rate(1,0,1000)));
        assertTrue(Double.isNaN(LabRun.rate(-1,0,1000)));
        assertTrue(Double.isNaN(LabRun.rate(1,2,31000)));
        assertEquals(-2000,LabRun.power(-500,4000),0);
        assertTrue(Double.isNaN(LabRun.power(0,0)));
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsStaleSample(){
        LabRun run=new LabRun(1,1);run.phase=1;run.append(row(2,0,0));
    }
    @Test(expected=IllegalArgumentException.class) public void monotonic(){
        LabRun run=new LabRun(1,1);run.append(row(2,0,0));run.append(row(2,0,0));
    }
}
