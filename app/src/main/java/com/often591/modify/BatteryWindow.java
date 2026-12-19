package com.often591.modify;

/** Battery terminal estimate. Only integrate adjacent valid, unplugged discharge readings. */
final class BatteryWindow {
    private double previous=Double.NaN,energy;
    private long tick,covered,first=-1,skipped;
    private double peak=Double.NaN;
    void clear(){previous=Double.NaN;energy=0;tick=covered=skipped=0;first=-1;peak=Double.NaN;}
    // A plug/unplug between two samples invalidates the entire trapezoid.
    void interrupt(){previous=Double.NaN;}
    static boolean discharging(int plugged,int status){
        return plugged==0&&status==android.os.BatteryManager.BATTERY_STATUS_DISCHARGING;
    }
    static double watts(long ua,int mv){
        if(ua==0||ua==Long.MIN_VALUE||ua==Integer.MIN_VALUE||ua==Integer.MAX_VALUE||mv<=0||mv>30000||ua>100000000||ua< -100000000)return Double.NaN;
        return -ua*1e-6*mv*.001;
    }
    void append(double[] row,long now,int period,boolean discharging){
        row[15]=row[16]=row[17]=row[27]=Double.NaN;
        double w=row[14];
        if(!discharging||!Double.isFinite(w)||w<=0)w=Double.NaN;
        if(Double.isFinite(w)&&(!Double.isFinite(peak)||w>peak))peak=w;
        long elapsed=now-tick;
        if(Double.isFinite(w)&&Double.isFinite(previous)&&elapsed>0&&elapsed<=period*2L){
            energy+=(previous+w)*.5*elapsed/3600d;
            covered+=elapsed;
        }else if(first>=0&&elapsed>0)skipped++;
        if(first<0)first=now;
        if(now>first)row[27]=100d*covered/(now-first);
        row[28]=peak;
        row[29]=skipped;
        previous=w;tick=now;
        if(covered>0){
            row[15]=energy;
            row[16]=covered/1000d;
            row[17]=energy*3600d/covered;
        }
    }
}
