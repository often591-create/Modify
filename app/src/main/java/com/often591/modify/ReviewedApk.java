package com.often591.modify;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Bind actual bytes written to an installation session to a reviewed private-cache APK. */
final class ReviewedApk {
    static final long MAX=4L*1024*1024*1024;
    final long bytes; final String sha256;
    private ReviewedApk(long bytes,String sha256){this.bytes=bytes;this.sha256=sha256;}
    static ReviewedApk capture(File file,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(file==null||!file.isFile())throw new IOException("APK 文件已失效");
        long length=file.length();
        try(InputStream in=new FileInputStream(file)){
            ReviewedApk result=read(in,null,length,cancelled,progress);
            if(file.length()!=length)throw new IOException("APK 大小发生变化");
            return result;
        }
    }
    void verify(File file,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(file==null||file.length()!=bytes)throw new IOException("APK 已改变，请重新选择");
        if(!same(capture(file,cancelled,progress)))throw new IOException("APK SHA-256 已改变，请重新选择");
    }
    void transfer(InputStream in,OutputStream out,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(out==null)throw new IOException("APK output missing");
        if(!same(read(in,out,bytes,cancelled,progress)))throw new IOException("已传输 APK SHA-256 与确认内容不一致，禁止提交");
    }
    boolean same(ReviewedApk other){return other!=null&&bytes==other.bytes&&sha256.equals(other.sha256);}
    private static ReviewedApk read(InputStream in,OutputStream out,long size,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        if(size<=0||size>MAX)throw new IOException("APK 文件大小无效");
        MessageDigest digest;
        try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        byte[] buffer=new byte[65536];long done=0;
        while(done<size){
            check(cancelled);
            int n=in.read(buffer,0,(int)Math.min(buffer.length,size-done));
            if(n<0)throw new EOFException("APK 提前结束");
            if(n==0){int one=in.read();if(one<0)throw new EOFException("APK 提前结束");buffer[0]=(byte)one;n=1;}
            check(cancelled);
            digest.update(buffer,0,n);
            if(out!=null)out.write(buffer,0,n);
            done+=n;progress.accept(done);
        }
        check(cancelled);
        if(in.read()!=-1)throw new IOException("APK 大小发生变化");
        check(cancelled);
        StringBuilder hash=new StringBuilder(64);
        for(byte value:digest.digest()){hash.append(Character.forDigit((value>>>4)&15,16));hash.append(Character.forDigit(value&15,16));}
        return new ReviewedApk(done,hash.toString());
    }
    private static void check(BooleanSupplier cancelled)throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted()||cancelled.getAsBoolean())throw new InterruptedIOException("已取消 APK 核对");
    }
}
