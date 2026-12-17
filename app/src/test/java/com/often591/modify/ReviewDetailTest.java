package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReviewDetailTest {
    @Test public void transparentPixelsDoNotCount(){
        ToneBins bins=new ToneBins(new int[]{0xff000000,0xffffffff,0x00000000,0xffff0000,0x80111111});
        assertEquals(3,bins.pixels);assertEquals(54,bins.percentile(0,50));
        assertEquals(255,bins.percentile(1,50));assertEquals(0,bins.percentile(2,50));
        assertEquals(100f/3,bins.edge(0,0),0.01f);
        assertEquals(-1,new ToneBins(new int[0]).percentile(0,95));
    }
    @Test public void collisionIsNotADuplicateWithoutEvidence(){
        List<List<Integer>> sets=NameGroups.conflicts(Arrays.asList("A.JPG","a.jpg","e\u0301.txt","É.TXT",null,null));
        assertEquals(2,sets.size());assertEquals(Arrays.asList(2,3),sets.get(1));
        FileIntegrity.Result a=new FileIntegrity.Result(2,"a","b"),b=new FileIntegrity.Result(2,"c","d");
        assertEquals(2,NameGroups.outcome(sets.get(0),Arrays.asList(a,null)));
        assertEquals(1,NameGroups.outcome(sets.get(0),Arrays.asList(a,a)));
        assertEquals(0,NameGroups.outcome(sets.get(0),Arrays.asList(a,b)));
    }
}
