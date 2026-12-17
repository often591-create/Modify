package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class AudioSnapshotTest {
    @Test public void swappingRatesBetweenDevicesIsAChange(){
        AudioSnapshot a=new AudioSnapshot("1","A\n48\n\nB\n44");
        AudioSnapshot b=new AudioSnapshot("2","A\n44\n\nB\n48");
        assertFalse(a.same(b));assertEquals(a.text,a.difference(b));
        assertTrue(a.same(new AudioSnapshot("3","B\n44\n\nA\n48")));
    }
    @Test public void repeatedDevicesPreserveMultiplicity(){
        AudioSnapshot a=new AudioSnapshot("1","LE\n\nLE");
        AudioSnapshot b=new AudioSnapshot("2","LE");
        assertEquals("LE",a.difference(b));assertEquals("",b.difference(a));
    }
}
