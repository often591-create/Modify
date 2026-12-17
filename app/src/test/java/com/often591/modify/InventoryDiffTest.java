package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class InventoryDiffTest {
    private final String[] types={"new","hidden","change"},fields={"size","grants"};
    @Test public void distinguishesMissingUnknownAndUnchanged(){
        Map<String,String> old=new HashMap<>(),now=new HashMap<>();
        old.put("a","10,2");old.put("b","0,1");old.put("c","0,1");
        now.put("a",InventoryDiff.encode(10,-1));now.put("c","0,1");now.put("d","1,1");
        InventoryDiff diff=new InventoryDiff(old,now,types,fields);
        assertArrayEquals(new int[]{1,1,1},diff.totals);
        assertEquals(Arrays.asList("a","b","d"),diff.packages);
        assertEquals("change · a\ngrants  2 → ?",diff.descriptions.get(0));
        assertEquals(3,old.size());
    }
    @Test public void rejectsTruncatedState(){
        assertThrows(IllegalArgumentException.class,()->new InventoryDiff(Collections.singletonMap("old","1"),
                Collections.emptyMap(),types,fields));
    }
}
