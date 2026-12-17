package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class LogLookupTest {
    @Test public void splitCodePointDoesNotInventAReplacementCharacter()throws Exception{
        String raw=String.join("",Collections.nCopies(16382,"x"))+"a異常";
        byte[] bytes=raw.getBytes(StandardCharsets.UTF_8);
        assertEquals(0,LogLookup.scan(new ByteArrayInputStream(bytes),"a\ufffd").count);
        assertEquals(1,LogLookup.scan(new ByteArrayInputStream(bytes),"a異常").count);
        LogLookup.Filter filter=new LogLookup.Filter("xxx",false,"異常","a\ufffd");
        assertEquals(1,LogLookup.verifiedScan(new ByteArrayInputStream(bytes),filter,null).count);
    }
    @Test public void filtersCheckWholeLineAcrossDistantChunksAndLastLineWithoutNewline()throws Exception{
        String block=String.join("",Collections.nCopies(33000,"x"));
        String report="ANR"+block+"app.demo"+block+"skip\n"+
            "app.demo"+block+"anr\nANR\napp.demo\n"+
            "skip"+block+"app.demo ANR\nANR"+block+"APP.DEMO";
        LogLookup.Filter filter=new LogLookup.Filter("anr",false,"app.demo","SKIP");
        LogLookup result=LogLookup.verifiedScan(new ByteArrayInputStream(report.getBytes(StandardCharsets.UTF_8)),filter,null);
        assertEquals(Arrays.asList(2L,6L),result.lines);
        assertTrue(new LogLookup.Filter("ANR in ",false,"demo.app","Demo").contradictory());
        assertFalse(new LogLookup.Filter("ANR",true,"demo.app","Demo").contradictory());
    }
    @Test public void filteredCheckpointsAndTailAgreeWithOriginalFile()throws Exception{
        File file=File.createTempFile("filters-",".txt");
        try{
            try(BufferedWriter out=new BufferedWriter(new FileWriter(file))){
                for(int i=0;i<255;i++)out.write("err A skip\nerr B\nerr A "+i+"\nERR A\n");
            }
            try(FileInputStream in=new FileInputStream(file);RandomAccessFile f=new RandomAccessFile(file,"r")){
                LogLookup.Filter filter=new LogLookup.Filter("err",true,"A","skip");
                LogLookup result=LogLookup.verifiedScan(in,filter,null);
                assertEquals(255,result.count);assertEquals(1019,result.number(0,true));
                LogLookup page=result.page(in,137);
                assertEquals(551,page.number(0,false));
                assertTrue(new LogExcerpt(f,page,0,false,0).text.contains("err A 137"));
                assertEquals(947,page.number(99,false));
            }
        }finally{file.delete();}
    }
    @Test public void fullScanRejectsChangedReportWithSameLengthAndCount()throws Exception{
        byte[] data="ANR in demo.app".getBytes(StandardCharsets.UTF_8);
        byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(data);
        assertEquals(1,LogLookup.verifiedScan(new ByteArrayInputStream(data),"ANR",true,hash).count);
        data[data.length-1]='z';
        assertThrows(IOException.class,()->LogLookup.verifiedScan(new ByteArrayInputStream(data),"ANR",true,hash));
    }
    @Test public void readsActualHitAfterLongMalformedMultibytePrefix()throws Exception{
        File file=File.createTempFile("lookup-",".txt");
        try{
            long expected;
            try(FileOutputStream out=new FileOutputStream(file)){
                out.write("prior\n".getBytes(StandardCharsets.UTF_8));
                for(int i=0;i<18000;i++)out.write("異💡".getBytes(StandardCharsets.UTF_8));
                out.write(new byte[]{(byte)0xe1,(byte)0x80});
                out.write("İİİ".getBytes(StandardCharsets.UTF_8));
                expected=out.getChannel().position();
                out.write("AnR 異常\u202e\nnext\nlast\nhidden\n".getBytes(StandardCharsets.UTF_8));
            }
            try(FileInputStream in=new FileInputStream(file);RandomAccessFile f=new RandomAccessFile(file,"rw")){
                LogLookup result=LogLookup.scan(in,"anr 異常");
                LogExcerpt context=new LogExcerpt(f,result,0,false,2);
                assertEquals(expected,context.byteOffset);
                assertEquals("AnR 異常",context.text.substring(context.from,context.to));
                assertTrue(context.text.contains("▶ 2  …"));
                assertTrue(context.text.contains("  4  last"));
                assertFalse(context.text.contains("hidden"));
                assertFalse(context.text.contains("\u202e"));
                f.seek(expected);f.writeByte('Z');
                assertThrows(IOException.class,()->new LogExcerpt(f,result,0,false,2));
            }
        }finally{file.delete();}
    }
    @Test public void focusSurvivesHeadTailAndArbitraryPages()throws Exception{
        File file=File.createTempFile("lookup-",".txt");
        try{
            StringBuilder data=new StringBuilder();
            for(int i=1;i<=251;i++)data.append("🙂 ").append(i).append(" aBc\r\n");
            java.nio.file.Files.write(file.toPath(),data.toString().getBytes(StandardCharsets.UTF_8));
            try(FileInputStream in=new FileInputStream(file);RandomAccessFile f=new RandomAccessFile(file,"r")){
                LogLookup index=LogLookup.scan(in,"ABC");
                assertEquals("ABC",index.term());
                LogExcerpt head=new LogExcerpt(f,index,0,false,0);
                assertEquals("▶ 1  🙂 1 aBc \n",head.text);
                LogExcerpt tail=new LogExcerpt(f,index,1,true,2);
                assertTrue(tail.text.contains("▶ 250  🙂 250 aBc"));
                LogLookup page=index.page(in,143);
                LogExcerpt context=new LogExcerpt(f,page,3,false,10);
                assertTrue(context.text.startsWith("  137  "));
                assertTrue(context.text.contains("▶ 147  🙂 147 aBc"));
                assertTrue(context.text.contains("  157  "));
                assertEquals("aBc",context.text.substring(context.from,context.to));
            }
        }finally{file.delete();}
    }
    @Test public void sparseIndexSurvivesCompactionAndCrLf()throws Exception{
        File file=File.createTempFile("lookup-",".txt");
        try{
            try(BufferedWriter out=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file),StandardCharsets.UTF_8))){
                for(int i=0;i<410025;i++)out.write("xx\r\n異常 XX "+i+"\n");
            }
            try(FileInputStream in=new FileInputStream(file)){
                LogLookup matches=LogLookup.scan(in,"XX",true);
                assertEquals(410025,matches.count);
                for(int first:new int[]{0,101,204800,409599,410024}){
                    LogLookup page=matches.page(in,first);
                    assertEquals(Math.min(100,410025-first),page.count);
                    for(int i=0;i<page.count;i++){
                        assertEquals(2L*(first+i+1),page.number(i,false));
                        assertEquals("異常 XX "+(first+i),page.snippet(i,false));
                    }
                }
                assertThrows(IllegalArgumentException.class,()->matches.page(in,matches.count));
            }
        }finally{file.delete();}
    }
    @Test public void offsetsRemainByteBasedAcrossBlocks()throws Exception{
        String prefix=String.join("",Collections.nCopies(65533,"x"))+"\n";
        String report=prefix+"異常 ERROR\nError";
        LogLookup result=LogLookup.scan(new ByteArrayInputStream(report.getBytes(StandardCharsets.UTF_8)),"error");
        assertEquals(1,result.continued);assertEquals(2,result.count);
        assertEquals(Arrays.asList(2L,3L),result.lines);
        assertEquals(Arrays.asList(65534L,65547L),result.offsets);
    }
    @Test public void hugeLinesIncludeSplitUtf8AndCountOnlyOnce()throws Exception{
        String prefix=String.join("",Collections.nCopies(16383,"x"));
        String report=prefix+"異常 ERROR"+prefix+"異常 error\n"+prefix+prefix+prefix+"異常 Error";
        LogLookup result=LogLookup.scan(new ByteArrayInputStream(report.getBytes(StandardCharsets.UTF_8)),"異常 error");
        assertEquals(2,result.count);
        assertEquals(Arrays.asList(1L,2L),result.lines);
        assertTrue(result.excerpts.get(1).contains("異常 Error"));
    }
    @Test public void limitAndCancel()throws Exception{
        String report=String.join("",Collections.nCopies(300,"abc\n"));
        LogLookup result=LogLookup.scan(new ByteArrayInputStream(report.getBytes(StandardCharsets.UTF_8)),"BC");
        assertEquals(300,result.count);assertEquals(100,result.offsets.size());
        assertEquals(300,result.number(0,true));assertEquals(201,result.number(99,true));
        assertEquals(1196,result.offset(0,true));assertEquals(0,result.offset(0,false));
        Thread.currentThread().interrupt();
        try{assertThrows(InterruptedIOException.class,()->LogLookup.scan(new ByteArrayInputStream(new byte[0]),"bc"));}
        finally{Thread.interrupted();}
    }
}
