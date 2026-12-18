package com.often591.modify;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class FieldFlowTest {
    private static final class Source implements BatchFlow.Source{
        int opens;
        public String name(int i){return "sample.txt";}
        public InputStream open(int i)throws IOException{
            opens++;
            if(i==1)throw new SecurityException();
            if(i==2)throw new FileNotFoundException();
            if(i==3||opens==1)throw new IOException("temporary");
            return new ByteArrayInputStream(new byte[]{1,2,3});
        }
    }
    @Test public void onlyTransientReadFailuresRetryOnce() throws Exception {
        Source s=new Source();int[] waits={0},progress={0};
        List<BatchFlow.Row> r=BatchFlow.run(s,4,15,Collections.emptyMap(),()->false,i->progress[0]=i,()->waits[0]++);
        assertEquals(2,waits[0]);assertEquals(6,s.opens);assertEquals(4,progress[0]);
        assertEquals("NEW",r.get(0).status);assertEquals(1,r.get(0).retries);
        assertEquals("ACCESS",r.get(1).status);assertEquals(0,r.get(1).retries);
        assertEquals("READ",r.get(2).status);assertEquals(0,r.get(2).retries);
        assertEquals("READ",r.get(3).status);assertEquals(1,r.get(3).retries);
    }
    @Test public void stopDuringRetryPreventsNextRead()throws Exception{
        Source s=new Source();boolean[] stop={false};
        try{BatchFlow.run(s,1,0,Collections.emptyMap(),()->stop[0],i->fail(),()->stop[0]=true);fail();}
        catch(InterruptedIOException expected){assertEquals(1,s.opens);}
    }
    @Test public void lightInspectionRetainsSha256AndNeverCertifiesEquality()throws Exception{
        byte[] input=new byte[200000];
        FileIntegrity.Result a=FileIntegrity.read(new ByteArrayInputStream(input),()->false,n->{},false);
        FileIntegrity.Result b=FileIntegrity.read(new ByteArrayInputStream(input),()->false,n->{});
        assertEquals(a.sha256,b.sha256);assertEquals("",a.sha512);
        assertFalse(a.sameContent(a));assertFalse(a.sameContent(b));assertTrue(b.sameContent(b));
    }
    @Test public void thermalUsesLiveHardwareOnly(){
        String cpu="Temperature{mValue=44.2, mType=0, mName=little, mStatus=0}\n";
        String hot=cpu.replace("44.2","60.7");
        String text="Cached temperatures:\n"+cpu.replace("44.2","101.5")+
            "Current temperatures from HAL:\n"+cpu+hot+cpu.replace("mType=0","mType=3")+
            "Temperature static thresholds from HAL:\n"+cpu.replace("mType=0","mType=1");
        double[] d=ThermalReadings.parse(text);
        assertEquals(60.7,d[0],.01);assertTrue(Double.isNaN(d[1]));assertEquals(44.2,d[2],.01);
        assertTrue(Double.isNaN(ThermalReadings.parse(cpu)[0]));
        assertTrue(Double.isNaN(ThermalReadings.parse(text+"\n"+BoundedCommandOutput.HEAD_MARKER)[0]));
    }
}
