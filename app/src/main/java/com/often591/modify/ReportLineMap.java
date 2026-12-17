package com.often591.modify;

import java.io.*;

/** LF counts at byte boundaries. At most 8,192 counters, even for all-newline inputs. */
final class ReportLineMap {
    private final long[] counts;
    private final long length,step;
    private long seen,breaks,next;
    private int filled;
    private boolean terminalLf;

    ReportLineMap(long length){
        if(length<=0)throw new IllegalArgumentException();
        this.length=length;
        step=Math.max(65536L,1+(length-1)/8192);
        next=step;
        counts=new long[(int)((length-1)/step)+1];
        filled=1;
    }
    void append(byte[] data,int size)throws IOException{
        if(size<=0||size>data.length||size>length-seen)throw new IOException();
        int p=0;
        while(p<size){
            int stop=p+(int)Math.min(size-p,next-seen);
            long total=breaks;
            for(int i=p;i<stop;i++)if(data[i]=='\n')total++;
            breaks=total;seen+=stop-p;p=stop;
            if(seen==next&&seen<length){counts[filled++]=breaks;next+=step;}
        }
        terminalLf=data[size-1]=='\n';
    }
    long lines(){return seen==length?breaks+(terminalLf?0:1):0;}
    long offset(RandomAccessFile file,long line)throws IOException{
        if(line<1||line>lines()||file.length()!=length)throw new IOException("Invalid line");
        if(line==1)return 0;
        long target=line-1;
        int lo=0,hi=filled;
        // Strictly fewer than target: a line may span many identical block counts.
        while(lo+1<hi){
            int mid=(lo+hi)>>>1;
            if(counts[mid]<target)lo=mid;else hi=mid;
        }
        long pos=lo*step,remaining=target-counts[lo];
        file.seek(pos);
        byte[] buf=new byte[16384];
        long stop=Math.min(length,pos+step);
        while(pos<stop){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=file.read(buf,0,(int)Math.min(buf.length,stop-pos));
            if(n<=0)break;
            for(int i=0;i<n;i++)if(buf[i]=='\n'&&--remaining==0)return pos+i+1;
            pos+=n;
        }
        throw new IOException("Report changed");
    }
}
