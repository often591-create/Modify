package com.often591.modify;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public class ReportLineMapTest {
    @Rule public TemporaryFolder dir=new TemporaryFolder();
    private ReportLineMap map(byte[] bytes)throws IOException{
        ReportLineMap m=new ReportLineMap(bytes.length);
        for(int i=0;i<bytes.length;i+=17391){
            byte[] block=Arrays.copyOfRange(bytes,i,Math.min(bytes.length,i+17391));
            m.append(block,block.length);
        }
        return m;
    }
    @Test public void blockBoundaryLongLinesAndEmptyLines()throws Exception{
        byte[] raw=new byte[65536*5+7];
        Arrays.fill(raw,(byte)'x');
        raw[0]='\n';raw[65535]='\n';raw[65536]='\n';raw[raw.length-2]='\n';
        ReportLineMap m=map(raw);
        assertEquals(5,m.lines());
        File path=dir.newFile();Files.write(path.toPath(),raw);
        try(RandomAccessFile f=new RandomAccessFile(path,"rw")){
            long[] expected={0,1,65536,65537,raw.length-1};
            for(int i=0;i<expected.length;i++){
                long offset=m.offset(f,i+1);
                assertEquals(expected[i],offset);
                LogExcerpt x=new LogExcerpt(f,i+1,offset,2);
                assertEquals("▶ "+(i+1)+"  ",x.text.substring(x.from,x.to));
            }
            assertThrows(IOException.class,()->m.offset(f,0));
            assertThrows(IOException.class,()->m.offset(f,6));
            f.setLength(0);assertThrows(IOException.class,()->m.offset(f,1));
        }
    }
    @Test public void noPhantomLineAtEofAndNoPartialIndex()throws Exception{
        byte[] raw="異常\r\n\n🙂\n".getBytes(StandardCharsets.UTF_8);
        ReportLineMap m=map(raw);
        assertEquals(3,m.lines());
        File path=dir.newFile();Files.write(path.toPath(),raw);
        try(RandomAccessFile f=new RandomAccessFile(path,"r")){
            assertEquals(9,m.offset(f,3));
            assertEquals("▶ 3  🙂\n",new LogExcerpt(f,3,9,0).text);
            ReportLineMap partial=new ReportLineMap(raw.length);partial.append(raw,2);
            assertEquals(0,partial.lines());
            assertThrows(IOException.class,()->partial.offset(f,1));
        }
        assertEquals(1,map(new byte[]{10}).lines());
    }
    @Test public void denseLineNumbersNeedOnlyBoundedCounters()throws Exception{
        byte[] bytes=new byte[2_000_000];Arrays.fill(bytes,(byte)10);
        ReportLineMap m=map(bytes);
        File path=dir.newFile();Files.write(path.toPath(),bytes);
        try(RandomAccessFile f=new RandomAccessFile(path,"r")){
            for(int i=1;i<=bytes.length;i+=7919)assertEquals(i-1,m.offset(f,i));
            assertEquals(bytes.length-1,m.offset(f,bytes.length));
        }
    }
}
