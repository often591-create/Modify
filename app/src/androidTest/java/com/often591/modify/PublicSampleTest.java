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
    /** Real downloaded files: whatever the detector offers must really convert, and media must be sniffed correctly. */
    @Test public void everyOfferedConversionWorksOnRealFiles()throws Exception{
        File dir=Files.createTempDirectory(app().getCacheDir().toPath(),"public-samples-").toFile();
        try{
            String[] names={"sample.jpg","sample.png","sample1_small.pdf","sample.csv","sample.json","sample.txt","sample.zip",
                "sample.docx","sample.xlsx","sample.pptx","viper.mp3","viper.ogg","rabbit320.mp4","rabbit320.webm"};
            java.util.Map<String,FileDetector.Kind> expected=new java.util.HashMap<>();
            expected.put("sample.jpg",FileDetector.Kind.IMAGE);expected.put("sample.png",FileDetector.Kind.IMAGE);
            expected.put("sample1_small.pdf",FileDetector.Kind.PDF);expected.put("sample.csv",FileDetector.Kind.CSV);
            expected.put("sample.json",FileDetector.Kind.JSON);expected.put("sample.txt",FileDetector.Kind.TEXT);
            expected.put("sample.zip",FileDetector.Kind.ARCHIVE);expected.put("sample.docx",FileDetector.Kind.DOCX);
            expected.put("sample.xlsx",FileDetector.Kind.XLSX);expected.put("sample.pptx",FileDetector.Kind.PPTX);
            expected.put("viper.mp3",FileDetector.Kind.AUDIO);expected.put("viper.ogg",FileDetector.Kind.AUDIO);
            expected.put("rabbit320.mp4",FileDetector.Kind.VIDEO);expected.put("rabbit320.webm",FileDetector.Kind.VIDEO);
            for(String name:names){
                File source=sample(dir,name);
                byte[] head=new byte[4096];int n;
                try(InputStream in=new FileInputStream(source)){n=in.read(head);}
                FileDetector.Result found=FileDetector.detect(head,Math.min(n,FileDetector.HEAD),null,name);
                assertEquals(name,expected.get(name),found.kind);
                FileDetector.Facts facts=new FileDetector.Facts();
                facts.jsonTable=FileDetector.jsonTable(head,n);
                if(found.kind==FileDetector.Kind.AUDIO||found.kind==FileDetector.Kind.VIDEO){
                    android.media.MediaExtractor ex=new android.media.MediaExtractor();
                    try{ex.setDataSource(source.getAbsolutePath());MediaProbe.fill(ex,facts);}finally{ex.release();}
                }
                java.util.List<ConvertPolicy.Mode> offered=FileDetector.options(new FileDetector.Result[]{found},facts);
                android.util.Log.i("PublicSampleTest",name+" detected "+found.label+" offers "+offered);
                assertFalse(name,offered.isEmpty());
                if(name.equals("viper.mp3")||name.equals("viper.ogg")){
                    assertTrue(name+" "+offered,offered.contains(ConvertPolicy.Mode.AUDIO_WAV));
                    assertTrue(name+" "+offered,offered.contains(ConvertPolicy.Mode.AAC_96)&&offered.contains(ConvertPolicy.Mode.AAC_256));
                }
                if(name.equals("rabbit320.mp4")){
                    assertTrue(offered.toString(),offered.contains(ConvertPolicy.Mode.AUDIO_WAV));
                    assertTrue(offered.toString(),offered.contains(ConvertPolicy.Mode.AUDIO_M4A));
                    assertTrue(offered.toString(),offered.contains(ConvertPolicy.Mode.VIDEO_MP4));
                }
                if(name.equals("rabbit320.webm")){
                    assertFalse(offered.toString(),offered.contains(ConvertPolicy.Mode.VIDEO_MP4));
                    assertFalse(offered.toString(),offered.contains(ConvertPolicy.Mode.AUDIO_M4A));
                }
                for(ConvertPolicy.Mode mode:offered){
                    try{
                        File out;
                        if(mode.media()){
                            // Same call the real engine makes for media: private staging file, no stream path.
                            out=new File(dir,mode.name()+"-"+name+mode.suffix);
                            ExtendedConvert.media(app(),source,out,mode,new AtomicBoolean(),(d,t,st)->{});
                            assertTrue(out.length()>0);
                            android.util.Log.i("PublicSampleTest",name+" -> "+mode.name()+" bytes="+out.length());
                        }else if(mode.folder()){
                            File folder=new File(dir,"extract-"+name);assertTrue(folder.mkdir());
                            assertTrue(ArchiveExtract.extract(app(),source,new ArchiveExtract.FileTarget(folder),new AtomicBoolean(),(d,t,st)->{})>0);
                            continue;
                        }else out=convert(dir,source,mode);
                        if(mode==ConvertPolicy.Mode.DOCX_TEXT||mode==ConvertPolicy.Mode.PPTX_TEXT||mode==ConvertPolicy.Mode.XLSX_CSV){
                            String text=new String(Files.readAllBytes(out.toPath()),"UTF-8");
                            assertTrue(name+" "+mode+" produced no text",text.trim().length()>3);
                            assertFalse(name+" leaked XML markup",text.contains("<w:")||text.contains("<a:")||text.contains("<c r="));
                            android.util.Log.i("PublicSampleTest",name+" -> "+mode.name()+" chars="+text.length());
                        }
                        if(mode==ConvertPolicy.Mode.AUDIO_WAV){
                            byte[] h=new byte[12];
                            try(InputStream in=new FileInputStream(out)){assertEquals(12,in.read(h));}
                            assertEquals("RIFF",new String(h,0,4,"US-ASCII"));assertEquals("WAVE",new String(h,8,4,"US-ASCII"));
                            assertTrue(name+" WAV too short",out.length()>200000);
                        }
                        if(mode.aac()){
                            long src=audioDuration(source.getAbsolutePath()),dst=audioDuration(out.getAbsolutePath());
                            assertTrue(name+" AAC duration "+dst+" vs "+src,src>0&&Math.abs(dst-src)<src/10+100000);
                            assertTrue(name+" AAC size "+out.length(),out.length()>20000);
                        }
                        if(mode==ConvertPolicy.Mode.VIDEO_MP4||mode==ConvertPolicy.Mode.AUDIO_M4A||mode.aac()){
                            android.media.MediaExtractor ex=new android.media.MediaExtractor();
                            try{ex.setDataSource(out.getAbsolutePath());assertTrue(ex.getTrackCount()>0);}finally{ex.release();}
                        }
                    }catch(IOException e){
                        assertTrue(name+" -> "+mode+" offered but failed: "+e,
                            mode==ConvertPolicy.Mode.PDF_PNG||mode==ConvertPolicy.Mode.PDF_JPEG);
                        assertTrue(android.os.Build.VERSION.SDK_INT<35);
                    }
                }
            }
        }finally{clean(dir);}
    }
    @Test public void realZipExtractsExactlyAndRefusesUnsafePaths()throws Exception{
        File dir=Files.createTempDirectory(app().getCacheDir().toPath(),"public-samples-").toFile();
        try{
            File zip=sample(dir,"sample.zip");File out=new File(dir,"out");assertTrue(out.mkdir());
            int count=ArchiveExtract.extract(app(),zip,new ArchiveExtract.FileTarget(out),new AtomicBoolean(),(d,t,s)->{});
            assertTrue(count>0);
            try(ZipFile z=new ZipFile(zip)){
                Enumeration<? extends ZipEntry> entries=z.entries();
                while(entries.hasMoreElements()){
                    ZipEntry e=entries.nextElement();File f=new File(out,e.getName());
                    if(e.isDirectory()){assertTrue(f.isDirectory());continue;}
                    assertTrue(e.getName(),f.isFile());assertEquals(e.getSize(),f.length());
                    java.util.zip.CRC32 crc=new java.util.zip.CRC32();
                    try(InputStream in=new FileInputStream(f)){byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)crc.update(b,0,n);}
                    assertEquals(e.getCrc(),crc.getValue());
                }
            }
            // extracting again into the same folder must refuse to overwrite
            try{ArchiveExtract.extract(app(),zip,new ArchiveExtract.FileTarget(out),new AtomicBoolean(),(d,t,s)->{});fail("overwrote files");}
            catch(IOException expected){}
            File evil=new File(dir,"evil.zip");
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(evil))){
                z.putNextEntry(new ZipEntry("../escape.txt"));z.write(1);z.closeEntry();
            }
            File out2=new File(dir,"out2");assertTrue(out2.mkdir());
            try{ArchiveExtract.extract(app(),evil,new ArchiveExtract.FileTarget(out2),new AtomicBoolean(),(d,t,s)->{});fail("path escape accepted");}
            catch(IOException expected){}
            assertFalse(new File(dir,"escape.txt").exists());
            assertEquals("sample",ArchiveExtract.folderName("sample.zip"));
            assertEquals("解压结果",ArchiveExtract.folderName(".."));
        }finally{clean(dir);}
    }
    private static long audioDuration(String path)throws IOException{
        android.media.MediaExtractor ex=new android.media.MediaExtractor();
        try{
            ex.setDataSource(path);
            for(int i=0;i<ex.getTrackCount();i++){
                android.media.MediaFormat f=ex.getTrackFormat(i);
                String mime=f.getString(android.media.MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("audio/")&&f.containsKey(android.media.MediaFormat.KEY_DURATION))
                    return f.getLong(android.media.MediaFormat.KEY_DURATION);
            }
            return 0;
        }finally{ex.release();}
    }
}
