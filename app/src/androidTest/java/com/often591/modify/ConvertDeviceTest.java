package com.often591.modify;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real offline conversions on Android API 26/35; no Shizuku or network. */
@RunWith(AndroidJUnit4.class)
public final class ConvertDeviceTest {
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private static File directory()throws IOException{
        File dir=new File(app().getCacheDir(),"convert-device-tests-"+System.nanoTime());
        if(!dir.mkdir())throw new IOException("测试目录建立失败");
        return dir;
    }
    private static void clean(File file){
        File[] children=file.listFiles();if(children!=null)for(File child:children)clean(child);file.delete();
    }
    private static File image(File directory,String name,int color)throws IOException{
        File f=new File(directory,name);
        Bitmap b=Bitmap.createBitmap(80,60,Bitmap.Config.ARGB_8888);
        try(OutputStream out=new FileOutputStream(f)){
            b.eraseColor(color);assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));
        }finally{b.recycle();}
        return f;
    }
    private static File convert(File directory,String name,List<File> sources,ConvertPolicy.Mode mode)throws IOException{
        File target=new File(directory,name);
        try(OutputStream out=new FileOutputStream(target)){
            ConvertEngine.convertLocalForTest(app(),sources,out,mode,new AtomicBoolean(),
                (done,total,step)->assertTrue(done<=total));
        }
        assertTrue(target.length()>0);return target;
    }
    @Test public void imageFormatConversionsRemainReadable()throws Exception{
        File dir=directory();
        try{
            File source=image(dir,"source.png",Color.rgb(36,128,201));
            for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{
                ConvertPolicy.Mode.PNG,ConvertPolicy.Mode.JPEG,ConvertPolicy.Mode.WEBP}){
                File target=convert(dir,mode.name(),Collections.singletonList(source),mode);
                Bitmap bitmap=BitmapFactory.decodeFile(target.getAbsolutePath());
                assertNotNull(mode.name(),bitmap);
                assertEquals(80,bitmap.getWidth());assertEquals(60,bitmap.getHeight());
                bitmap.recycle();
            }
        }finally{clean(dir);}
    }
    @Test public void multipleImagesBecomePdfAndPdfPagesBecomeImages()throws Exception{
        File dir=directory();
        try{
            File a=image(dir,"a.png",Color.RED),b=image(dir,"b.png",Color.BLUE);
            File pdf=convert(dir,"combined.pdf",Arrays.asList(a,b),ConvertPolicy.Mode.IMAGE_PDF);
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer reader=new PdfRenderer(fd)){assertEquals(2,reader.getPageCount());}
            for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.PDF_PNG,ConvertPolicy.Mode.PDF_JPEG}){
                File zip=convert(dir,mode.name()+".zip",Collections.singletonList(pdf),mode);
                try(ZipFile reader=new ZipFile(zip)){
                    assertEquals(2,reader.size());
                    for(int page=1;page<=2;page++){
                        String extension=mode==ConvertPolicy.Mode.PDF_PNG?".png":".jpg";
                        ZipEntry entry=reader.getEntry(String.format(Locale.ROOT,"page-%03d%s",page,extension));
                        assertNotNull(entry);
                        try(InputStream input=reader.getInputStream(entry)){
                            Bitmap bitmap=BitmapFactory.decodeStream(input);
                            assertNotNull(bitmap);assertTrue(bitmap.getWidth()>0);bitmap.recycle();
                        }
                    }
                }
            }
        }finally{clean(dir);}
    }
    @Test public void unsupportedInputsAreRejectedBeforeConversion()throws Exception{
        File dir=directory();
        try{
            File bad=new File(dir,"not-a-file.bin");
            try(OutputStream out=new FileOutputStream(bad)){out.write(new byte[]{1,2,3,4,5});}
            for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.PNG,ConvertPolicy.Mode.PDF_PNG}){
                try{convert(dir,"failed-"+mode,Collections.singletonList(bad),mode);fail("Invalid input accepted");}
                catch(IOException expected){assertNotNull(expected.getMessage());}
            }
        }finally{clean(dir);}
    }
    @Test public void selectedDocumentIsReadBackAndCorruptionIsRejected()throws Exception{
        AtomicBoolean written=new AtomicBoolean();
        ConvertPolicy.Report stats=ConvertEngine.run(app(),Collections.singletonList(ConvertOutputProvider.INPUT),ConvertOutputProvider.GOOD,
                ConvertPolicy.Mode.TEXT_UTF8,new AtomicBoolean(),(d,t,step)->{},written);
        assertTrue(written.get());
        assertEquals(ConvertOutputProvider.SOURCE.length,stats.inputBytes);
        assertEquals(ConvertOutputProvider.SOURCE.length,stats.outputBytes);
        assertEquals(1,stats.items);
        try(InputStream in=app().getContentResolver().openInputStream(ConvertOutputProvider.GOOD)){
            assertNotNull(in);ByteArrayOutputStream result=new ByteArrayOutputStream();
            byte[] buffer=new byte[128];for(int count;(count=in.read(buffer))!=-1;)result.write(buffer,0,count);
            assertArrayEquals(ConvertOutputProvider.SOURCE,result.toByteArray());
        }
        written.set(false);
        try{
            ConvertEngine.run(app(),Collections.singletonList(ConvertOutputProvider.INPUT),ConvertOutputProvider.BAD,
                    ConvertPolicy.Mode.TEXT_UTF8,new AtomicBoolean(),(d,t,step)->{},written);
            fail("Corrupted provider output was reported successful");
        }catch(IOException expected){assertTrue(expected.toString(),expected.getMessage().contains("SHA-256"));}
        assertTrue("Unsafe result must be disclosed after writing",written.get());
    }
}

