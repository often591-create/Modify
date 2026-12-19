package com.often591.modify;

import java.util.Arrays;
import java.util.List;

/** On-demand, nearest-rank percentiles. Indices stay in original sample order. */
final class TraceSummary {
    int count, low=-1, high=-1;
    double median=Double.NaN, p95=Double.NaN;
    TraceSummary(List<double[]> rows,int metric){
        double[] sorted=new double[rows.size()];
        for(int i=0;i<rows.size();i++){
            double v=rows.get(i)[metric];
            if(!Double.isFinite(v))continue;
            sorted[count++]=v;
            if(low<0||v<rows.get(low)[metric])low=i;
            if(high<0||v>rows.get(high)[metric])high=i;
        }
        if(count==0)return;
        Arrays.sort(sorted,0,count);
        median=sorted[(count-1)/2]*.5+sorted[count/2]*.5;
        p95=sorted[(95*count+99)/100-1];
    }
}
