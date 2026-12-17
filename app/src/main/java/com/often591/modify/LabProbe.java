package com.often591.modify;

import android.app.ActivityManager;
import android.content.*;
import android.net.TrafficStats;
import android.os.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class LabProbe {
    final AtomicBoolean cancelled=new AtomicBoolean();
    private final Context c;
    final long start;
    private long rx=-1,tx=-1,last;
    private MonitorData.Cpu previous;
    private Object session;
    LabProbe(Context c,long start){this.c=c.getApplicationContext();this.start=start;}
    LabRun.Row read(int phase){
        long now=SystemClock.elapsedRealtime();
        long in=TrafficStats.getTotalRxBytes(),out=TrafficStats.getTotalTxBytes();
        double down=LabRun.rate(rx,in,now-last),up=LabRun.rate(tx,out,now-last);
        rx=in;tx=out;last=now;
        double ram=Double.NaN,temp=Double.NaN,mv=Double.NaN,current=Double.NaN,heat=Double.NaN,cpu=Double.NaN;
        try{
            ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
            c.getSystemService(ActivityManager.class).getMemoryInfo(m);
            if(m.totalMem>0&&m.availMem>=0&&m.availMem<=m.totalMem)ram=100d*(m.totalMem-m.availMem)/m.totalMem;
        }catch(RuntimeException ignored){}
        try{
            Intent i=c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if(i!=null&&i.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)){
                int t=i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
                int v=i.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0);
                if(t>=-500&&t<=1500)temp=t/10d;
                if(v>0&&v<30000)mv=v;
                int a=c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if(a!=Integer.MIN_VALUE&&Math.abs((long)a)<=50000000)current=a/1000d;
            }
        }catch(RuntimeException ignored){}
        if(Build.VERSION.SDK_INT>=29)try{
            int status=c.getSystemService(PowerManager.class).getCurrentThermalStatus();
            if(status>=0&&status<=6)heat=status;
        }catch(RuntimeException ignored){}
        int source=0;
        Object id=Shell.connectionIdentity();
        if(id!=session){session=id;previous=null;}
        if(id!=null&&!cancelled.get())try{
            MonitorLoop.Sample s=new MonitorReader(c).read(MonitorLoop.Topic.CPU,cancelled);
            if(s.ok&&id==Shell.connectionIdentity()){
                Double value=s.cpu==null?s.systemCpuPercent:MonitorData.usage(previous,s.cpu);
                previous=s.cpu;
                if(value!=null&&value>=0&&value<=100){cpu=value;source=s.cpu==null?2:1;}
            }else previous=null;
        }catch(RuntimeException unavailable){previous=null;}
        return new LabRun.Row(now-start,phase,source,cpu,ram,temp,mv,current,LabRun.power(current,mv),down,up,heat);
    }
}
