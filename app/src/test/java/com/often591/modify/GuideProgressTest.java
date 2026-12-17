package com.often591.modify;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
public class GuideProgressTest {
    @Test public void progressFollowsToolsAcrossEdits(){
        assertEquals(2,TaskGuide.remap("APPS,FILES,MONITOR",5,Arrays.asList("FILES","MONITOR","CLOCK")));
        assertEquals(0,TaskGuide.remap("",0,Arrays.asList("CLOCK")));
    }
}
