package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class FileWindowTest {
    @Test public void exactBoundariesAndInvalidTimes(){
        long now=100*FileWindow.DAY;
        assertFalse(FileWindow.matches(now-FileWindow.DAY,now,1));
        assertTrue(FileWindow.matches(now-FileWindow.DAY+1,now,1));
        assertTrue(FileWindow.matches(now-30*FileWindow.DAY,now,4));
        assertFalse(FileWindow.matches(now-30*FileWindow.DAY,now,3));
        for(long value:new long[]{-1,0,now+1}){
            assertTrue(FileWindow.matches(value,now,5));
            assertFalse(FileWindow.matches(value,now,4));
            for(boolean newest:new boolean[]{true,false})assertTrue(FileWindow.compare(value,now,now,newest)>0);
        }
        assertTrue(FileWindow.compare(now,now-1,now,true)<0);
        assertTrue(FileWindow.compare(now,now-1,now,false)>0);
    }
}
