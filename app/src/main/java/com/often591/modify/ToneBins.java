package com.often591.modify;

final class ToneBins {
    final int[][] values=new int[4][256];
    int pixels;
    ToneBins(int[] colors){
        for(int c:colors){
            if((c>>>24)!=255)continue;
            int r=(c>>16)&255,g=(c>>8)&255,b=c&255;
            values[0][(54*r+183*g+19*b+128)>>8]++;
            values[1][r]++;values[2][g]++;values[3][b]++;
            pixels++;
        }
    }
    int percentile(int channel,int p){
        int remaining=(int)Math.ceil(pixels*p/100.0);
        if(remaining<=0)return -1;
        for(int n=0;n<256;n++)if((remaining-=values[channel][n])<=0)return n;
        return -1;
    }
    float edge(int channel,int begin){
        int total=0;
        for(int n=begin;n<begin+6;n++)total+=values[channel][n];
        return pixels==0?Float.NaN:100f*total/pixels;
    }
}
