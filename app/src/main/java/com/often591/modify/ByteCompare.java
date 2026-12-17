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
    long differences,segments,blocks,last=-1;
    private static void check(BooleanSupplier stop)throws InterruptedIOException{
        if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    static ByteCompare scan(InputStream a,InputStream b,FileIntegrity.Result oldA,FileIntegrity.Result oldB,
            BooleanSupplier cancel,LongConsumer progress)throws IOException{
        Side left=new Side(oldA),right=new Side(oldB);
        ByteCompare result=new ByteCompare();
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
                if(result.last<0||pos!=result.last+1){
                    result.segments++;
                    active=result.segments<=LIMIT?new Span(pos):null;
                    if(active!=null)result.ranges.add(active);
                }
                if(active!=null)active.record(pos,x,y);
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
