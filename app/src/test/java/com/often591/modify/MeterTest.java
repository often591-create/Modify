package com.often591.modify;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class MeterTest {
    @Test public void android17LayerIdentityPreserved(){
        String surface="b9ec227 SurfaceView[com.demo/com.demo.Game](BLAST)#2267";
        String wrapped="RequestedLayerState{"+surface+" parentId=2266}";
        GameFrames reader=new GameFrames(args->{
            if(args.length==3)return "Background for "+surface+"\n"+wrapped+"\nVRI-com.demo/com.demo.Game#2260";
            assertEquals(surface,args[3]);
            long t=System.nanoTime()-500000000L;
            StringBuilder raw=new StringBuilder("16666666\n");
            for(int i=0;i<=12;i++)raw.append("1 ").append(t+i*33333333L).append(" 1\n");
            return raw.toString();
        });
        assertEquals(30,reader.readGame("com.demo").fps,.001);
        assertTrue(GameFrames.candidates("Background for "+surface,"com.demo").isEmpty());
    }
    @Test public void ordinaryWindowCannotMasqueradeAsGame(){
        GameFrames reader=new GameFrames(args->{
            assertEquals("--list",args[2]);
            return "VRI-com.demo/com.demo.SurfaceViewActivity#5";
        });
        assertNull(reader.readGame("com.demo"));
    }
    @Test public void producerRateIndependentFromRefresh(){
        for(int hz:new int[]{60,90,120}){
            StringBuilder raw=new StringBuilder().append(1000000000/hz).append("\n");
            for(int i=0;i<=30;i++)raw.append("0 ").append(1000000000L+i*1000000000L/30).append(" 1\n");
            GameFrames.Sample s=GameFrames.parse(raw.toString(),2000000000L,0);
            assertEquals(30,s.fps,.001);
            assertEquals(30,s.intervals);
        }
    }
    @Test public void unpluggedEndpointsDoNotBridgeCharging(){
        BatteryWindow w=new BatteryWindow();double[] row=new double[30];row[14]=3.6;
        w.append(row,0,1000,true);w.interrupt();w.append(row,1000,1000,true);
        assertTrue(Double.isNaN(row[15]));assertEquals(1,row[29],0);
        w.append(row,2000,1000,true);assertEquals(1,row[15],1e-8);assertEquals(50,row[27],0);
        assertFalse(BatteryWindow.discharging(1,3));assertFalse(BatteryWindow.discharging(0,2));
    }
    @Test public void gapTailAndCoverage(){
        GameFrames.Sample s=GameFrames.parse("1 100000000 0\n1 125000000 0\n1 200000000 0\n",200000000,0);
        assertEquals(50,s.slowPercent,0);assertEquals(.1,s.seconds,1e-8);
        assertEquals(75,s.p99,0);assertEquals(75,s.worst,0);
    }
    @Test public void dischargeQualityExcludesChargingAndResets(){
        BatteryWindow w=new BatteryWindow();double[] row=new double[30];
        row[14]=2;w.append(row,0,1000,true);w.append(row,1000,1000,true);
        row[14]=6;w.append(row,2000,1000,false);
        assertEquals(50,row[27],0);assertEquals(2,row[28],0);assertEquals(1,row[29],0);
        w.clear();row[14]=1;w.append(row,3000,1000,true);
        assertEquals(1,row[28],0);assertEquals(0,row[29],0);
    }
    @Test public void layerOwnershipAndWrapper(){
        String v="VRI-com.demo/com.demo.Game#54",s="SurfaceView[com.demo/com.demo.Game](BLAST)#85";
        assertEquals(Collections.singletonList(v),GameFrames.candidates("RequestedLayerState{"+v+" parentId=42}", "com.demo"));
        assertEquals(Collections.singletonList(s),GameFrames.candidates(v+"\n"+s+"\ncom.demo.fake/.Ad","com.demo"));
        assertTrue(GameFrames.candidates("other.com.demo/.Game\nActivityRecord{ com.demo/.Game}","com.demo").isEmpty());
        assertTrue(GameFrames.candidates(v,"").isEmpty());
    }
    @Test public void presentationTimesNotRefreshRate(){
        StringBuilder text=new StringBuilder("8333333\n0 9223372036854775807 1\n0 0 0\n");
        for(int i=0;i<=30;i++)text.append("0 ").append(2000000000L+i*25000000L).append(" 1\n");
        text.append("0 2750000000 1\n");
        GameFrames.Sample s=GameFrames.parse(text.toString(),2800000000L,0);
        assertEquals(40,s.fps,.001);assertEquals(25,s.p95,0);assertEquals(30,s.intervals);assertEquals(0,s.slow);
        assertNull(GameFrames.parse(text.toString(),2800000000L,s.last));
        assertNull(GameFrames.parse(text.toString(),3700000000L,0));
        assertNull(GameFrames.parse("Permission denied",100,0));
    }
    @Test public void countLongGaps(){
        GameFrames.Sample s=GameFrames.parse("1 100000000 0\n1 125000000 0\n1 200000000 0\n",200000000,0);
        assertEquals(1,s.slow);assertEquals(75,s.p95,0);
    }
    @Test public void batterySignUnitsAndSentinels(){
        assertEquals(4.2,BatteryWindow.watts(-1000000,4200),1e-6);
        assertEquals(-2,BatteryWindow.watts(500000,4000),1e-6);
        assertTrue(Double.isNaN(BatteryWindow.watts(Long.MIN_VALUE,4000)));
        assertTrue(Double.isNaN(BatteryWindow.watts(500000,0)));
    }
    @Test public void integrateOnlyAdjacentUnpluggedSamples(){
        BatteryWindow w=new BatteryWindow();double[] row=new double[30];Arrays.fill(row,Double.NaN);
        row[14]=2;w.append(row,0,2000,true);assertTrue(Double.isNaN(row[15]));
        row[14]=4;w.append(row,3600,2000,true);assertEquals(3,row[15],1e-8);
        w.append(row,5000,2000,false);w.append(row,6800,2000,true);w.append(row,15000,2000,true);
        assertEquals(3,row[15],1e-8);assertEquals(3.6,row[16],1e-8);
        w.append(row,16800,2000,true);assertEquals(5,row[15],1e-8);assertEquals(5/1.5,row[17],1e-8);
        w.clear();Arrays.fill(row,Double.NaN);w.append(row,18000,2000,true);assertTrue(Double.isNaN(row[15]));
    }
    @Test public void readOnlyFixedDeviceQueries()throws Exception{
        List<String> calls=new ArrayList<>();
        String text=FleetReading.collect((q,l,t)->{calls.add(q);return q.equals("dumpsys battery")?
            "  level: 5\n  scale: 10\n  voltage: 3921\n  temperature: 332\n":"device";});
        assertEquals(Arrays.asList("getprop ro.product.model","getprop ro.build.version.release","dumpsys battery"),calls);
        assertTrue(text.contains("50%"));assertTrue(text.contains("33.2°C"));assertTrue(text.contains("3921 mV"));
        assertFalse(FleetReading.collect((q,l,t)->"unknown").contains("0%"));
    }
}
