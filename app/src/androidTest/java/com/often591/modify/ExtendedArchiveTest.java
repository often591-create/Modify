package com.often591.modify;

import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private static ArchiveReader.Progress progress(){
        return new ArchiveReader.Progress(){public void update(long d,long t,String s){}public boolean cancelled(){return false;}};
    }
    private static void verify(File root,File archive,byte[] apk,String id)throws Exception{
        ArchiveReader.Progress progress=progress();
        try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app(),progress)){
            List<ArchiveReader.InstallSet> sets=new ArchiveReader(output(root,id),
                    new ArchiveReader.Device(Build.VERSION.SDK_INT,480,Build.SUPPORTED_ABIS,new String[]{"zh","en"},Collections.emptySet()),
                    progress,decoder).read(Collections.singletonList(archive));
            assertTrue(decoder.processId()>0 && decoder.processId()!=Process.myPid());
            assertEquals(1,sets.size());assertEquals("com.often591.modify.fixture",sets.get(0).pkg);
            assertEquals(1,sets.get(0).parts.size());assertArrayEquals(apk,Files.readAllBytes(sets.get(0).parts.get(0).file.toPath()));
        }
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

    private static IArchiveService remote(RemoteArchiveDecoder decoder)throws Exception{
        java.lang.reflect.Field field=RemoteArchiveDecoder.class.getDeclaredField("remote");field.setAccessible(true);
        return (IArchiveService)field.get(decoder);
    }
    private static String owner(RemoteArchiveDecoder decoder)throws Exception{
        java.lang.reflect.Field field=RemoteArchiveDecoder.class.getDeclaredField("owner");field.setAccessible(true);
        return (String)field.get(decoder);
    }
    private static void responsiveUi(){
        AtomicBoolean ran=new AtomicBoolean();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->ran.set(true));
        assertTrue("Main thread did not respond after decoder failure",ran.get());
    }
    @Test public void separateProcessCancellationAndCompetingOwnerStayContained()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File tar=new File(root,"isolation.tar");writeArchive(tar,Archive.FILTER_NONE,false,"base.apk",apk);
            try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app(),progress());
                ArchiveDecoder.Reader reader=decoder.open(tar,ArchiveFormat.TAR)){
                assertTrue(decoder.processId()>0 && decoder.processId()!=Process.myPid());
                assertNotNull(reader.next());
                try(RemoteArchiveDecoder competitor=new RemoteArchiveDecoder(app(),progress())){
                    try(ArchiveDecoder.Reader unused=competitor.open(tar,ArchiveFormat.TAR)){fail("Competing owner accepted");}
                    catch(IOException expected){assertTrue(expected.getMessage().contains("上一个解压任务"));}
                }
                byte[] block=new byte[16];assertEquals(16,reader.read(block,0,block.length));
                assertArrayEquals(Arrays.copyOf(apk,16),block);
                IBinder binder=remote(decoder).asBinder();CountDownLatch dead=new CountDownLatch(1);
                binder.linkToDeath(dead::countDown,0);
                decoder.cancel();
                try{reader.read(block,0,block.length);fail("Cancelled decoder returned data");}
                catch(IOException expected){assertTrue(expected.getMessage().contains("取消"));}
                assertTrue("Owned archive process did not terminate",dead.await(5,TimeUnit.SECONDS));
                responsiveUi();
            }
            verify(root,tar,apk,"after-cancel");
        }finally{delete(root);}
    }
    @Test public void unexpectedDecoderDeathFailsAndFreshDecoderRecovers()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File seven=new File(root,"death.7z");writeArchive(seven,Archive.FILTER_NONE,true,"base.apk",apk);
            try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app(),progress());
                ArchiveDecoder.Reader reader=decoder.open(seven,ArchiveFormat.SEVEN_Z)){
                assertTrue(decoder.processId()>0 && decoder.processId()!=Process.myPid());
                IArchiveService service=remote(decoder);CountDownLatch dead=new CountDownLatch(1);
                service.asBinder().linkToDeath(dead::countDown,0);
                // Terminate the exact owned child via its token-fenced protocol;
                // this never sends a signal to a possibly reused numeric PID.
                service.abort(owner(decoder));
                assertTrue(dead.await(5,TimeUnit.SECONDS));
                try{reader.next();fail("Dead process returned metadata");}
                catch(IOException expected){assertNotNull(expected.getMessage());}
                responsiveUi();
            }
            verify(root,seven,apk,"after-death");
        }finally{delete(root);}
    }
    private static String processStart(int pid)throws IOException{
        String stat=new String(Files.readAllBytes(new File("/proc/"+pid+"/stat").toPath()),StandardCharsets.UTF_8);
        int end=stat.lastIndexOf(')');if(end<0)throw new IOException("Invalid child identity");
        String[] fields=stat.substring(end+2).split(" ");
        if(fields.length<20)throw new IOException("Truncated child identity");
        return fields[19]; // field 22 (starttime), after removing pid and comm.
    }
    @Test public void stoppedDecoderTimesOutWithoutBlockingUiOrLeakingOwner()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File tar=new File(root,"timeout.tar");writeArchive(tar,Archive.FILTER_NONE,false,"base.apk",apk);
            try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app(),progress(),1500);
                ArchiveDecoder.Reader reader=decoder.open(tar,ArchiveFormat.TAR)){
                int pid=decoder.processId();assertTrue(pid>0 && pid!=Process.myPid());
                IArchiveService service=remote(decoder);IBinder binder=service.asBinder();
                assertTrue(binder.pingBinder());String start=processStart(pid);
                CountDownLatch dead=new CountDownLatch(1);binder.linkToDeath(dead::countDown,0);
                boolean stopped=false;
                try{
                    assertEquals(start,processStart(pid));Os.kill(pid,OsConstants.SIGSTOP);stopped=true;
                    responsiveUi();long before=SystemClock.elapsedRealtime();
                    try{reader.next();fail("Stopped process returned metadata");}
                    catch(IOException expected){assertTrue(expected.getMessage().contains("未响应"));}
                    assertTrue("IPC timeout did not bound caller wait",SystemClock.elapsedRealtime()-before<5000);
                    responsiveUi();
                }finally{
                    // Only resume the same owned process; abort is already queued
                    // on its Binder and will terminate it after the resume.
                    if(stopped && binder.isBinderAlive() && start.equals(processStart(pid)))Os.kill(pid,OsConstants.SIGCONT);
                }
                assertTrue("Timed-out child was not reclaimed",dead.await(5,TimeUnit.SECONDS));
            }
            verify(root,tar,apk,"after-timeout");
        }finally{delete(root);}
    }
}
