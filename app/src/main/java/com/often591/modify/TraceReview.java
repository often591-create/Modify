package com.often591.modify;

import android.app.AlertDialog;
import java.util.*;
import static com.often591.modify.PulseBoard.*;

/** Accessed on the main thread only. No app identifiers or persisted data. */
final class TraceReview {
    static final TraceReview overlay=new TraceReview();
    final List<Long> times=new ArrayList<>();
    final List<double[]> rows=new ArrayList<>();
    void clear(){times.clear();rows.clear();}
    void add(long time,double[] row){
        if(rows.size()==60){rows.remove(0);times.remove(0);}
        times.add(time);rows.add(row);
    }
    static void show(StudioActivity a,List<Long> times,List<double[]> rows,int mask,boolean external){
        if(rows.isEmpty()){a.toast(R.string.studio_nodata);return;}
        TraceReview snap=new TraceReview();
        for(int i=0;i<rows.size();i++)snap.add(times.get(i),rows.get(i).clone());
        snap.open(a,mask,external);
    }
    static String[] captions(StudioActivity a,int mask){
        String[] copy=a.getResources().getStringArray(R.array.live_report_copy);
        if((mask&GAME)!=0)copy[1]=a.getString(R.string.meter_scope);
        copy[1]+="\n"+a.getString(R.string.trust_note);
        return copy;
    }
    private void compare(StudioActivity a,int mask,int index){
        String[] points=new String[rows.size()];
        java.text.DateFormat clock=java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM);
        for(int i=0;i<points.length;i++)points[i]="#"+(i+1)+"   "+clock.format(new Date(times.get(i)));
        new AlertDialog.Builder(a).setTitle(R.string.trace_reference)
            .setItems(points,(dialog,ref)->{
                StringBuilder report=new StringBuilder(points[ref]+" → "+points[index]);
                for(int k=0;k<LABEL.length;k++)if((mask&(1<<k))!=0){
                    double before=rows.get(ref)[k],now=rows.get(index)[k];
                    report.append("\n\n").append(LABEL[k]).append("\n")
                        .append(value(k,before)).append(" → ").append(value(k,now))
                        .append("   (").append(MetricReport.change(k,now-before)).append(")");
                }
                report.append("\n\n").append(a.getString(R.string.trace_units));
                new AlertDialog.Builder(a).setTitle(R.string.trace_compare).setMessage(report)
                    .setPositiveButton(android.R.string.ok,null)
                    .setNeutralButton("HTML",(d,w)->a.export("Modify-compare.html","text/html",
                        MetricReport.html(times,rows,mask,null,0,captions(a,mask),report.toString())))
                    .show();
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void open(StudioActivity a,int mask,boolean external){
        String[] copy=a.getResources().getStringArray(R.array.trace_copy);
        StringBuilder message=new StringBuilder(external?copy[0]:copy[1]);
        message.append("\n").append(a.getString(R.string.trust_note));
        if((mask&(POWER|GAME))!=0)message.append("\n").append(a.getString(R.string.meter_scope)).append("\n").append(a.getString(R.string.meter_explain));
        java.text.DateFormat clock=java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM);
        message.append("\n").append(clock.format(new Date(times.get(0)))).append(" → ")
            .append(clock.format(new Date(times.get(times.size()-1))));
        if((mask&ENERGY)!=0){
            double[] last=rows.get(rows.size()-1);
            for(int k:new int[]{15,16,17,22,27,28,29})message.append("\n").append(LABEL[k]).append("   ").append(value(k,last[k]));
        }
        if((mask&GAME)!=0){
            double seconds=0,intervals=0,slow=0;
            int valid=0;
            for(double[] row:rows){
                if(!(row[26]>0&&row[21]>0&&row[20]>=0))continue;
                seconds+=row[26];intervals+=row[21];slow+=row[20];valid++;
            }
            message.append("\n\n").append(a.getString(R.string.meter_windows,valid,rows.size()));
            if(valid>0)message.append("\n").append(a.getString(R.string.meter_weighted,
                number(intervals/seconds),value(25,100*slow/intervals),value(26,seconds)));
        }
        List<String> events=new ArrayList<>();
        List<Integer> indices=new ArrayList<>();
        for(int k=0;k<LABEL.length;k++)if((mask&(1<<k))!=0){
            TraceSummary s=new TraceSummary(rows,k);
            message.append("\n\n").append(LABEL[k]).append("   ").append(s.count).append("/").append(rows.size());
            if(s.count==0){message.append("  —");continue;}
            message.append("\n").append(copy[2]).append(" ").append(value(k,s.median)).append("   P95 ").append(value(k,s.p95));
            for(int i:new int[]{s.low,s.high}){
                String point=(i==s.low?"↓ ":"↑ ")+value(k,rows.get(i)[k])+"   "+clock.format(new Date(times.get(i)));
                message.append("\n").append(point);
                events.add(LABEL[k]+"  "+point);indices.add(i);
                if(s.low==s.high)break;
            }
        }
        message.append("\n\n").append(copy[3]);
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle(external?R.string.trace_overlay:R.string.trace_review)
            .setMessage(message).setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton("HTML", (d,w)->a.export(external?"Modify-overlay.html":"Modify-window.html","text/html",
                MetricReport.html(times,rows,mask,null,0,captions(a,mask),message.toString())));
        if(!events.isEmpty())dialog.setPositiveButton(copy[4],(d,w)->new AlertDialog.Builder(a).setTitle(copy[4])
            .setItems(events.toArray(new String[0]),(select,which)->{
                int index=indices.get(which);
                StringBuilder info=new StringBuilder(new Date(times.get(index)).toString());
                for(int k=0;k<LABEL.length;k++)if((mask&(1<<k))!=0)
                    info.append("\n").append(LABEL[k]).append("   ").append(value(k,rows.get(index)[k]));
                new AlertDialog.Builder(a).setTitle(events.get(which)).setMessage(info)
                    .setNeutralButton(R.string.trace_compare,(d2,w2)->compare(a,mask,index))
                    .setPositiveButton(android.R.string.ok,null).show();
            }).show());
        dialog.show();
    }
}
