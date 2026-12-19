package com.often591.modify;

import java.util.*;

/** All intervals are measured on a monotonic clock. Empty CSV cells represent unavailable values. */
final class LabRun {
    static final String[] COLUMNS={"cpu_pct","ram_pct","battery_c","battery_mv","current_ma","power_mw","rx_kib_s","tx_kib_s","thermal_status"};
    static final String[] UNITS={"%","%","°C","mV","mA","mW","KiB/s","KiB/s","0–6"};
    static final int LIMIT=1800;
    static final class Row {
        final long ms;
        final double[] values;
        final int phase,source;
        Row(long t,int p,int cpu,double... v){
            if(t<0||p<0||p>1||cpu<0||cpu>2||v.length!=COLUMNS.length)throw new IllegalArgumentException();
            ms=t;phase=p;source=cpu;values=v.clone();
            for(int i=0;i<v.length;i++)if(!Double.isFinite(v[i]))values[i]=Double.NaN;
        }
    }
    static final class Stats {
        int cpuSources;
        boolean comparableCpu(Stats other){
            return (cpuSources==1||cpuSources==2)&&cpuSources==other.cpuSources;
        }
        final int count,missing,above;
        String share(){return count==0?"—":above+"/"+count+" ("+fmt(100d*above/count)+"%)";}
        final double min,max,mean,median,p95;
        Stats(List<Row> data,int column,int phase,double threshold){
            double[] sorted=new double[data.size()];
            int n=0,gaps=0,high=0;double sum=0;
            for(Row r:data){
                if(phase>=0&&r.phase!=phase)continue;
                double v=r.values[column];
                if(!Double.isFinite(v)){gaps++;continue;}
                if(column==0)cpuSources|=r.source==0?4:r.source;
                sorted[n++]=v;sum+=v;
                if(v>=threshold)high++;
            }
            Arrays.sort(sorted,0,n);count=n;missing=gaps;above=high;
            min=n==0?Double.NaN:sorted[0];max=n==0?Double.NaN:sorted[n-1];
            mean=n==0?Double.NaN:sum/n;
            median=n==0?Double.NaN:(sorted[(n-1)/2]+sorted[n/2])/2;
            p95=n==0?Double.NaN:sorted[(int)Math.ceil(.95*n)-1];
        }
    }
    final ArrayList<Row> rows=new ArrayList<>();
    final long started;
    final int interval;
    int phase;
    LabRun(long started,int interval){this.started=started;this.interval=interval;}
    void append(Row r){
        if(rows.size()>=LIMIT||r.phase!=phase||(!rows.isEmpty()&&r.ms<=rows.get(rows.size()-1).ms))
            throw new IllegalArgumentException();
        rows.add(r);
    }
    static double power(double current,double voltsMv){
        return voltsMv>0&&Double.isFinite(current)?current*voltsMv/1000d:Double.NaN;
    }
    static double rate(long old,long now,long dt){
        return old<0||now<old||dt<250||dt>30000?Double.NaN:(now-old)*1000d/dt/1024d;
    }
    static final String HEADER="sample_count,start_unix_ms,interval_ms,elapsed_ms,phase,cpu_source,"+String.join(",",COLUMNS);
    String csv(){
        StringBuilder out=new StringBuilder(HEADER).append("\r\n");
        for(Row r:rows){
            out.append(rows.size()).append(',').append(started).append(',').append(interval).append(',').append(r.ms).append(',')
                .append(r.phase==0?'A':'B').append(',').append(r.source==1?"proc":r.source==2?"cpuinfo":"");
            for(double value:r.values){out.append(',');if(Double.isFinite(value))out.append(value);}
            out.append("\r\n");
        }
        return out.toString();
    }
    static String fmt(double v){
        if(!Double.isFinite(v))return "—";
        int whole=(int)Math.abs(v);
        if(whole==Math.abs(v))return (Double.doubleToRawLongBits(v)<0?"-":"")+whole+".00";
        return String.format(Locale.ROOT,"%.2f",v);
    }
}
