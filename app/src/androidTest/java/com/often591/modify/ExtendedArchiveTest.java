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
    @Test public void singleStreamArchivesKeepTheirNameAndTarInsideIsUnpacked()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File plain=new File(root,"stream.bin");
            try(GZIPOutputStream out=new GZIPOutputStream(new FileOutputStream(plain))){out.write(apk);}
            File first=output(root,"plain-out");
            assertEquals(1,ArchiveExtract.extract(app(),plain,"photo.jpg.gz",new ArchiveExtract.FileTarget(first),new AtomicBoolean(),(d,t,s)->{}));
            assertArrayEquals(apk,Files.readAllBytes(new File(first,"photo.jpg").toPath()));
            int[] filters={Archive.FILTER_GZIP,Archive.FILTER_XZ};
            for(int filter:filters){
                File tar=new File(root,"packed-"+filter);
                writeArchive(tar,filter,false,"folder/base.apk",apk);
                File out=output(root,"tar-out-"+filter);
                assertEquals(1,ArchiveExtract.extract(app(),tar,"backup.tar.gz",new ArchiveExtract.FileTarget(out),new AtomicBoolean(),(d,t,s)->{}));
                assertArrayEquals(apk,Files.readAllBytes(new File(out,"folder/base.apk").toPath()));
            }
            assertEquals("backup.tar",ArchiveExtract.streamName("backup.tgz"));
            assertEquals("解压结果",ArchiveExtract.streamName("..gz"));
        }finally{delete(root);}
    }
    @Test public void chineseCodePageZipNamesOpenOnThisAndroidVersion()throws Exception{
        File root=root();
        try{
            String[][] cases={{"GBK","安装说明.txt"},{"Big5","安裝說明.txt"}};
            for(String[] one:cases){
                File zip=new File(root,one[0]+".zip");
                try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(zip),java.nio.charset.Charset.forName(one[0]))){
                    out.putNextEntry(new ZipEntry(one[1]));out.write(7);out.closeEntry();
                }
                File out=output(root,one[0]+"-out");
                assertEquals(1,ArchiveExtract.extract(app(),zip,new ArchiveExtract.FileTarget(out),new AtomicBoolean(),(d,t,s)->{}));
                assertTrue(new File(out,one[1]).isFile());
            }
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
    /** WinRAR stores folder entries by default: a folder header followed by a stored file inside it. */
    private static byte[] rar5WithFolder(byte[] apk){
        byte[] dir="docs".getBytes(StandardCharsets.UTF_8),name="docs/base.apk".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out=new ByteArrayOutputStream();append(out,new byte[]{'R','a','r','!',26,7,1,0});
        append(out,rar5Header(new byte[]{1,0,0}));
        ByteArrayOutputStream d=new ByteArrayOutputStream();vint(d,2);vint(d,0);vint(d,1);vint(d,0);vint(d,040755);vint(d,0);vint(d,1);vint(d,dir.length);append(d,dir);
        append(out,rar5Header(d.toByteArray()));
        ByteArrayOutputStream f=new ByteArrayOutputStream();vint(f,2);vint(f,2);vint(f,apk.length);vint(f,4);vint(f,apk.length);vint(f,0100644);le(f,crc(apk),4);vint(f,0);vint(f,1);vint(f,name.length);append(f,name);
        append(out,rar5Header(f.toByteArray()));append(out,apk);append(out,rar5Header(new byte[]{5,0,0}));return out.toByteArray();
    }
    @Test public void rar5FolderEntriesExtractAndInstall()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File rar=new File(root,"folders.rar");Files.write(rar.toPath(),rar5WithFolder(apk));
            File out=output(root,"rar5-extract");
            assertEquals(2,ArchiveExtract.extract(app(),rar,new ArchiveExtract.FileTarget(out),new AtomicBoolean(),(d,t,s)->{}));
            assertTrue(new File(out,"docs").isDirectory());
            assertArrayEquals(apk,Files.readAllBytes(new File(out,"docs/base.apk").toPath()));
            verify(root,rar,apk,"rar5-folder");
        }finally{delete(root);}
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
    private static byte[] nativeRar5Payload(File file)throws Exception{
        try(ArchiveDecoder.Reader reader=new NativeArchiveDecoder().open(file,ArchiveFormat.RAR5);
            ByteArrayOutputStream output=new ByteArrayOutputStream()){
            assertNotNull(reader.next());byte[] block=new byte[64];
            for(int count;(count=reader.read(block,0,block.length))!=-1;){
                assertTrue(output.size()+count<=4096);output.write(block,0,count);
            }
            assertNull(reader.next());return output.toByteArray();
        }
    }
    @Test public void unsafeNamesCorruptionAndCancellationFailClosed()throws Exception{
        File root=root();byte[] apk=fixture();
        try{
            File bad=new File(root,"bad.tar");writeArchive(bad,Archive.FILTER_NONE,false,"../base.apk",apk);
            reject(root,bad,"path",false);
            File r=new File(root,"bad.rar");byte[] damaged=rar5(apk);damaged[damaged.length/2]^=0x55;
            Files.write(r.toPath(),damaged);reject(root,r,"crc",false);
            ArchiveReader.Progress progress=progress();
            try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app(),progress)){
                try{
                    new ArchiveReader(output(root,"remote-crc"),new ArchiveReader.Device(Build.VERSION.SDK_INT,480,
                            Build.SUPPORTED_ABIS,new String[]{"en"},Collections.emptySet()),progress,decoder).read(Collections.singletonList(r));
                    fail("Corrupt stored RAR5 accepted by production remote decoder");
                }catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains("CRC"));}
                assertTrue(decoder.processId()>0 && decoder.processId()!=Process.myPid());
            }
            // CRC32 zero is a real advertised checksum, not a missing checksum.
            byte[] zero={(byte)0x9d,0x0a,(byte)0xd9,0x6d};assertEquals(0L,crc(zero));
            File z=new File(root,"zero-crc.rar");byte[] zeroArchive=rar5(zero);Files.write(z.toPath(),zeroArchive);
            assertArrayEquals(zero,nativeRar5Payload(z));
            zeroArchive[zeroArchive.length-9]^=1;Files.write(z.toPath(),zeroArchive);
            try{nativeRar5Payload(z);fail("Corruption bypassed advertised zero CRC");}
            catch(IOException expected){assertTrue(expected.getMessage().contains("CRC"));}
            byte[] badHeader=rar5(zero);badHeader[16]^=1;Files.write(z.toPath(),badHeader);
            try{nativeRar5Payload(z);fail("Corrupt RAR5 header accepted");}
            catch(IOException expected){assertTrue(expected.getMessage().contains("CRC"));}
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
    private static String shellText(String command,int limit,long deadline)throws IOException{
        android.os.ParcelFileDescriptor descriptor=InstrumentationRegistry.getInstrumentation()
                .getUiAutomation().executeShellCommand(command);
        if(descriptor==null)throw new IOException("No child identity descriptor");
        try(InputStream input=new android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor);
            ByteArrayOutputStream output=new ByteArrayOutputStream()){
            android.system.StructPollfd poll=new android.system.StructPollfd();
            poll.fd=descriptor.getFileDescriptor();
            poll.events=(short)(OsConstants.POLLIN|OsConstants.POLLHUP);
            byte[] buffer=new byte[512];
            while(true){
                long remaining=deadline-SystemClock.elapsedRealtime();
                if(remaining<=0 || Os.poll(new android.system.StructPollfd[]{poll},(int)remaining)==0)
                    throw new IOException("Timed out reading child identity");
                int count=input.read(buffer);
                if(count<0)break;
                if(count==0 || output.size()+count>limit)throw new IOException("Invalid child identity length");
                output.write(buffer,0,count);
            }
            return new String(output.toByteArray(),StandardCharsets.UTF_8);
        }catch(android.system.ErrnoException e){throw new IOException("Cannot inspect child identity",e);}
    }
    private static String[] statFields(String stat,int pid)throws IOException{
        if(!stat.startsWith(pid+" ("))throw new IOException("Child identity unavailable");
        int end=stat.lastIndexOf(')');if(end<0)throw new IOException("Invalid child identity");
        String[] fields=stat.substring(end+2).trim().split("\\s+");
        if(fields.length<20 || !fields[19].matches("[0-9]+"))throw new IOException("Truncated child identity");
        return fields;
    }
    private static String processStart(int pid)throws IOException{
        return processStart(pid,SystemClock.elapsedRealtime()+5000);
    }
    private static String processStart(int pid,long deadline)throws IOException{
        if(pid<=0 || pid==Process.myPid())throw new IOException("Invalid child PID");
        // Android 15 can hide another non-debuggable process's /proc entry even
        // from the same app UID. Keep identity checks in the instrumentation shell.
        return statFields(shellText("cat /proc/"+pid+"/stat",4096,deadline),pid)[19];
    }
    private static String stoppedThreads(int pid,String start,long deadline)throws IOException{
        if(!start.equals(processStart(pid,deadline)))throw new IOException("Owned child process was replaced");
        // executeShellCommand starts a program directly; it does not expand '*'.
        // Enumerate first, then pass only validated numeric paths to cat.
        String listing=shellText("ls -1 /proc/"+pid+"/task",4096,deadline).trim();
        SortedSet<Integer> expected=new TreeSet<>();
        if(!listing.isEmpty())for(String value:listing.split("\\s+")){
            if(!value.matches("[0-9]+"))throw new IOException("Invalid child thread listing");
            int tid;
            try{tid=Integer.parseInt(value);}
            catch(NumberFormatException e){throw new IOException("Invalid child thread PID",e);}
            if(tid<=0 || !expected.add(tid) || expected.size()>256)
                throw new IOException("Invalid child thread list");
        }
        if(!expected.contains(pid))throw new IOException("Owned child process is no longer present");
        StringBuilder command=new StringBuilder("cat");
        for(int tid:expected)command.append(" /proc/").append(pid).append("/task/").append(tid).append("/stat");
        String snapshot=shellText(command.toString(),65536,deadline);
        Set<Integer> observed=new HashSet<>();
        SortedSet<String> identities=new TreeSet<>();
        boolean leader=false,allStopped=true;
        for(String stat:snapshot.split("\n")){
            if(stat.isEmpty())continue;
            int space=stat.indexOf(' ');
            if(space<=0 || !stat.substring(0,space).matches("[0-9]+"))
                throw new IOException("Invalid child thread identity");
            int tid;
            try{tid=Integer.parseInt(stat.substring(0,space));}
            catch(NumberFormatException e){throw new IOException("Invalid child thread PID",e);}
            if(!expected.contains(tid) || !observed.add(tid))throw new IOException("Unexpected child thread identity");
            String[] fields=statFields(stat,tid);
            if(tid==pid){
                if(!start.equals(fields[19]))throw new IOException("Owned child process was replaced");
                leader=true;
            }
            if(!identities.add(tid+":"+fields[19]+":"+fields[0]) || identities.size()>256)
                throw new IOException("Invalid child thread list");
            if(!"T".equals(fields[0]))allStopped=false;
        }
        if(!start.equals(processStart(pid,deadline)))throw new IOException("Owned child process was replaced");
        // A thread may exit between listing and reading. Never accept a partial
        // snapshot: retry within the same deadline after rechecking the owner.
        if(!leader || !observed.equals(expected))return "RETRY incomplete thread snapshot";
        return (allStopped?"T ":"ACTIVE ")+String.join(",",identities);
    }
    private static void awaitStopped(int pid,String start,IBinder binder)throws IOException{
        long deadline=SystemClock.elapsedRealtime()+5000;
        String previous=null;
        while(SystemClock.elapsedRealtime()<deadline){
            if(!binder.isBinderAlive())throw new IOException("Owned child died before suspension");
            String current=stoppedThreads(pid,start,deadline);
            // kill(SIGSTOP) only queues a group stop. The leader can be stopped
            // while a Binder thread is still running. Require two matching task
            // snapshots with EVERY thread in T before testing the blocked RPC.
            if(current.startsWith("T ") && current.equals(previous))return;
            previous=current;
            SystemClock.sleep(20);
        }
        throw new IOException("Owned child threads did not reach stopped state: "+previous);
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
                    awaitStopped(pid,start,binder);
                    responsiveUi();long before=SystemClock.elapsedRealtime();
                    try{reader.next();fail("Stopped process returned metadata");}
                    catch(IOException expected){assertTrue(expected.getMessage().contains("未响应"));}
                    assertTrue("IPC timeout did not bound caller wait",SystemClock.elapsedRealtime()-before<5000);
                    responsiveUi();
                }finally{
                    // Resume only the same owned process. After an RPC timeout,
                    // queued abort terminates it; if setup failed, resource close
                    // below still releases the reader and its owner normally.
                    if(stopped && binder.isBinderAlive() && start.equals(processStart(pid)))Os.kill(pid,OsConstants.SIGCONT);
                }
                assertTrue("Timed-out child was not reclaimed",dead.await(5,TimeUnit.SECONDS));
            }
            verify(root,tar,apk,"after-timeout");
        }finally{delete(root);}
    }
}
