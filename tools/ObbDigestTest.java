package com.often591.modify;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
public final class ObbDigestTest{
    static int count;
    static void check(boolean ok){count++;if(!ok)throw new AssertionError("check "+count);}
    interface Action{void run()throws Exception;}
    static void fails(Action work)throws Exception{try{work.run();throw new AssertionError("expected IOException");}catch(IOException good){count++;}}
    public static void main(String[] args)throws Exception{
        File f=File.createTempFile("modify-obb",".tmp");
        try{
            byte[] bytes=new byte[131079];for(int i=0;i<bytes.length;i++)bytes[i]=(byte)(i%251);
            Files.write(f.toPath(),bytes);
            ObbDigest d=ObbDigest.capture(f,()->false,n->{});
            StringBuilder expected=new StringBuilder();
            for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))expected.append(String.format("%02x",b&255));
            check(d.bytes==bytes.length);check(expected.toString().equals(d.sha256));
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            ObbDigest.verify(new ByteArrayInputStream(bytes),output,d.bytes,d.sha256,()->false,n->{});
            check(Arrays.equals(bytes,output.toByteArray()));
            byte[] changed=bytes.clone();changed[changed.length-1]^=1;
            fails(()->ObbDigest.verify(new ByteArrayInputStream(changed),null,d.bytes,d.sha256,()->false,n->{}));
            fails(()->ObbDigest.verify(new ByteArrayInputStream(Arrays.copyOf(bytes,bytes.length-1)),null,d.bytes,d.sha256,()->false,n->{}));
            fails(()->ObbDigest.verify(new ByteArrayInputStream(Arrays.copyOf(bytes,bytes.length+1)),null,d.bytes,d.sha256,()->false,n->{}));
            AtomicBoolean cancelled=new AtomicBoolean();
            fails(()->ObbDigest.verify(new ByteArrayInputStream(bytes),null,d.bytes,d.sha256,cancelled::get,n->cancelled.set(true)));
            fails(()->ObbDigest.verify(new ByteArrayInputStream(bytes),null,d.bytes,"wrong",()->false,n->{}));
            fails(()->ObbDigest.verify(new ByteArrayInputStream(bytes),null,ObbDigest.MAX+1,d.sha256,()->false,n->{}));
            fails(()->ObbDigest.verify(new ByteArrayInputStream(bytes),null,0,d.sha256,()->false,n->{}));
            check(ObbDigest.valid(ObbDigest.MAX,d.sha256));check(!ObbDigest.valid(1,null));check(!ObbDigest.valid(-1,d.sha256));
            check(!ObbDigest.valid(1,d.sha256.toUpperCase(java.util.Locale.ROOT)));
            System.out.println("ObbDigestTest "+count+" PASS");
        }finally{f.delete();}
    }
}
