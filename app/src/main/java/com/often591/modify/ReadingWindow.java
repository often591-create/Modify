package com.often591.modify;

import java.util.*;

final class ReadingWindow {
    static String csv(float[][] values,long[][] times){
        StringBuilder data=new StringBuilder();
        for(int series=0;series<2;series++)for(int i=0;i<times[series].length;i++){
            long time=times[series][i];
            if(time<=0)continue;
            float value=values[series][i];
            data.append(time).append(series==0?",CPU,":",RAM,");
            if(value>=0&&value<=100)data.append(value);
            data.append("\r\n");
        }
        return data.length()==0?"":"unix_ms,metric,percent\r\n"+data;
    }
    static final class Point {
        final long time;
        final float percent;
        Point(long time,float percent){this.time=time;this.percent=percent;}
    }
    final List<Point> recent=new ArrayList<>(),highest=new ArrayList<>();
    ReadingWindow(float[] levels,long[] times){
        for(int i=levels.length-1;i>=0;i--){
            if(times[i]!=0&&levels[i]>=0&&levels[i]<=100)recent.add(new Point(times[i],levels[i]));
        }
        highest.addAll(recent);
        highest.sort((a,b)->Float.compare(b.percent,a.percent));
    }
    float percentile(int p){
        if(highest.isEmpty())return Float.NaN;
        return highest.get(highest.size()-(int)Math.ceil(p*highest.size()/100.0)).percent;
    }
    int atLeast(int threshold){
        int n=0;
        for(Point sample:highest)if(sample.percent>=threshold)n++;
        return n;
    }
}
