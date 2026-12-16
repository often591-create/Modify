package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;

public class SmartQueryTest {
    @Test public void wordsAreLiteralAndExclusionsWin(){
        SmartQuery q=new SmartQuery("\"my App\" -beta .x",false,false);
        assertTrue(q.matches("MY APP com.x"));assertFalse(q.matches("my app beta com.x"));
        assertFalse(q.matches("my x app com.x"));assertFalse(q.matches("my app comax"));
    }
    @Test public void numericFiltersIntersect(){
        SmartQuery q=new SmartQuery("mb>=2 sdk<36 uid=10001 perm>1",true,true);
        assertTrue(q.matches("",2097152,35,10001,2));
        assertFalse(q.matches("",2097151,35,10001,2));
        assertFalse(q.matches("",2097152,-1,10001,2));
        assertFalse(q.matches("",2097152,36,10001,2));
        assertFalse(q.matches("",2097152,35,10001,1));
    }
    @Test public void folderAndUnknownSizesNeverMatchLimits(){
        assertFalse(new SmartQuery("mb<=10",false,true).matches("file"));
        assertTrue(new SmartQuery("sdk=5",false,true).matches("sdk=5.txt"));
        assertTrue(new SmartQuery("mb>999999999999999",true,true).matches("mb>999999999999999"));
    }
}
