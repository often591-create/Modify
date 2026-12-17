package com.often591.modify;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.*;

/** Fixed-position comparison. Never seek, never materialize entire documents. */
final class ByteCompare {
    static final int LIMIT=128,BLOCK=65536;
    static final class Span {
        final long start;
        long end;
        final StringBuilder left=new StringBuilder(),right=new StringBuilder();
        Span(long start){this.start=start;}
        void record(long pos,int a,int b){
            end=pos;
            if(pos-start>=16)return;
            left.append(hex(a)).append(' ');right.append(hex(b)).append(' ');
        }
        private static String hex(int value){
            return value<0?"··":String.format(Locale.ROOT,"%02X",value);
        }
    }
    static final class Side {
        final byte[] block=new byte[BLOCK];
        final MessageDigest sha=FileIntegrity.digest("SHA-256");
        final FileIntegrity.Result expected;
        long bytes;
        boolean ended;
        Side(FileIntegrity.Result expected){this.expected=expected;}
        int fill(InputStream input,BooleanSupplier cancel)throws IOException{
            int used=0;
            while(!ended&&used<BLOCK){
                check(cancel);
                int n=input.read(block,used,BLOCK-used);
                if(n<0){ended=true;break;}
                if(n==0||n>BLOCK-used||n>expected.bytes-bytes)throw new IOException();
                bytes+=n;used+=n;
            }
            sha.update(block,0,used);return used;
        }
        boolean matches(){return bytes==expected.bytes&&expected.sha256.equals(FileIntegrity.hex(sha.digest()));}
    }
    final List<Span> ranges=new ArrayList<>();
    static final int BINS=64;
    final long[] changedBytes=new long[BINS];
    final long length,width;
    long longestStart=-1,longest,tail;
    private ByteCompare(long length){
        this.length=length;
        width=length==0?1:(length-1)/BINS+1;
    }
    int bins(){return length==0?0:(int)((length-1)/width+1);}
    long size(int bin){return Math.min(width,length-bin*width);}
    String csv(){
        StringBuilder out=new StringBuilder("offset,bytes,different_bytes\r\n");
        for(int i=0;i<bins();i++)out.append(i*width).append(',').append(size(i)).append(',').append(changedBytes[i]).append("\r\n");
        return out.toString();
    }
    long differences,segments,blocks,last=-1;
    private static void check(BooleanSupplier stop)throws InterruptedIOException{
        if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    static ByteCompare scan(InputStream a,InputStream b,FileIntegrity.Result oldA,FileIntegrity.Result oldB,
            BooleanSupplier cancel,LongConsumer progress)throws IOException{
        Side left=new Side(oldA),right=new Side(oldB);
        ByteCompare result=new ByteCompare(Math.max(oldA.bytes,oldB.bytes));
        result.tail=Math.abs(oldA.bytes-oldB.bytes);
        long start=0;
        Span active=null;
        long offset=0;
        while(true){
            int n=left.fill(a,cancel),m=right.fill(b,cancel),size=Math.max(n,m);
            if(size==0)break;
            boolean changed=false;
            for(int i=0;i<size;i++){
                int x=i<n?left.block[i]&255:-1,y=i<m?right.block[i]&255:-1;
                if(x==y)continue;
                long pos=offset+i;
                result.changedBytes[(int)(pos/result.width)]++;
                if(result.last<0||pos!=result.last+1){
                    start=pos;
                    result.segments++;
                    active=result.segments<=LIMIT?new Span(pos):null;
                    if(active!=null)result.ranges.add(active);
                }
                if(active!=null)active.record(pos,x,y);
                if(pos-start+1>result.longest){result.longest=pos-start+1;result.longestStart=start;}
                changed=true;result.differences++;result.last=pos;
            }
            if(changed)result.blocks++;
            offset+=size;progress.accept(offset);
        }
        check(cancel);
        if(!left.matches()||!right.matches())throw new IOException("source changed");
        return result;
    }
}
