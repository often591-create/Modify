package com.often591.modify;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Runs the packaged Android ABI library; no Shizuku or access outside app cache is used. */
@RunWith(AndroidJUnit4.class)
public final class NativeSmokeTest {
    private static final class Directory implements AutoCloseable {
        final File root;
        final ParcelFileDescriptor descriptor;
        Directory()throws Exception {
            Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
            NativeFiles.init(context);
            root=new File(context.getCacheDir(),"native-test-"+UUID.randomUUID());
            if(!root.mkdir())throw new IOException("Could not create native-test directory");
            try(ParcelFileDescriptor cache=NativeFiles.openCacheRoot(context)) {
                descriptor=RemoteFiles.openDirectory("/proc/self/fd/"+cache.getFd()+"/"+root.getName(),false);
            }
            assertTrue(OsConstants.S_ISDIR(Os.fstat(descriptor.getFileDescriptor()).st_mode));
            assertTrue("Owned directory FD lost CLOEXEC",NativeFiles.isCloseOnExec(descriptor.getFd()));
        }
        String path(String name){return "/proc/self/fd/"+descriptor.getFd()+"/"+name;}
        void put(String name,String text)throws IOException{Files.write(new File(root,name).toPath(),text.getBytes(StandardCharsets.UTF_8));}
        String read(String name)throws IOException{return new String(Files.readAllBytes(new File(root,name).toPath()),StandardCharsets.UTF_8);}
        @Override public void close()throws IOException{
            descriptor.close();File[] files=root.listFiles();if(files!=null)for(File file:files)file.delete();root.delete();
        }
    }
    private static void rejectsDirectory(String path) throws Exception {
        try (ParcelFileDescriptor ignored=RemoteFiles.openDirectory(path,false)) {
            fail("Non-directory or symlink accepted as a directory");
        } catch (IOException | android.system.ErrnoException expected) {
            assertNotNull(expected.getMessage());
        }
    }
    private static void verifyOwnedFileDescriptors(Directory directory) throws Exception {
        String name="owned-中文📱.txt";
        byte[] payload="owned payload".getBytes(StandardCharsets.UTF_8);
        FileDescriptor outputHandle;
        try(ParcelFileDescriptor output=NativeFiles.createExclusive(directory.path(name));
            java.io.OutputStream stream=new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
            outputHandle=output.getFileDescriptor();
            assertTrue("Created file FD lost CLOEXEC",NativeFiles.isCloseOnExec(output.getFd()));
            assertEquals(0600,Os.fstat(outputHandle).st_mode&0777);
            stream.write(payload);
        }
        assertFalse("Owned output descriptor was not closed",outputHandle.valid());
        try(ParcelFileDescriptor ignored=NativeFiles.createExclusive(directory.path(name))) {
            fail("Exclusive create overwrote an existing file");
        }catch(IOException expected){assertTrue(expected.getMessage().contains("目标已存在"));}
        FileDescriptor inputHandle;
        try(ParcelFileDescriptor input=NativeFiles.openReadOnly(directory.path(name));
            java.io.InputStream stream=new ParcelFileDescriptor.AutoCloseInputStream(input)) {
            inputHandle=input.getFileDescriptor();
            assertTrue("Read file FD lost CLOEXEC",NativeFiles.isCloseOnExec(input.getFd()));
            byte[] actual=new byte[payload.length];int offset=0;
            while(offset<actual.length){int n=stream.read(actual,offset,actual.length-offset);assertTrue(n>0);offset+=n;}
            assertArrayEquals(payload,actual);assertEquals(-1,stream.read());
        }
        assertFalse("Owned input descriptor was not closed",inputHandle.valid());
    }
    @Test public void packagedJniPreservesUnicodeAndNeverClobbersExistingTarget()throws Exception{
        try(Directory directory=new Directory()){
            verifyOwnedFileDescriptors(directory);
            String source="中文📁來源.txt",target="中文🧪目標.txt";
            directory.put(source,"original payload");
            rejectsDirectory(directory.path(source));
            String link=directory.path("directory-link");
            Os.symlink(directory.root.getAbsolutePath(),link);
            rejectsDirectory(link);
            Os.remove(link);
            String empty=directory.path("empty-directory");
            Os.mkdir(empty,0700);Os.remove(empty);
            assertFalse(new File(directory.root,"empty-directory").exists());
            directory.put("temporary-file","temporary");Os.remove(directory.path("temporary-file"));
            assertFalse(new File(directory.root,"temporary-file").exists());
            NativeFiles.renameNoReplace(directory.path(source),directory.path(target));
            assertFalse(new File(directory.root,source).exists());assertEquals("original payload",directory.read(target));
            directory.put(source,"replacement must remain");
            try{NativeFiles.renameNoReplace(directory.path(source),directory.path(target));fail("Existing target was overwritten");}
            catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains("目标已存在"));}
            assertEquals("original payload",directory.read(target));assertEquals("replacement must remain",directory.read(source));
            for(String invalid:new String[]{"../outside","nested/name","bad\u0000name","bad\\name","\ud800"}){
                try{NativeFiles.renameNoReplace(directory.path(source),directory.path(invalid));fail("Invalid path accepted");}
                catch(IOException expected){assertNotNull(expected.getMessage());}
            }
            assertEquals("replacement must remain",directory.read(source));
        }
    }
    @Test public void concurrentJniRenamesHaveOneWinnerAndPreserveEveryLosingSource()throws Exception{
        try(Directory directory=new Directory()){
            final int count=8;CountDownLatch ready=new CountDownLatch(count),start=new CountDownLatch(1),done=new CountDownLatch(count);
            AtomicInteger wins=new AtomicInteger(),winner=new AtomicInteger(-1);
            AtomicReference<Throwable> failure=new AtomicReference<>();List<Thread> workers=new ArrayList<>();
            for(int index=0;index<count;index++){
                final int id=index;directory.put("source-"+id,"payload-"+id);
                Thread worker=new Thread(()->{
                    ready.countDown();
                    try{
                        if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("Start barrier timed out");
                        try{NativeFiles.renameNoReplace(directory.path("source-"+id),directory.path("winner"));wins.incrementAndGet();winner.set(id);}
                        catch(IOException expected){if(!expected.getMessage().contains("目标已存在"))throw expected;}
                    }catch(Throwable error){failure.compareAndSet(null,error);}finally{done.countDown();}
                },"modify-native-test-"+id);
                workers.add(worker);worker.start();
            }
            try{
                assertTrue("Native workers did not start",ready.await(10,TimeUnit.SECONDS));start.countDown();
                assertTrue("Atomic rename timed out",done.await(10,TimeUnit.SECONDS));
                if(failure.get()!=null)throw new AssertionError("Native rename worker failed",failure.get());
                assertEquals(1,wins.get());assertTrue(winner.get()>=0);assertEquals("payload-"+winner.get(),directory.read("winner"));
                for(int index=0;index<count;index++)if(index==winner.get())assertFalse(new File(directory.root,"source-"+index).exists());
                else assertEquals("payload-"+index,directory.read("source-"+index));
            }finally{
                start.countDown();for(Thread worker:workers){worker.interrupt();worker.join(1000);}
            }
        }
    }
}
