package com.often591.modify;

import java.util.*;

final class LabSignals {
    static final class Span {
        final int first;
        int last,peak;
        Span(int i){first=last=peak=i;}
    }
    final List<Span> spans=new ArrayList<>();
    final int[] count=new int[LabRun.COLUMNS.length];
    final double[] correlation=new double[count.length];
    long observed,above;
    int breaks;
    LabSignals(LabRun run,int col,int phase,double threshold){
        int columns=count.length;
        double[] mx=new double[columns],my=new double[columns],xx=new double[columns],
            yy=new double[columns],xy=new double[columns];
        Span active=null;
        LabRun.Row prev=null;
        for(int i=0;i<run.rows.size();i++){
            LabRun.Row row=run.rows.get(i);
            if(phase>=0&&row.phase!=phase)continue;
            double x=row.values[col];
            boolean continuous=prev!=null&&row.phase==prev.phase&&row.ms-prev.ms<=2L*run.interval
                &&Double.isFinite(prev.values[col])&&Double.isFinite(x)
                &&(col!=0||prev.source==row.source);
            if(!continuous){
                if(prev!=null)breaks++;
                active=null;
            }else observed+=row.ms-prev.ms;
            if(x>=threshold){
                if(active==null){active=new Span(i);spans.add(active);}
                else{
                    above+=row.ms-prev.ms;
                    active.last=i;
                    if(x>run.rows.get(active.peak).values[col])active.peak=i;
                }
            }else active=null;
            prev=row;
            if(!Double.isFinite(x))continue;
            for(int j=0;j<columns;j++){
                double y=row.values[j];
                if(j==col||!Double.isFinite(y))continue;
                int n=++count[j];
                double dx=x-mx[j],dy=y-my[j];
                mx[j]+=dx/n;my[j]+=dy/n;
                xx[j]+=dx*(x-mx[j]);yy[j]+=dy*(y-my[j]);xy[j]+=dx*(y-my[j]);
            }
        }
        for(int j=0;j<columns;j++)correlation[j]=count[j]>=5&&xx[j]>0&&yy[j]>0?
            Math.max(-1,Math.min(1,xy[j]/Math.sqrt(xx[j]*yy[j]))):Double.NaN;
        spans.sort((a,b)->Long.compare(duration(run,b),duration(run,a)));
    }
    static long duration(LabRun run,Span s){return run.rows.get(s.last).ms-run.rows.get(s.first).ms;}
}
