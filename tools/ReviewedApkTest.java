package com.often591.modify;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
final class ReviewedApkTest{
    static int n;
    interface Checked{void run()throws Exception;}
    static void check(boolean ok){if(!ok)throw new AssertionError("reviewed APK case "+n);n++;}
    static void rejected(Checked operation)throws Exception{try{operation.run();throw new AssertionError("expected refusal");}catch(IOException expected){n++;}}
    public static void main(String[]args)throws Exception{
        Path file=Files.createTempFile("reviewed-apk",".apk");
        try{
            byte[] data=new byte[200_003];new Random(17).nextBytes(data);Files.write(file,data);
            AtomicLong count=new AtomicLong();ReviewedApk first=ReviewedApk.capture(file.toFile(),()->false,count::set);
            check(first.bytes==data.length&&count.get()==data.length);
            check(first.sha256.equals(ApkFacts.sha256(data)));
            first.verify(file.toFile(),()->false,v->{});n++;
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            first.transfer(new ByteArrayInputStream(data),out,()->false,count::set);
            check(Arrays.equals(out.toByteArray(),data));check(count.get()==data.length);
            for(int offset:new int[]{0,65535,65536,131072,data.length-1}){
                byte[] changed=data.clone();changed[offset]^=1;
                Files.write(file,changed);
                rejected(()->first.verify(file.toFile(),()->false,v->{}));
                rejected(()->first.transfer(new ByteArrayInputStream(changed),new ByteArrayOutputStream(),()->false,v->{}));
            }
            rejected(()->first.transfer(new ByteArrayInputStream(Arrays.copyOf(data,data.length-1)),new ByteArrayOutputStream(),()->false,v->{}));
            rejected(()->first.transfer(new ByteArrayInputStream(Arrays.copyOf(data,data.length+1)),new ByteArrayOutputStream(),()->false,v->{}));
            AtomicBoolean cancel=new AtomicBoolean();
            rejected(()->first.transfer(new ByteArrayInputStream(data),new ByteArrayOutputStream(),cancel::get,v->cancel.set(true)));
            rejected(()->ReviewedApk.capture(file.toFile(),()->true,v->{}));
            Files.write(file,new byte[0]);rejected(()->ReviewedApk.capture(file.toFile(),()->false,v->{}));
            Files.write(file,data);
            InputStream zeroReads=new ByteArrayInputStream(data){boolean zero=true;@Override public synchronized int read(byte[] b,int off,int len){if(zero){zero=false;return 0;}return super.read(b,off,len);}};
            first.transfer(zeroReads,new ByteArrayOutputStream(),()->false,v->{});n++;
            check(first.same(ReviewedApk.capture(file.toFile(),()->false,v->{})));
            System.out.println("ReviewedApk: "+n+" exact bytes, mutation, size and cancellation checks passed");
        }finally{Files.deleteIfExists(file);}
    }
}
