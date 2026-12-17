package com.often591.modify;

import java.util.*;

final class ReadingWindow {
    static String cpuLabel(int source){return source==1?"proc":source==2?"cpuinfo":"";}
    static String csv(float[][] values,long[][] times){
        return csv(values,times,null);
    }
    static String csv(float[][] values,long[][] times,int[] cpuSources){
        StringBuilder data=new StringBuilder();
        for(int series=0;series<2;series++)for(int i=0;i<times[series].length;i++){
            long time=times[series][i];
            if(time<=0)continue;
            float value=values[series][i];
            data.append(time).append(series==0?",CPU,":",RAM,");
            if(value>=0&&value<=100)data.append(value);
            if(cpuSources!=null)data.append(',').append(series==0?cpuLabel(cpuSources[i]):"");
            data.append("\r\n");
        }
        return data.length()==0?"":"unix_ms,metric,percent"+(cpuSources==null?"":",cpu_source")+"\r\n"+data;
    }
    static final class Point {
        final long time;
        final float percent;
        final int source;
        Point(long time,float percent,int source){this.time=time;this.percent=percent;this.source=source;}
    }
    final List<Point> recent=new ArrayList<>(),highest=new ArrayList<>();
    private final List<Point> attempts=new ArrayList<>();
    int missing(){return attempts.size()-recent.size();}
    static boolean connects(long earlier,long later,long intervalMs){
        return earlier>0&&later>earlier&&later-earlier<=2*intervalMs;
    }
    static final class Segment {
        final long start;
        final int source;
        long end;
        int samples;
        float peak;
        Segment(Point first){start=first.time;source=first.source;}
        void include(Point p){
            end=p.time;samples++;peak=Math.max(peak,p.percent);
        }
    }
    static final class Runs {
        int count,longest,delays,clockBreaks,sourceBreaks;
        long start,end,observedMs,aboveMs;
        final List<Segment> segments=new ArrayList<>();
    }
    static final class Joint {
        final List<long[]> spans=new ArrayList<>();
        long total;
        final boolean invalidClock;
        Joint(Runs cpu,Runs ram){
            invalidClock=cpu.clockBreaks!=0||ram.clockBreaks!=0;
            if(invalidClock)return;
            for(Segment a:cpu.segments)for(Segment b:ram.segments){
                long start=Math.max(a.start,b.start),end=Math.min(a.end,b.end);
                if(a.source==0||end<=start)continue;
                spans.add(new long[]{start,end,a.source});
            }
            spans.sort(Comparator.comparingLong(p->p[0]));
            long prior=0;
            for(long[] span:spans){
                total+=Math.max(0,span[1]-Math.max(prior,span[0]));
                prior=Math.max(prior,span[1]);
            }
        }
    }
    Runs runs(int threshold,long intervalMs){
        Runs out=new Runs();
        Segment active=null;
        Point previous=null;
        for(Point p:attempts){
            boolean valid=p.percent>=0&&p.percent<=100;
            if(previous!=null){
                if(!connects(previous.time,p.time,intervalMs)){
                    if(p.time<=previous.time)out.clockBreaks++;else out.delays++;
                    active=null;
                }else if(previous.source!=p.source&&previous.source!=0&&p.source!=0){
                    out.sourceBreaks++;active=null;
                }else if(valid&&previous.percent>=0&&previous.percent<=100){
                    out.observedMs+=p.time-previous.time;
                }
            }
            previous=p;
            if(!valid||p.percent<threshold){active=null;continue;}
            if(active==null){
                active=new Segment(p);out.segments.add(active);out.count++;
            }else out.aboveMs+=p.time-active.end;
            active.include(p);
            if(active.samples>=out.longest){out.longest=active.samples;out.start=active.start;out.end=p.time;}
        }
        return out;
    }
    ReadingWindow(float[] levels,long[] times){
        this(levels,times,null);
    }
    ReadingWindow(float[] levels,long[] times,int[] sources){
        for(int i=0;i<levels.length;i++){
            if(times[i]<=0)continue;
            Point p=new Point(times[i],levels[i],sources==null?0:sources[i]);
            attempts.add(p);
            if(levels[i]>=0&&levels[i]<=100)recent.add(p);
        }
        Collections.reverse(recent);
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
