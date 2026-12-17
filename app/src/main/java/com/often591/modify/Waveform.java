package com.often591.modify;

/** Each occupied cell represents opaque samples at one horizontal position and level. */
final class Waveform {
    static int[] raster(int[] pixels,int width,int channel,boolean parade){
        if(width<=0||pixels.length%width!=0||channel<0||channel>3)throw new IllegalArgumentException();
        int stride=width*(parade?3:1);
        int[] bins=new int[stride*256];
        int[] ink={0xe1e6ef,0xff6961,0x55e39e,0x709cff};
        for(int i=0;i<pixels.length;i++){
            int c=pixels[i];
            if((c>>>24)!=255)continue;
            int r=c>>16&255,g=c>>8&255,b=c&255;
            for(int k=0;k<(parade?3:1);k++){
                int ch=parade?k+1:channel;
                int level=ch==0?(54*r+183*g+19*b+128)>>8:ch==1?r:ch==2?g:b;
                bins[(255-level)*stride+k*width+i%width]++;
            }
        }
        for(int i=0;i<bins.length;i++){
            int count=bins[i],ch=parade?1+i%stride/width:channel;
            bins[i]=count==0?0xff101621:(Math.min(255,80+32*(int)Math.sqrt(count))<<24)|ink[ch];
        }
        return bins;
    }
}
