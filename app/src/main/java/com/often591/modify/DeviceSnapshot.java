package com.often591.modify;

import android.app.ActivityManager;
import android.content.Context;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.StatFs;
import android.text.format.Formatter;

/** Read from Android counters, never infer missing data from another counter. */
final class DeviceSnapshot {
    int battery=-1;
    long ram=-1,available=-1,disk=-1,free=-1;
    static DeviceSnapshot read(Context app) {
        DeviceSnapshot s=new DeviceSnapshot();
        try{
            BatteryManager b=app.getSystemService(BatteryManager.class);
            if(b!=null){ int n=b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY); if(n>=0&&n<=100)s.battery=n; }
        }catch(RuntimeException ignored){}
        try{
            ActivityManager m=app.getSystemService(ActivityManager.class);
            if(m!=null){
                ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();m.getMemoryInfo(info);
                s.ram=info.totalMem;s.available=info.availMem;
            }
        }catch(RuntimeException ignored){}
        try{
            StatFs fs=new StatFs(Environment.getDataDirectory().getPath());
            s.disk=fs.getTotalBytes();s.free=fs.getAvailableBytes();
        }catch(RuntimeException ignored){}
        return s;
    }
    static int used(long total,long free) {
        return total<=0||free<0||free>total?-1:(int)Math.round(100d*(total-free)/total);
    }
    static String percent(int v) {return v>=0 && v<=100?v+"%":"—";}
    static String size(Context c,long total,long free) {
        return used(total,free)<0?"—":Formatter.formatShortFileSize(c,total-free)+" / "+Formatter.formatShortFileSize(c,total)
                +"\n"+c.getString(R.string.desk_available)+"  "+Formatter.formatShortFileSize(c,free);
    }
}
