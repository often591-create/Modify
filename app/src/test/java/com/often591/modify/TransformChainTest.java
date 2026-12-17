package com.often591.modify;
import java.time.ZoneOffset;
import org.junit.Test;
import static org.junit.Assert.*;

public class TransformChainTest {
    @Test public void decodeThenFormat()throws Exception{
        TransformChain chain=new TransformChain("1,9,12");
        assertEquals("{\"a\":1}\n\n[]",chain.apply("%7B%22a%22%3A%201%7D\r\n\r\n[ ]",32,ZoneOffset.UTC));
        assertEquals("1,9,12",chain.save());
    }
    @Test public void preciseFailureDoesNotReturnPartialOutput()throws Exception{
        try{new TransformChain("1,9,12").apply("true\nx",8,ZoneOffset.UTC);fail();}
        catch(TransformChain.Failed bad){assertEquals(2,bad.line);assertEquals(2,bad.step);}
    }
    @Test public void capsLinesAndExpansion()throws Exception{
        try{new TransformChain("1,2").apply(new String(new char[512]).replace('\0','\n'),8,ZoneOffset.UTC);fail();}
        catch(TransformChain.Failed bad){assertEquals(0,bad.step);}
        try{new TransformChain("0,6,6").apply(new String(new char[5000]),8,ZoneOffset.UTC);fail();}
        catch(TransformChain.Failed bad){assertEquals(2,bad.step);}
    }
    @Test public void lapStatsUseAllLapsButCsvIsBounded(){
        SessionClock clock=new SessionClock(0);clock.toggle(0);
        long now=0;
        for(int i=1;i<=33;i++){now+=i;clock.lap(now);}
        assertEquals(1,clock.fastest);assertEquals(33,clock.slowest);assertEquals(1,clock.delta);
        assertEquals(31,clock.csv().split("\r\n").length);
        assertTrue(clock.csv().endsWith("33,561,33\r\n"));
    }
}
