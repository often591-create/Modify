package com.often591.modify;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class ExtendedConvertDeviceTest {
    private static Context app(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private static File root()throws IOException{
        File f=new File(app().getCacheDir(),"convert-extra-"+System.nanoTime());if(!f.mkdir())throw new IOException("mkdir");return f;
    }
    private static void delete(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)delete(c);f.delete();}
    private static File write(File dir,String name,byte[] bytes)throws IOException{
        File f=new File(dir,name);try(OutputStream out=new FileOutputStream(f)){out.write(bytes);}return f;
    }
    private static File convert(File root,ConvertPolicy.Mode mode,File... sources)throws IOException{
        File output=new File(root,mode.name()+mode.suffix);
        try(OutputStream out=new FileOutputStream(output)){
            ConvertEngine.convertLocalForTest(app(),Arrays.asList(sources),out,mode,new AtomicBoolean(),(d,t,s)->{});
        }return output;
    }
    private static byte[] read(File f)throws IOException{return java.nio.file.Files.readAllBytes(f.toPath());}
    @Test public void csvJsonAndTextEncodingRoundTrip()throws Exception{
        File dir=root();
        try{
            String csv="\"name\",\"001\"\r\n\"甲,乙\",\"a\"\"b\"\r\n\"new\nline\",\"\"\r\n";
            File input=write(dir,"input.csv",csv.getBytes(StandardCharsets.UTF_8));
            String table = new String(read(convert(dir,ConvertPolicy.Mode.CSV_HTML,input)), StandardCharsets.UTF_8);
            assertTrue(table.contains("<td>001</td>"));
            assertTrue(table.contains("<td>甲,乙</td>"));
            File json=convert(dir,ConvertPolicy.Mode.CSV_JSON,input);
            assertEquals("[[\"name\",\"001\"],[\"甲,乙\",\"a\\\"b\"],[\"new\\nline\",\"\"]]",new String(read(json),StandardCharsets.UTF_8));
            File result=convert(dir,ConvertPolicy.Mode.JSON_CSV,json);
            assertEquals(csv,new String(read(result),StandardCharsets.UTF_8));
            File source=write(dir,"input.txt","你好 <script>&".getBytes(StandardCharsets.UTF_8));
            File utf16=convert(dir,ConvertPolicy.Mode.TEXT_UTF16,source);
            assertEquals((byte)255,read(utf16)[0]);assertEquals((byte)254,read(utf16)[1]);
            assertArrayEquals(read(source),read(convert(dir,ConvertPolicy.Mode.TEXT_UTF8,utf16)));
            assertTrue(new String(read(convert(dir,ConvertPolicy.Mode.TEXT_HTML,source)),StandardCharsets.UTF_8).contains("&lt;script&gt;&amp;"));
            File invalid=write(dir,"bad.json","[[1]]".getBytes(StandardCharsets.UTF_8));
            try{convert(dir,ConvertPolicy.Mode.JSON_CSV,invalid);fail("numeric cells must not silently become strings");}catch(IOException expected){}
            // v1.0.3: detection runs the same parser, so these are never listed as JSON → CSV.
            assertTrue(ExtendedConvert.convertsToCsv("[[\"a\",\"b\"],[\"c\",\"d\"]]"));
            assertFalse(ExtendedConvert.convertsToCsv("[[\"name\",\"age\"],[\"bob\",3]]"));
            assertFalse(ExtendedConvert.convertsToCsv("[[\"a\"],[]]"));
            assertFalse(ExtendedConvert.convertsToCsv("[[\"a\"]] extra"));
        }finally{delete(dir);}
    }
    @Test public void officeFilesConvertToTextAndCsvThroughTheEngine()throws Exception{
        File dir=root();
        try{
            File docx=new File(dir,"a.docx");
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(docx))){
                z.putNextEntry(new ZipEntry("word/document.xml"));
                z.write("<w:document><w:body><w:p><w:r><w:t>你好</w:t></w:r></w:p><w:p><w:r><w:t>world &amp; co</w:t></w:r></w:p></w:body></w:document>".getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
            assertEquals("你好\nworld & co\n",new String(read(convert(dir,ConvertPolicy.Mode.DOCX_TEXT,docx)),StandardCharsets.UTF_8));
            File xlsx=new File(dir,"a.xlsx");
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(xlsx))){
                z.putNextEntry(new ZipEntry("xl/sharedStrings.xml"));z.write("<sst><si><t>x,y</t></si></sst>".getBytes(StandardCharsets.UTF_8));z.closeEntry();
                z.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
                z.write("<worksheet><sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\"><v>2</v></c></row></sheetData></worksheet>".getBytes(StandardCharsets.UTF_8));z.closeEntry();
            }
            byte[] csv=read(convert(dir,ConvertPolicy.Mode.XLSX_CSV,xlsx));
            assertEquals("\ufeff\"x,y\",2\r\n",new String(csv,StandardCharsets.UTF_8));
            File fake=write(dir,"b.docx","not a zip".getBytes(StandardCharsets.UTF_8));
            try{convert(dir,ConvertPolicy.Mode.DOCX_TEXT,fake);fail("non-zip must be rejected");}catch(IOException expected){}
        }finally{delete(dir);}
    }
    @Test public void arbitraryFilesCanBePackedAndRepacked()throws Exception{
        File dir=root();
        try{
            byte[] a={1,2,3,4},b="第二个文件".getBytes(StandardCharsets.UTF_8);
            File x=write(dir,"x.bin",a),y=write(dir,"y.txt",b);
            File zip=convert(dir,ConvertPolicy.Mode.FILE_ZIP,x,y);
            try(ZipFile z=new ZipFile(zip)){assertEquals(2,z.size());assertNotNull(z.getEntry("file-1"));assertNotNull(z.getEntry("file-2"));}
            File repacked=convert(dir,ConvertPolicy.Mode.ARCHIVE_ZIP,zip);
            try(ZipFile z=new ZipFile(repacked)){
                assertEquals(2,z.size());
                try(InputStream in=z.getInputStream(z.getEntry("file-1"))){assertArrayEquals(a,bytes(in));}
                try(InputStream in=z.getInputStream(z.getEntry("file-2"))){assertArrayEquals(b,bytes(in));}
            }
            File gzip=convert(dir,ConvertPolicy.Mode.FILE_GZIP,x);
            try(InputStream in=new GZIPInputStream(new FileInputStream(gzip))){assertArrayEquals(a,bytes(in));}
        }finally{delete(dir);}
    }
    @Test public void bmpAndIcoHaveValidHeadersAndReadablePixels()throws Exception{
        File dir=root();
        try{
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(3,2,android.graphics.Bitmap.Config.ARGB_8888);
            image.eraseColor(android.graphics.Color.RED);
            File input=new File(dir,"source.png");
            try(OutputStream out=new FileOutputStream(input)){assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));}
            finally{image.recycle();}
            byte[] bmp=read(convert(dir,ConvertPolicy.Mode.BMP,input));
            assertEquals(78,bmp.length);assertEquals('B',bmp[0]);assertEquals('M',bmp[1]);
            assertEquals(54,bmp[10]);assertEquals(3,bmp[18]);assertEquals(2,bmp[22]);assertEquals(24,bmp[28]);
            assertEquals(0,bmp[54]);assertEquals(0,bmp[55]);assertEquals(255,bmp[56]&255);
            android.graphics.Bitmap decoded=android.graphics.BitmapFactory.decodeByteArray(bmp,0,bmp.length);
            assertNotNull(decoded);assertEquals(android.graphics.Color.RED,decoded.getPixel(0,0));decoded.recycle();
            byte[] ico=read(convert(dir,ConvertPolicy.Mode.ICO,input));
            assertEquals(1,ico[2]);assertEquals(1,ico[4]);assertEquals(3,ico[6]);assertEquals(2,ico[7]);assertEquals(22,ico[18]);
            decoded=android.graphics.BitmapFactory.decodeByteArray(ico,22,ico.length-22);
            assertNotNull(decoded);assertEquals(android.graphics.Color.RED,decoded.getPixel(0,0));decoded.recycle();
        }finally{delete(dir);}
    }
    private static byte[] bytes(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[1024];
        for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);return out.toByteArray();
    }
    private static void little(DataOutputStream out,int value,int count)throws IOException{for(int i=0;i<count;i++)out.write(value>>(8*i));}
    @Test public void pcmWavProducesReadableWavWithCorrectSamples()throws Exception{
        File dir=root();
        try{
            File source=new File(dir,"sample.wav");
            byte[] pcm=new byte[1600];
            for(int i=0;i<pcm.length;i+=2){short v=(short)(Math.sin(i/20.0)*3000);pcm[i]=(byte)v;pcm[i+1]=(byte)(v>>8);}
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(source))){
                out.writeBytes("RIFF");little(out,36+pcm.length,4);out.writeBytes("WAVEfmt ");
                little(out,16,4);little(out,1,2);little(out,1,2);little(out,8000,4);little(out,16000,4);
                little(out,2,2);little(out,16,2);out.writeBytes("data");little(out,pcm.length,4);out.write(pcm);
            }
            File result=new File(dir,"out.wav");
            ExtendedConvert.media(app(),source,result,ConvertPolicy.Mode.AUDIO_WAV,new AtomicBoolean(),(d,t,s)->{});
            byte[] encoded=read(result);assertEquals(44+pcm.length,encoded.length);
            assertEquals("RIFF",new String(encoded,0,4,StandardCharsets.US_ASCII));
            assertEquals("WAVE",new String(encoded,8,4,StandardCharsets.US_ASCII));
            assertArrayEquals(pcm,Arrays.copyOfRange(encoded,44,encoded.length));
        }finally{delete(dir);}
    }
    /** 5.1 at 96 kHz (WAVE_FORMAT_EXTENSIBLE): WAV folds to stereo; AAC reduces to 48 kHz instead of refusing. */
    @Test public void surroundHighRateAudioFoldsToStereoAndEncodesAac()throws Exception{
        File dir=root();
        try{
            File source=new File(dir,"surround.wav");
            int channels=6,rate=96000,frames=96000;
            byte[] pcm=new byte[frames*channels*2];
            for(int f=0;f<frames;f++){short v=(short)(Math.sin(f*2*Math.PI*440/rate)*8000);pcm[f*12]=(byte)v;pcm[f*12+1]=(byte)(v>>8);}
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(source))){
                out.writeBytes("RIFF");little(out,60+pcm.length,4);out.writeBytes("WAVEfmt ");
                little(out,40,4);little(out,0xFFFE,2);little(out,channels,2);little(out,rate,4);little(out,rate*channels*2,4);
                little(out,channels*2,2);little(out,16,2);little(out,22,2);little(out,16,2);little(out,0x3F,4);
                out.write(new byte[]{1,0,0,0,0,0,0x10,0,(byte)0x80,0,0,(byte)0xAA,0,0x38,(byte)0x9B,0x71});
                out.writeBytes("data");little(out,pcm.length,4);out.write(pcm);
            }
            File wav=new File(dir,"stereo.wav");
            ExtendedConvert.media(app(),source,wav,ConvertPolicy.Mode.AUDIO_WAV,new AtomicBoolean(),(d,t,s)->{});
            byte[] encoded=read(wav);
            assertEquals("WAV output must be stereo",2,(encoded[22]&255)|(encoded[23]&255)<<8);
            assertEquals(rate,(encoded[24]&255)|(encoded[25]&255)<<8|(encoded[26]&255)<<16|(encoded[27]&255)<<24);
            assertEquals(44+frames*4,encoded.length);
            long leftEnergy=0,rightEnergy=0;
            for(int f=0;f<frames;f++){
                short l=(short)((encoded[44+f*4]&255)|(encoded[45+f*4]<<8)),r=(short)((encoded[46+f*4]&255)|(encoded[47+f*4]<<8));
                leftEnergy+=Math.abs(l);rightEnergy+=Math.abs(r);
            }
            assertTrue("Front-left signal lost",leftEnergy>0);assertEquals("Front-left leaked to the right",0,rightEnergy);

            File m4a=new File(dir,"out.m4a");
            ExtendedConvert.media(app(),source,m4a,ConvertPolicy.Mode.AAC_128,new AtomicBoolean(),(d,t,s)->{});
            android.media.MediaExtractor extractor=new android.media.MediaExtractor();
            try{
                extractor.setDataSource(m4a.getAbsolutePath());
                assertEquals(1,extractor.getTrackCount());
                android.media.MediaFormat f=extractor.getTrackFormat(0);
                assertEquals("audio/mp4a-latm",f.getString(android.media.MediaFormat.KEY_MIME));
                assertEquals(48000,f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE));
                assertEquals(2,f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT));
                if(f.containsKey(android.media.MediaFormat.KEY_DURATION)){
                    long duration=f.getLong(android.media.MediaFormat.KEY_DURATION);
                    assertTrue("AAC duration "+duration,Math.abs(duration-1_000_000L)<100_000L);
                }
            }finally{extractor.release();}
        }finally{delete(dir);}
    }
}
