package com.often591.modify;

import android.content.Context;
import android.os.Build;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import me.zhanghai.android.libarchive.Archive;
import me.zhanghai.android.libarchive.ArchiveEntry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Decode real archives containing the CI-built APK; compare every byte before installation. */
@RunWith(AndroidJUnit4.class)
public final class ExtendedArchiveTest {
    private static File root()throws IOException{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        return Files.createTempDirectory(c.getCacheDir().toPath(),"archive-test-").toFile();
    }
    private static byte[] fixture()throws IOException{
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("modify-fixture.apk");
            ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);return out.toByteArray();
        }
    }
    private static File output(File root,String name)throws IOException{
        File d=new File(root,name);if(!d.mkdir())throw new IOException("mkdir");return d;
    }
    private static void delete(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)delete(c);f.delete();}
    private static ArchiveReader reader(File out,boolean cancel){
        return new ArchiveReader(out,new ArchiveReader.Device(Build.VERSION.SDK_INT,480,Build.SUPPORTED_ABIS,new String[]{"zh","en"},Collections.emptySet()),
            new ArchiveReader.Progress(){public void update(long d,long t,String s){}public boolean cancelled(){return cancel;}},new NativeArchiveDecoder());
    }
    private static void verify(File root,File archive,byte[] apk,String id)throws Exception{
        List<ArchiveReader.InstallSet> sets=reader(output(root,id),false).read(Collections.singletonList(archive));
        assertEquals(1,sets.size());assertEquals("com.often591.modify.fixture",sets.get(0).pkg);
        assertEquals(1,sets.get(0).parts.size());assertArrayEquals(apk,Files.readAllBytes(sets.get(0).parts.get(0).file.toPath()));
    }
    static void writeArchive(File f,int filter,boolean seven,String name,byte[] payload)throws Exception{
        long a=Archive.writeNew();assertNotEquals(0L,a);
        try{
            Archive.setCharset(a,"UTF-8".getBytes(StandardCharsets.UTF_8));
            if(seven) Archive.writeSetFormat7zip(a);else Archive.writeSetFormatUstar(a);
            if(filter!=Archive.FILTER_NONE)Archive.writeAddFilter(a,filter);
            Archive.writeOpenFileName(a,f.getAbsolutePath().getBytes(StandardCharsets.UTF_8));
            long entry=ArchiveEntry.new1();
            try{
                ArchiveEntry.setPathname(entry,name.getBytes(StandardCharsets.UTF_8));
                ArchiveEntry.setFiletype(entry,ArchiveEntry.AE_IFREG);
                ArchiveEntry.setPerm(entry,0644);ArchiveEntry.setSize(entry,payload.length);
                Archive.writeHeader(a,entry);
                ByteBuffer b=ByteBuffer.wrap(payload);Archive.writeData(a,b);assertFalse(b.hasRemaining());
                Archive.writeFinishEntry(a);
            }finally{ArchiveEntry.free(entry);}
            Archive.writeClose(a);
        }finally{Archive.free(a);}
    }
    @Test public void tarAndCompressedTarAndSevenZipPreserveExactApk()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            int[] filters={Archive.FILTER_NONE,Archive.FILTER_GZIP,Archive.FILTER_BZIP2,Archive.FILTER_XZ,Archive.FILTER_ZSTD,Archive.FILTER_LZ4};
            for(int filter:filters){
                File f=new File(root,"archive-"+filter+".download");
                writeArchive(f,filter,false,"./下载/base.apk",apk);
                verify(root,f,apk,"out-"+filter);
            }
            File seven=new File(root,"renamed-file");
            writeArchive(seven,Archive.FILTER_NONE,true,"folder/base.apk",apk);
            verify(root,seven,apk,"out-seven");
        }finally{delete(root);}
    }
    @Test public void rawGzipAndNestedArchivesRequireNoFilenameHint()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File gzip=new File(root,"download.bin");
            try(GZIPOutputStream out=new GZIPOutputStream(new FileOutputStream(gzip))){out.write(apk);}
            verify(root,gzip,apk,"gzip");
            File tar=new File(root,"archive.tar");
            writeArchive(tar,Archive.FILTER_NONE,false,"payload.data",apk);
            File zip=new File(root,"outer.zip");
            try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(zip))){
                out.putNextEntry(new ZipEntry("inner.download"));out.write(Files.readAllBytes(tar.toPath()));out.closeEntry();
            }
            verify(root,zip,apk,"nested");
        }finally{delete(root);}
    }
    private static void le(ByteArrayOutputStream out,long n,int count){for(int i=0;i<count;i++)out.write((int)(n>>(8*i))&255);}
    private static void append(ByteArrayOutputStream out,byte[] b){out.write(b,0,b.length);}
    private static long crc(byte[] b){CRC32 c=new CRC32();c.update(b);return c.getValue();}
    private static byte[] rar4Header(int type,int flags,byte[] payload){
        ByteArrayOutputStream body=new ByteArrayOutputStream();body.write(type);le(body,flags,2);le(body,payload.length+7,2);append(body,payload);
        ByteArrayOutputStream out=new ByteArrayOutputStream();le(out,crc(body.toByteArray()),2);append(out,body.toByteArray());return out.toByteArray();
    }
    private static byte[] rar4(byte[] apk){
        byte[] name="base.apk".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out=new ByteArrayOutputStream();append(out,new byte[]{'R','a','r','!',26,7,0});
        append(out,rar4Header(0x73,0,new byte[6]));
        ByteArrayOutputStream file=new ByteArrayOutputStream();le(file,apk.length,4);le(file,apk.length,4);file.write(3);le(file,crc(apk),4);le(file,0,4);
        file.write(20);file.write(0x30);le(file,name.length,2);le(file,0100644,4);append(file,name);
        append(out,rar4Header(0x74,0x8000,file.toByteArray()));append(out,apk);append(out,rar4Header(0x7b,0,new byte[0]));return out.toByteArray();
    }
    private static void vint(ByteArrayOutputStream b,long n){while(n>=128){b.write((int)(n&127)|128);n>>>=7;}b.write((int)n);}
    private static byte[] rar5Header(byte[] data){
        ByteArrayOutputStream body=new ByteArrayOutputStream();vint(body,data.length);append(body,data);
        ByteArrayOutputStream out=new ByteArrayOutputStream();le(out,crc(body.toByteArray()),4);append(out,body.toByteArray());return out.toByteArray();
    }
    private static byte[] rar5(byte[] apk){
        byte[] name="base.apk".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out=new ByteArrayOutputStream();append(out,new byte[]{'R','a','r','!',26,7,1,0});
        append(out,rar5Header(new byte[]{1,0,0}));
        ByteArrayOutputStream f=new ByteArrayOutputStream();vint(f,2);vint(f,2);vint(f,apk.length);vint(f,4);vint(f,apk.length);vint(f,0100644);le(f,crc(apk),4);vint(f,0);vint(f,1);vint(f,name.length);append(f,name);
        append(out,rar5Header(f.toByteArray()));append(out,apk);append(out,rar5Header(new byte[]{5,0,0}));return out.toByteArray();
    }
    @Test public void rar4AndRar5StoredPackagesDecode()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File a=new File(root,"legacy.rar"),b=new File(root,"modern.rar");
            Files.write(a.toPath(),rar4(apk));Files.write(b.toPath(),rar5(apk));
            verify(root,a,apk,"rar4");verify(root,b,apk,"rar5");
        }finally{delete(root);}
    }
    private static void reject(File root,File source,String name,boolean cancel)throws Exception{
        try{reader(output(root,name),cancel).read(Collections.singletonList(source));fail("Unsafe archive accepted");}
        catch(IOException expected){assertNotNull(expected.getMessage());}
    }
    @Test public void unsafeNamesCorruptionAndCancellationFailClosed()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File bad=new File(root,"bad.tar");writeArchive(bad,Archive.FILTER_NONE,false,"../base.apk",apk);
            reject(root,bad,"path",false);
            File r=new File(root,"bad.rar");byte[] damaged=rar5(apk);damaged[damaged.length/2]^=0x55;
            Files.write(r.toPath(),damaged);reject(root,r,"crc",false);
            File valid=new File(root,"valid.7z");writeArchive(valid,Archive.FILTER_NONE,true,"base.apk",apk);
            reject(root,valid,"cancel",true);
        }finally{delete(root);}
    }
}
