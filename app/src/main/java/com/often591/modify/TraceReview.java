package com.often591.modify;

import android.app.AlertDialog;
import java.util.*;
import static com.often591.modify.PulseBoard.*;

/** Accessed on the main thread only. No app identifiers or persisted data. */
final class TraceReview {
    static final TraceReview overlay=new TraceReview();
    final List<Long> times=new ArrayList<>();
    final List<double[]> rows=new ArrayList<>();
    boolean latest(double[] row){return !rows.isEmpty()&&rows.get(rows.size()-1)==row;}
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
        SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(R.string.trace_reference)
            .setItems(points,(dialog,ref)->{
                StringBuilder report=new StringBuilder(points[ref]+" → "+points[index]);
                for(int k=0;k<LABEL.length;k++)if((mask&(1<<k))!=0){
                    double before=rows.get(ref)[k],now=rows.get(index)[k];
                    report.append("\n\n").append(LABEL[k]).append("\n")
                        .append(value(k,before)).append(" → ").append(value(k,now))
                        .append("   (").append(MetricReport.change(k,now-before)).append(")");
                }
                report.append("\n\n").append(a.getString(R.string.trace_units));
                SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(R.string.trace_compare).setMessage(report)
                    .setPositiveButton(android.R.string.ok,null)
                    .setNeutralButton("HTML",(d,w)->a.export("Modify-compare.html","text/html",
                        MetricReport.html(times,rows,mask,null,0,captions(a,mask),report.toString())))
                    .create(),false);
            }).setNegativeButton(android.R.string.cancel,null).create(),false);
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
            if(!(last[16]>0))message.append("\n").append(a.getString(R.string.battery_gap));
            for(int k:new int[]{15,16,17,22,27,28,29})message.append("\n").append(LABEL[k]).append("   ").append(value(k,last[k]));
        }
        if((mask&GAME)!=0){
            if(external){
                FrameSession all=FloatingMonitor.session;
                if(all!=null){
                    message.append("\n\n").append(a.getString(R.string.tail_total))
                        .append("\n").append(a.getString(R.string.tail_frames)).append("   ").append(all.intervals())
                        .append("\n").append(a.getString(R.string.meter_weighted,number(all.fps()),value(25,all.slowPercent()),value(26,all.seconds())))
                        .append("\n1% Low   ").append(number(all.low(100))).append("    0.1% Low   ").append(number(all.low(1000)));
                }
                message.append("\n\n").append(a.getString(R.string.tail_recent));
                FrameTail.Result tail=FloatingMonitor.tail.result();
                message.append("\n\n").append(a.getString(R.string.tail_note,tail.count))
                    .append("\n1% Low   ").append(value(18,tail.one))
                    .append("    0.1% Low   ").append(value(18,tail.tenth));
            }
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
        if((mask&GAME)!=0){
            TraceRanges range=new TraceRanges(rows);
            message.append("\n\n").append(a.getString(R.string.sync_compare));
            if(range.comparable){
                for(TraceRanges.Part p:new TraceRanges.Part[]{range.first,range.last}){
                    message.append("\n").append(a.getString(p==range.first?R.string.sync_first:R.string.sync_last))
                        .append("   ").append(number(p.fps())).append(" FPS   ").append(value(3,p.heat()))
                        .append("   ").append(p.valid).append("/").append(rows.size()/2);
                }
                if(range.warmerDrop())message.append("\n").append(a.getString(R.string.trend_drop));
                if(range.gain())message.append("\n").append(a.getString(R.string.trend_gain));
                message.append("\n").append(a.getString(R.string.sync_limit));
            }else message.append("\n").append(a.getString(R.string.sync_invalid));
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
        if(!events.isEmpty())dialog.setPositiveButton(copy[4],(d,w)->SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(copy[4])
            .setItems(events.toArray(new String[0]),(select,which)->{
                int index=indices.get(which);
                StringBuilder info=new StringBuilder(new Date(times.get(index)).toString());
                for(int k=0;k<LABEL.length;k++)if((mask&(1<<k))!=0)
                    info.append("\n").append(LABEL[k]).append("   ").append(value(k,rows.get(index)[k]));
                SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(events.get(which)).setMessage(info)
                    .setNeutralButton(R.string.trace_compare,(d2,w2)->compare(a,mask,index))
                    .setPositiveButton(android.R.string.ok,null).create(),false);
            }).create(),false));
        android.widget.Button plot=new android.widget.Button(a);
        plot.setText(R.string.sync_plot);
        plot.setOnClickListener(v->SyncPlot.show(a,times,rows,mask));
        dialog.setView(plot);
        SearchPicker.present(a,dialog.create(),false);
    }
}
