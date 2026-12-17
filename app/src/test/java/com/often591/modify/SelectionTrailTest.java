package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class SelectionTrailTest {
    @Test public void reorderRemoveAndBranch(){
        SelectionTrail<String> trail=new SelectionTrail<>();
        List<String> list=Arrays.asList("a","b");
        trail.record(list,list);trail.record(list,list);
        assertFalse(trail.undo());
        trail.record(Arrays.asList("b","a"),list);
        trail.record(Collections.singleton("a"),list);
        assertEquals(Arrays.asList("b","a"),trail.step(false).order);
        assertEquals(Collections.singleton("a"),trail.step(true).selected);
        trail.step(false);trail.record(list,Collections.emptyList());
        assertFalse(trail.redo());assertEquals(2,trail.step(false).selected.size());
    }
    @Test public void retainsThirtySteps(){
        SelectionTrail<Integer> trail=new SelectionTrail<>();
        for(int i=0;i<90;i++)trail.record(Collections.singleton(i),Collections.emptyList());
        for(int i=0;i<30;i++)assertNotNull(trail.step(false));
        assertNull(trail.step(false));
    }
}
