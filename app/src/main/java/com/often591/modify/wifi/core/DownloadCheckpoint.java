package com.often591.modify.wifi.core;

import java.util.concurrent.atomic.AtomicLongArray;

/** A single pass captures both the legacy checkpoint and its display summary. */
public final class DownloadCheckpoint {
    public final String encoded;
    public final long bytes;
    public final int complete, blocks;

    private DownloadCheckpoint(String encoded,long bytes,int complete,int blocks) {
        this.encoded=encoded;
        this.bytes=bytes;
        this.complete=complete;
        this.blocks=blocks;
    }

    public static DownloadCheckpoint capture(AtomicLongArray progress,long size) {
        int count=count(size);
        if(count==0||count!=progress.length())throw new IllegalArgumentException("Block count");
        StringBuilder text=new StringBuilder(count*2);
        long total=0;
        int full=0;
        for(int i=0;i<count;i++){
            long value=progress.get(i);
            long limit=Math.min(Downloader.BLOCK,size-i*Downloader.BLOCK);
            if(value<0||value>limit)throw new IllegalArgumentException("Block length");
            if(value==limit)full++;
            total+=value;
            if(i>0)text.append(',');
            text.append(value);
        }
        return new DownloadCheckpoint(text.toString(),total,full,count);
    }

    private static int count(long size){
        return size<=0||size>Downloader.BLOCK*Downloader.MAX_BLOCKS?0:
                (int)(1+(size-1)/Downloader.BLOCK);
    }

    /** Reject malformed or excessive records before using them as saved offsets. */
    public static long[] decode(String text,long size){
        int count=count(size);
        if(count==0||text==null||text.length()<count*2-1||text.length()>count*8-1)return null;
        long[] result=new long[count];
        int pos=0;
        for(int i=0;i<count;i++){
            int start=pos;
            long value=0;
            while(pos<text.length()&&text.charAt(pos)!=','){
                char c=text.charAt(pos++);
                if(c<'0'||c>'9'||pos-start>7)return null;
                value=value*10+c-'0';
            }
            if(start==pos||value>Math.min(Downloader.BLOCK,size-i*Downloader.BLOCK))return null;
            result[i]=value;
            if(i<count-1){
                if(pos>=text.length())return null;
                pos++;
            }
        }
        return pos==text.length()?result:null;
    }
}
