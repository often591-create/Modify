package com.often591.modify;

import java.io.*;
import java.util.HashMap;

/** Animated GIF89a writer with a fixed 252-colour palette and error diffusion. Plain Java. */
final class GifEncoder {
    private final OutputStream out;
    private final int width,height,delay;
    /** delay is in hundredths of a second. */
    GifEncoder(OutputStream out,int width,int height,int delay)throws IOException{
        if(width<1||height<1||width>4096||height>4096)throw new IOException("GIF 尺寸无效");
        this.out=out;this.width=width;this.height=height;this.delay=delay;
        out.write(new byte[]{'G','I','F','8','9','a'});
        le(width);le(height);out.write(0xF7);out.write(0);out.write(0);
        for(int i=0;i<256;i++){
            boolean used=i<252;
            out.write(used?(i/42)*255/5:0);out.write(used?(i/6%7)*255/6:0);out.write(used?(i%6)*255/5:0);
        }
        out.write(new byte[]{0x21,(byte)0xFF,11,'N','E','T','S','C','A','P','E','2','.','0',3,1,0,0,0});
    }
    private void le(int v)throws IOException{out.write(v&255);out.write(v>>8&255);}
    void frame(int[] argb)throws IOException{
        if(argb.length!=width*height)throw new IOException("GIF 帧尺寸不一致");
        out.write(new byte[]{0x21,(byte)0xF9,4,4});le(delay);out.write(0);out.write(0);
        out.write(0x2C);le(0);le(0);le(width);le(height);out.write(0);
        lzw(indexes(argb));
    }
    private byte[] indexes(int[] argb){
        byte[] result=new byte[argb.length];
        int[][] now=new int[3][width+2],next=new int[3][width+2];
        int[] levels={5,6,5};
        for(int y=0;y<height;y++){
            for(int x=0;x<width;x++){
                int p=argb[y*width+x],index=0;
                for(int c=0;c<3;c++){
                    int v=Math.max(0,Math.min(255,(p>>(16-8*c)&255)+now[c][x+1]/16));
                    int level=(v*levels[c]+127)/255,error=v-level*255/levels[c];
                    index=index*(levels[c]+1)+level;
                    now[c][x+2]+=error*7;next[c][x]+=error*3;next[c][x+1]+=error*5;next[c][x+2]+=error;
                }
                result[y*width+x]=(byte)index;
            }
            int[][] swap=now;now=next;next=swap;
            for(int[] row:next)java.util.Arrays.fill(row,0);
        }
        return result;
    }
    private final byte[] block=new byte[255];
    private int blockSize,bits,bitCount;
    private void code(int code,int size)throws IOException{
        bits|=code<<bitCount;bitCount+=size;
        while(bitCount>=8){put(bits&255);bits>>>=8;bitCount-=8;}
    }
    private void put(int b)throws IOException{
        block[blockSize++]=(byte)b;
        if(blockSize==255){out.write(255);out.write(block);blockSize=0;}
    }
    private void lzw(byte[] data)throws IOException{
        out.write(8);
        HashMap<Integer,Integer> table=new HashMap<>();
        int size=9,next=258,prefix=data[0]&255;
        code(256,size);
        for(int i=1;i<data.length;i++){
            int c=data[i]&255,key=prefix<<8|c;
            Integer found=table.get(key);
            if(found!=null){prefix=found;continue;}
            code(prefix,size);
            if(next<4096){
                table.put(key,next);
                if(next==(1<<size)&&size<12)size++;
                next++;
            }else{code(256,size);table.clear();size=9;next=258;}
            prefix=c;
        }
        code(prefix,size);code(257,size);
        if(bitCount>0){put(bits&255);bits=0;bitCount=0;}
        if(blockSize>0){out.write(blockSize);out.write(block,0,blockSize);blockSize=0;}
        out.write(0);
    }
    void finish()throws IOException{out.write(0x3B);out.flush();}
}
