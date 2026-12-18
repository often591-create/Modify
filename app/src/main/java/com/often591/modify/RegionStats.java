package com.often591.modify;

final class RegionStats {
    final int[] rect;
    final int count;
    final long[][] squares=new long[2][4];
    final long[][] sums=new long[2][4];
    final int[][] clipped=new int[2][4];
    RegionStats(int[] a,int[] b,int w,int x1,int x2,int y1,int y2){
        if(w<1||a.length!=b.length||a.length==0||a.length%w!=0||
           x1<0||x1>=x2||x2>100||y1<0||y1>=y2||y2>100)throw new IllegalArgumentException();
        int h=a.length/w;
        rect=new int[]{x1*w/100,y1*h/100,(x2*w+99)/100,(y2*h+99)/100};
        int n=0;
        for(int y=rect[1];y<rect[3];y++)for(int x=rect[0];x<rect[2];x++){
            int i=y*w+x;
            if((a[i]>>>24)!=255||(b[i]>>>24)!=255)continue;
            n++;add(0,a[i]);add(1,b[i]);
        }
        count=n;
    }
    private void add(int t,int pixel){
        int r=pixel>>16&255,g=pixel>>8&255,b=pixel&255;
        for(int i=0;i<4;i++){
            int v=i==0?(54*r+183*g+19*b+128)>>8:i==1?r:i==2?g:b;
            sums[t][i]+=v;squares[t][i]+=v*v;
            if(v==0||v==255)clipped[t][i]++;
        }
    }
    double deviation(int time,int channel){
        if(count==0)return Double.NaN;
        double avg=mean(time,channel);
        return Math.sqrt(Math.max(0,squares[time][channel]/(double)count-avg*avg));
    }
    double mean(int time,int channel){return count==0?Double.NaN:(double)sums[time][channel]/count;}
}
