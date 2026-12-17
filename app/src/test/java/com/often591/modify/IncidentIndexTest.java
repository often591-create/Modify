package com.often591.modify;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static java.nio.charset.StandardCharsets.UTF_8;
public class IncidentIndexTest {
    @Test public void separatesFramesResetsAtSectionAndPreservesOffsets()throws Exception{
        String prefix="異常\n",log="12-17 12:00:00 42 43 E AndroidRuntime: ";
        String header="------ SYSTEM LOG ------\n";
        String crash=log+"FATAL EXCEPTION: main\n"+log+"Process: own.pkg, PID: 42\n"+log+"java.lang.IllegalStateException: x\n";
        String first=crash+log+"at own.pkg.A.start(File.java:12)\n";
        IncidentIndex index=scan(prefix+header+first+first+crash+log+"at own.pkg.B.start(File.java:18)\n"+
            "DUMP OF SERVICE battery:\n"+log+"Caused by: java.lang.NullPointerException: x\n");
        assertEquals(2,index.sections.size());assertEquals(prefix.getBytes(UTF_8).length,index.sections.get(0).offset);
        assertEquals(3,index.sections.get(0).markers);assertEquals(0,index.sections.get(1).markers);
        assertEquals(2,index.filter(-1,"system A.start",false).size());
        assertEquals(2,IncidentIndex.groups(index.events).size());
        assertEquals(2,IncidentIndex.groups(index.events).get(0).size());
        assertEquals("java.lang.IllegalStateException",index.events.getLast().exception);
    }
    @Test public void groupsRespectDatesAndUntimedEvents()throws Exception{
        IncidentIndex index=scan("2026-12-17T09:55:00 ANR in example.app\n12-17 10:00:00 Fatal signal 6\nInput dispatching timed out\n");
        List<IncidentIndex.Event> stalls=index.filter(-3,"",true);
        assertEquals(2,stalls.size());
        assertEquals("",IncidentIndex.hour(stalls.get(0)));
        assertEquals("2026-12-17 09:00",IncidentIndex.hour(stalls.get(1)));
        assertEquals("12-17 10:00",IncidentIndex.hour(index.filter(-2,"",false).get(0)));
        assertTrue(index.filter(-4,"",false).isEmpty());
        assertTrue(index.filter(-2,"example",false).isEmpty());
    }
    private IncidentIndex scan(String s)throws IOException{
        byte[] raw=s.getBytes(UTF_8);
        return IncidentIndex.scan(new ByteArrayInputStream(raw),raw.length,n->{});
    }
    @Test public void associatesOnlyMatchingPidAndReadsCause()throws Exception{
        String stamp="12-17 12:00:15.234 ";
        String log=stamp+"42 43 E AndroidRuntime: ";
        IncidentIndex index=scan("測試\n"+log+"FATAL EXCEPTION: main\n"+
            stamp+"44 46 E AndroidRuntime: Process: wrong.pkg, PID: 44\n"+
            log+"Process: correct.pkg, PID: 42\n"+log+"java.lang.RuntimeException: hidden\n"+
            log+"Caused by: java.lang.IllegalStateException: private text\nANR in other.pkg\n");
        assertEquals(2,index.count);
        IncidentIndex.Event event=index.filter(2,"correct -wrong",false).get(0);
        assertEquals("correct.pkg",event.owner);assertEquals("java.lang.IllegalStateException",event.exception);
        assertEquals(7,event.offset);assertEquals(2,event.line);
        assertEquals(0,index.filter(-1,"",true).get(0).kind);
        assertTrue(index.filter(2,"private",false).isEmpty());
    }
    @Test public void unknownAndBounded()throws Exception{
        IncidentIndex index=scan("FATAL EXCEPTION: main\nProcess: wrong.pkg, PID: 33\n");
        assertEquals("",index.events.getFirst().owner);
        index=scan(String.join("",Collections.nCopies(4100,"ANR in a.b\n")));
        assertEquals(4100,index.count);assertEquals(4096,index.events.size());assertEquals(5,index.events.getFirst().line);
    }
    @Test public void incompleteAndCancelledNeverReturnSuccess(){
        assertThrows(IOException.class,()->IncidentIndex.scan(new ByteArrayInputStream(new byte[0]),100,n->{}));
        Thread.currentThread().interrupt();
        try{assertThrows(InterruptedIOException.class,()->scan("ANR in a.b"));}
        finally{Thread.interrupted();}
    }
}
