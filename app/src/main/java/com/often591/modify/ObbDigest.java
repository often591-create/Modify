package com.often591.modify;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Exact bounded byte identity for reviewed expansion files, including the receiving service. */
final class ObbDigest {
    static final long MAX=8L*1024*1024*1024;
    final long bytes;
    final String sha256;
    private ObbDigest(long bytes,String sha256){this.bytes=bytes;this.sha256=sha256;}
    static boolean valid(long size,String digest){
        return size>0&&size<=MAX&&digest!=null&&digest.matches("[0-9a-f]{64}");
    }
    static ObbDigest capture(File file,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(file==null||!file.isFile())throw new IOException("OBB 文件无效");
        long length=file.length();
        try(InputStream in=new FileInputStream(file)){
            String digest=read(in,null,length,cancelled,progress);
            if(file.length()!=length)throw new IOException("OBB 大小已改变");
            return new ObbDigest(length,digest);
        }
    }
    static void verify(InputStream in,OutputStream out,long size,String expected,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(!valid(size,expected))throw new IOException("OBB 大小或 SHA-256 无效");
        if(!expected.equals(read(in,out,size,cancelled,progress)))throw new IOException("OBB SHA-256 与确认内容不同");
    }
    private static String read(InputStream in,OutputStream out,long size,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(size<=0||size>MAX)throw new IOException("OBB 大小无效");
        MessageDigest md;
        try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        byte[] buffer=new byte[65536];long done=0;
        while(done<size){
            check(cancelled);
            int n=in.read(buffer,0,(int)Math.min(buffer.length,size-done));
            if(n<0)throw new EOFException("OBB 提前结束");
            if(n==0){int one=in.read();if(one<0)throw new EOFException("OBB 提前结束");buffer[0]=(byte)one;n=1;}
            check(cancelled);
            md.update(buffer,0,n);
            if(out!=null)out.write(buffer,0,n);
            done+=n;progress.accept(done);
        }
        check(cancelled);
        if(in.read()!=-1)throw new IOException("OBB 大小与确认内容不同");
        check(cancelled);
        StringBuilder hex=new StringBuilder(64);
        for(byte b:md.digest()){hex.append(Character.forDigit((b>>>4)&15,16));hex.append(Character.forDigit(b&15,16));}
        return hex.toString();
    }
    private static void check(BooleanSupplier cancelled)throws InterruptedIOException{
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("OBB 核对已取消");
    }
}
