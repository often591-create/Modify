package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class LogLookupTest {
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
