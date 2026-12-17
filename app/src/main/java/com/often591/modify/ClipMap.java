package com.often591.modify;

/** Show samples that newly reached either endpoint of the selected channel. */
final class ClipMap {
    static final int LOW=0xff00bfff,HIGH=0xffff453a;
    final int[] overlay;
    int low,high,valid;
    static int value(int color,int channel){
        if(channel==0)return (54*((color>>16)&255)+183*((color>>8)&255)+19*(color&255)+128)>>8;
        return color>>((3-channel)*8)&255;
    }
    ClipMap(int[] before,int[] after,int channel){
        if(before.length!=after.length||channel<0||channel>3)throw new IllegalArgumentException();
        overlay=new int[after.length];
        for(int i=0;i<overlay.length;i++){
            if((before[i]>>>24)!=255||(after[i]>>>24)!=255)continue;
            valid++;
            int a=value(before[i],channel),b=value(after[i],channel);
            if(b==0&&a>0){low++;overlay[i]=LOW;}
            else if(b==255&&a<255){high++;overlay[i]=HIGH;}
            else{
                int grey=24+value(after[i],0)*2/3;
                overlay[i]=0xff000000|grey*0x010101;
            }
        }
    }
}
