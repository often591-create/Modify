package com.often591.modify;
import static org.junit.Assert.*;
import org.junit.Test;
public class StorageProfileTest {
    @Test public void knownAndUnknownStaySeparate(){
        StorageProfile profile=new StorageProfile();
        profile.add("A",-1);profile.add("A",0);profile.add("B",100);
        assertEquals("B",profile.sorted(false).get(0).key);
        StorageProfile.Group a=profile.sorted(true).get(0);
        assertEquals("A",a.key);assertEquals(1,a.unknown);assertEquals(0,a.bytes);
        profile.add("B",Long.MAX_VALUE);assertTrue(profile.sorted(false).get(0).overflow);
    }
    @Test public void rangesAndNames(){
        long[] cut={-1,0,1,1048576,10485760,104857600,1073741824};
        for(int i=0;i<cut.length;i++)assertEquals(i,StorageProfile.band(cut[i]));
        assertEquals(".gz",StorageProfile.suffix("app.tar.GZ"));
        assertEquals("",StorageProfile.suffix(".hidden"));
    }
}
