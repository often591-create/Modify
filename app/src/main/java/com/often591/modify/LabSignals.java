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
    int breaks,phaseBreaks,delayBreaks,missingBreaks,sourceBreaks;
    final int[] pairedSources=new int[count.length];
    boolean mixedCpu(int index){return pairedSources[index]>2;}
    static LabSignals timingOnly(LabRun run,int col,int phase,double threshold){
        return new LabSignals(run,col,phase,threshold,false);
    }
    LabSignals(LabRun run,int col,int phase,double threshold){
        this(run,col,phase,threshold,true);
    }
    private LabSignals(LabRun run,int col,int phase,double threshold,boolean details){
        int columns=count.length;
        double[] mx=new double[columns],my=new double[columns],xx=new double[columns],
            yy=new double[columns],xy=new double[columns];
        Span active=null;
        LabRun.Row prev=null;
        for(int i=0;i<run.rows.size();i++){
            LabRun.Row row=run.rows.get(i);
            if(phase>=0&&row.phase!=phase)continue;
            double x=row.values[col];
            if(prev!=null){
                // Count each broken interval once, even when both endpoints are missing.
                if(row.phase!=prev.phase)phaseBreaks++;
                else if(row.ms-prev.ms>2L*run.interval)delayBreaks++;
                else if(!Double.isFinite(prev.values[col])||!Double.isFinite(x))missingBreaks++;
                else if(col==0&&(prev.source!=row.source||row.source==0))sourceBreaks++;
                else{
                    observed+=row.ms-prev.ms;
                    if(x>=threshold&&prev.values[col]>=threshold)above+=row.ms-prev.ms;
                }
                int total=phaseBreaks+delayBreaks+missingBreaks+sourceBreaks;
                if(total>breaks){breaks=total;active=null;}
            }
            prev=row;
            if(!details)continue;
            if(x>=threshold){
                if(active==null){active=new Span(i);spans.add(active);}
                else{
                    active.last=i;
                    if(x>run.rows.get(active.peak).values[col])active.peak=i;
                }
            }else active=null;
            if(!Double.isFinite(x))continue;
            for(int j=0;j<columns;j++){
                double y=row.values[j];
                if(j==col||!Double.isFinite(y))continue;
                if(j==0||col==0)pairedSources[j]|=row.source==0?4:row.source;
                int n=++count[j];
                double dx=x-mx[j],dy=y-my[j];
                mx[j]+=dx/n;my[j]+=dy/n;
                xx[j]+=dx*(x-mx[j]);yy[j]+=dy*(y-my[j]);xy[j]+=dx*(y-my[j]);
            }
        }
        for(int j=0;j<columns;j++)correlation[j]=!mixedCpu(j)&&count[j]>=5&&xx[j]>0&&yy[j]>0?
            Math.max(-1,Math.min(1,xy[j]/Math.sqrt(xx[j]*yy[j]))):Double.NaN;
        spans.sort((a,b)->Long.compare(duration(run,b),duration(run,a)));
    }
    static long duration(LabRun run,Span s){return run.rows.get(s.last).ms-run.rows.get(s.first).ms;}
}
