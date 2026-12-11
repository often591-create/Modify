package com.often591.modify;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** Host checks for format detection and the platform-independent extraction limits. */
public final class ArchiveFormatTest {
    private static int checks;
    private static void check(boolean ok){checks++;if(!ok)throw new AssertionError("check "+checks);}
    private interface Action {void run() throws Exception;}
    private static void reject(Action a)throws Exception{
        checks++;try{a.run();}catch(IOException expected){return;}throw new AssertionError("Accepted invalid archive");
    }
    private static byte[] bytes(int... values){byte[] b=new byte[values.length];for(int i=0;i<b.length;i++)b[i]=(byte)values[i];return b;}
    private static File zip(File root,String name,String[] names,byte[][] payloads)throws Exception{
        File f=new File(root,name);
        try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(f))){
            for(int i=0;i<names.length;i++){out.putNextEntry(new ZipEntry(names[i]));out.write(payloads[i]);out.closeEntry();}
        }return f;
    }
    private static File sub(File root,String name)throws IOException{File d=new File(root,name);if(!d.mkdir())throw new IOException("mkdir");return d;}
    private static ArchiveReader reader(File dir,ArchiveDecoder decoder,boolean cancel){
        return new ArchiveReader(dir,new ArchiveReader.Device(100,480,new String[]{"arm64-v8a"},new String[]{"zh"},Collections.emptySet()),
            new ArchiveReader.Progress(){public void update(long d,long t,String s){} public boolean cancelled(){return cancel;}},decoder);
    }
    private static ArchiveDecoder fake(String name,long size,byte[] data){
        return (file,format)->new ArchiveDecoder.Reader(){
            int position;boolean seen;
            public ArchiveDecoder.Entry next(){if(seen)return null;seen=true;return new ArchiveDecoder.Entry(name,size,false,false);}
            public int read(byte[] b,int offset,int length){if(position==data.length)return -1;int n=Math.min(length,data.length-position);System.arraycopy(data,position,b,offset,n);position+=n;return n;}
            public void close(){}
        };
    }
    private static void delete(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)delete(c);f.delete();}
    public static void main(String[] args)throws Exception{
        check(ArchiveFormat.detect(bytes(0x50,0x4b,3,4),4)==ArchiveFormat.ZIP);
        check(ArchiveFormat.detect(bytes(0x52,0x61,0x72,0x21,0x1a,7,0),7)==ArchiveFormat.RAR);
        check(ArchiveFormat.detect(bytes(0x52,0x61,0x72,0x21,0x1a,7,1,0),8)==ArchiveFormat.RAR5);
        check(ArchiveFormat.detect(bytes(0x37,0x7a,0xbc,0xaf,0x27,0x1c),6)==ArchiveFormat.SEVEN_Z);
        check(ArchiveFormat.detect(bytes(0x1f,0x8b,8),3)==ArchiveFormat.GZIP);
        check(ArchiveFormat.detect(bytes(0x42,0x5a,0x68,0x39),4)==ArchiveFormat.BZIP2);
        check(ArchiveFormat.detect(bytes(0xfd,0x37,0x7a,0x58,0x5a,0),6)==ArchiveFormat.XZ);
        check(ArchiveFormat.detect(bytes(0x28,0xb5,0x2f,0xfd),4)==ArchiveFormat.ZSTD);
        check(ArchiveFormat.detect(bytes(4,0x22,0x4d,0x18),4)==ArchiveFormat.LZ4);
        check(ArchiveFormat.detect(bytes(0x50,0x4b),2)==ArchiveFormat.UNKNOWN);
        check(ArchiveFormat.detect(new byte[512],512)==ArchiveFormat.UNKNOWN);
        byte[] tar=new byte[512];tar[0]='a';Arrays.fill(tar,148,156,(byte)' ');long sum=0;for(byte b:tar)sum+=b&255;
        byte[] checksum=String.format(Locale.ROOT,"%06o",sum).getBytes("US-ASCII");
        System.arraycopy(checksum,0,tar,148,6);tar[154]=0;
        check(ArchiveFormat.detect(tar,512)==ArchiveFormat.TAR);tar[0]='b';check(ArchiveFormat.detect(tar,512)==ArchiveFormat.UNKNOWN);
        File root=Files.createTempDirectory("modify-formats").toFile();
        try{
            File apk=zip(root,"sample.apk",new String[]{"AndroidManifest.xml"},new byte[][]{ArchiveSecurityTest.splitMetadataFixture(false,"")});
            byte[] data=Files.readAllBytes(apk.toPath());
            File mislabeled=zip(root,"outer.zip",new String[]{"file.download"},new byte[][]{data});
            check(reader(sub(root,"renamed"),null,false).read(Collections.singletonList(mislabeled)).get(0).parts.size()==1);
            File aab=zip(root,"bundle.zip",new String[]{"BundleConfig.pb","base/manifest/AndroidManifest.xml"},new byte[][]{bytes(1),bytes(2)});
            reject(()->reader(sub(root,"aab"),null,false).read(Collections.singletonList(aab)));
            File apex=zip(root,"system.apex",new String[]{"AndroidManifest.xml","apex_payload.img"},new byte[][]{bytes(1),bytes(2)});
            reject(()->reader(sub(root,"apex"),null,false).read(Collections.singletonList(apex)));
            File rar=new File(root,"unknown.download");Files.write(rar.toPath(),bytes(0x52,0x61,0x72,0x21,0x1a,7,1,0));
            List<ArchiveReader.InstallSet> sets=reader(sub(root,"decode"),fake("nested/data",data.length,data),false).read(Collections.singletonList(rar));
            check(sets.size()==1 && Arrays.equals(data,Files.readAllBytes(sets.get(0).parts.get(0).file.toPath())));
            reject(()->reader(sub(root,"path"),fake("../base.apk",data.length,data),false).read(Collections.singletonList(rar)));
            reject(()->reader(sub(root,"declared"),fake("base.apk",data.length-1,data),false).read(Collections.singletonList(rar)));
            reject(()->reader(sub(root,"truncated"),fake("base.apk",data.length+1,data),false).read(Collections.singletonList(rar)));
            reject(()->reader(sub(root,"huge"),fake("ignored.txt",ArchivePolicy.MAX_SOURCE+1,data),false).read(Collections.singletonList(rar)));
            reject(()->reader(sub(root,"cancel"),fake("base.apk",data.length,data),true).read(Collections.singletonList(rar)));
            reject(()->reader(sub(root,"nonapk"),fake("source.java",3,bytes(1,2,3)),false).read(Collections.singletonList(rar)));
        }finally{delete(root);}
        System.out.println("ArchiveFormatTest: "+checks+" checks passed");
    }
}
