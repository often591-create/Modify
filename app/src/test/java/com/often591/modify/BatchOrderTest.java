package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BatchOrderTest {
    @Test public void sortNumbersWithoutOverflowAndKeepEqualNamesStable(){
        List<String> names=Arrays.asList("P10.png","p02.png","p2.png","p2.png","p999999999999999999999.png");
        BatchOrder order=new BatchOrder(names);
        order.sort(false);
        assertEquals(Arrays.asList(2,3,1,0,4),order.indices());
        order.sort(true);order.restore(false);
        assertEquals(Arrays.asList(2,3,1,0,4),order.indices());
        assertEquals("P10.png",names.get(0));
    }
    @Test public void editsPreserveOriginalIdentitiesAndNeverRemoveLast(){
        BatchOrder order=new BatchOrder(Arrays.asList("a","b","c"));
        order.move(2,0);order.remove(1);
        assertEquals(Arrays.asList(2,1),order.indices());
        order.restore(false);assertTrue(order.canRedo());
        order.restore(true);order.remove(1);order.remove(0);
        assertEquals(Collections.singletonList(2),order.indices());
        order.restore(false);order.move(0,1);assertFalse(order.canRedo());
        assertEquals(Arrays.asList(1,2),order.indices());
    }
}
