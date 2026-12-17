package com.often591.modify;

import java.util.*;

final class MemoryReview {
    static final class Sample {
        final long when;
        final Map<String,Long> values=new TreeMap<>();
        final long total;
        Sample(long when,AppMemoryPolicy.Sample data){
            this.when=when;
            for(AppMemoryPolicy.Process process:data.processes)
                values.put(process.name+" · PID "+process.pid,process.pssKib);
            total=data.noProcess?-1:data.totalKib;
        }
        long read(String key){return key==null?total:values.getOrDefault(key,-1L);}
    }
    private final ArrayDeque<Sample> history=new ArrayDeque<>();
    void clear(){history.clear();}
    boolean empty(){return history.isEmpty();}
    void add(long when,AppMemoryPolicy.Sample data){
        if(when<0||!history.isEmpty()&&when<=history.getLast().when)return;
        if(history.size()==AppMemoryTimeline.LIMIT)history.removeFirst();
        history.addLast(new Sample(when,data));
    }
    List<Sample> snapshot(){return new ArrayList<>(history);}
    static final class Series {
        final long[] time,value;
        final boolean[] linked;
        int count,segments,peak=-1,rise=-1;
        long p95=-1,gain;
        double mean;
        Series(List<Sample> rows,String process){
            int size=rows.size();
            time=new long[size];value=new long[size];linked=new boolean[size];
            long[] sorted=new long[size];
            for(int i=0;i<size;i++){
                Sample current=rows.get(i);
                time[i]=current.when-rows.get(0).when;
                long sample=value[i]=current.read(process);
                if(sample<0)continue;
                sorted[count++]=sample;
                mean+=(sample-mean)/count;
                if(peak<0||sample>value[peak])peak=i;
                linked[i]=i>0&&value[i-1]>=0&&time[i]-time[i-1]<=2*AppMemoryTimeline.INTERVAL_MS
                    &&(process!=null||current.values.keySet().equals(rows.get(i-1).values.keySet()));
                if(!linked[i])segments++;
                else if(sample-value[i-1]>gain){rise=i;gain=sample-value[i-1];}
            }
            Arrays.sort(sorted,0,count);
            if(count>0)p95=sorted[(int)Math.ceil(count*.95)-1];
        }
        String csv(){
            StringBuilder out=new StringBuilder("elapsed_ms,pss_kib,delta_kib,segment\r\n");
            int segment=0;
            for(int i=0;i<time.length;i++){
                out.append(time[i]).append(',');
                if(value[i]<0){out.append(",,\r\n");continue;}
                out.append(value[i]).append(',');
                if(linked[i])out.append(value[i]-value[i-1]);else segment++;
                out.append(',').append(segment).append("\r\n");
            }
            return out.toString();
        }
    }
}
