package com.often591.modify;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class PublicSampleTest {
    private Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private File sample(File dir,String name)throws IOException{
        File f=new File(dir,name);
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("public-samples/"+name);
            OutputStream out=new FileOutputStream(f)){
            byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);
        }return f;
    }
    private File convert(File dir,File source,ConvertPolicy.Mode mode)throws IOException{
        File result=new File(dir,mode.name()+mode.suffix);
        try(OutputStream out=new FileOutputStream(result)){
            ConvertEngine.convertLocalForTest(app(),Collections.singletonList(source),out,mode,new AtomicBoolean(),(d,t,s)->{});
        }
        assertTrue(result.length()>0);
        android.util.Log.i("PublicSampleTest",source.getName()+" -> "+mode.name()+" bytes="+result.length());
        return result;
    }
    private void clean(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)clean(c);f.delete();}
    @Test public void publicImagesAndPdf()throws Exception{
        File dir=Files.createTempDirectory(app().getCacheDir().toPath(),"public-samples-").toFile();
        try{
            for(String name:new String[]{"sample.jpg","sample.png"}){
                File source=sample(dir,name);
                for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.PNG,ConvertPolicy.Mode.JPEG,ConvertPolicy.Mode.WEBP}){
                    Bitmap b=BitmapFactory.decodeFile(convert(dir,source,mode).getAbsolutePath());assertNotNull(b);b.recycle();
                }
            }
            File pdf=sample(dir,"sample1_small.pdf");
            for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.PDF_PNG,ConvertPolicy.Mode.PDF_JPEG}){
                File converted;
                try{converted=convert(dir,pdf,mode);}
                catch(IOException unsupported){
                    // The platform PDF renderer before Android 15 cannot open this real-world sample
                    // (API 26, 31 and 34 fail; API 35 passes). It must say so in plain words, never crash.
                    assertTrue("Android 15+ must convert the public PDF: "+unsupported,android.os.Build.VERSION.SDK_INT<35);
                    assertTrue(String.valueOf(unsupported.getMessage()),String.valueOf(unsupported.getMessage()).contains("无法读取此 PDF"));
                    android.util.Log.i("PublicSampleTest","PDF sample rejected cleanly on API "+android.os.Build.VERSION.SDK_INT);
                    continue;
                }
                try(ZipFile zip=new ZipFile(converted)){
                    assertTrue(zip.size()>0);
                    Enumeration<? extends ZipEntry> entries=zip.entries();
                    while(entries.hasMoreElements())try(InputStream in=zip.getInputStream(entries.nextElement())){
                        Bitmap b=BitmapFactory.decodeStream(in);assertNotNull(b);b.recycle();
                    }
                }
            }
        }finally{clean(dir);}
    }
    @Test public void publicTextCsvAndZip()throws Exception{
        File dir=Files.createTempDirectory(app().getCacheDir().toPath(),"public-samples-").toFile();
        try{
            File csv=sample(dir,"sample.csv");
            File json=convert(dir,csv,ConvertPolicy.Mode.CSV_JSON);
            File back=convert(dir,json,ConvertPolicy.Mode.JSON_CSV);
            assertEquals(TextConvert.csv(TextConvert.read(csv)),TextConvert.csv(TextConvert.read(back)));
            File txt=sample(dir,"sample.txt");
            assertEquals(TextConvert.read(txt),TextConvert.read(convert(dir,txt,ConvertPolicy.Mode.TEXT_UTF16)));
            File source=sample(dir,"sample.zip");
            File packed=convert(dir,source,ConvertPolicy.Mode.ARCHIVE_ZIP);
            try(ZipFile a=new ZipFile(source);ZipFile b=new ZipFile(packed)){
                assertEquals(a.size(),b.size());
                Enumeration<? extends ZipEntry> entries=a.entries();
                while(entries.hasMoreElements()){
                    ZipEntry entry=entries.nextElement(),other=b.getEntry(entry.getName());
                    assertNotNull(other);assertEquals(entry.getSize(),other.getSize());assertEquals(entry.getCrc(),other.getCrc());
                }
            }
        }finally{clean(dir);}
    }
    @Test public void unsupportedOfficeMustNotPretendToConvert()throws Exception{
        File dir=Files.createTempDirectory(app().getCacheDir().toPath(),"public-samples-").toFile();
        try{
            for(String name:new String[]{"sample.docx","sample.xlsx","sample.pptx"}){
                try{convert(dir,sample(dir,name),ConvertPolicy.Mode.PNG);fail("unsupported Office accepted");}
                catch(IOException expected){assertNotNull(expected.getMessage());}
            }
        }finally{clean(dir);}
    }
}
