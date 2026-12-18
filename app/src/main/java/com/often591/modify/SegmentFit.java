package com.often591.modify;

import java.util.*;

final class SegmentFit {
    final int start,end,worst;
    final double slope,r2,residual,rmse;
    final long span;
    private SegmentFit(List<LabRun.Row> rows,int col,int first,int last){
        start=first;end=last;
        long origin=rows.get(first).ms;
        span=rows.get(last).ms-origin;
        double mx=0,my=0,xx=0,xy=0,yy=0;
        for(int i=first;i<=last;i++){
            double x=(rows.get(i).ms-origin)/60000d,y=rows.get(i).values[col];
            double dx=x-mx,dy=y-my;
            mx+=dx/(i-first+1);my+=dy/(i-first+1);
            xx+=dx*(x-mx);xy+=dx*(y-my);yy+=dy*(y-my);
        }
        slope=xy/xx;
        r2=yy>0?Math.max(0,Math.min(1,xy/xx*xy/yy)):Double.NaN;
        double peak=-1,squared=0;
        int index=first;
        for(int i=first;i<=last;i++){
            double estimate=my+slope*((rows.get(i).ms-origin)/60000d-mx);
            double gap=Math.abs(rows.get(i).values[col]-estimate);
            squared+=gap*gap;
            if(gap>peak){peak=gap;index=i;}
        }
        rmse=Math.sqrt(squared/(last-first+1));
        worst=index;residual=peak;
    }
    static List<SegmentFit> split(LabRun run,int col){
        List<SegmentFit> fits=new ArrayList<>();
        int first=-1;
        for(int i=0;i<=run.rows.size();i++){
            LabRun.Row row=i<run.rows.size()?run.rows.get(i):null;
            boolean valid=row!=null&&Double.isFinite(row.values[col])&&(col!=0||row.source!=0);
            if(first>=0){
                LabRun.Row prev=run.rows.get(i-1);
                if(!valid||row.ms<=prev.ms||row.phase!=prev.phase||row.ms-prev.ms>2L*run.interval||col==0&&prev.source!=row.source){
                    if(i-first>=3)fits.add(new SegmentFit(run.rows,col,first,i-1));
                    first=-1;
                }
            }
            if(valid&&first<0)first=i;
        }
        return fits;
    }
}
