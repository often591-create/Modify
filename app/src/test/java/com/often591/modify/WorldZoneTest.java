package com.often591.modify;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class WorldZoneTest {
    @Test public void supportsHalfAndQuarterHourTimeZones(){
        assertEquals("UTC+05:45",WorldZone.offsetText(345*60000));
        assertEquals("UTC-03:30",WorldZone.offsetText(-210*60000));
        assertEquals("UTC+00:00",WorldZone.offsetText(0));
    }
    @Test public void usesEffectiveOffsetsAndKeepsStableIds(){
        List<WorldZone> rows=WorldZone.list(1719792000000L,Locale.US,true);
        int last=Integer.MIN_VALUE;boolean seen=false;
        for(WorldZone z:rows){
            assertTrue(z.offset>=last);last=z.offset;
            if(z.id.equals("America/New_York")){
                seen=true;assertTrue(z.label.contains("New York · UTC-04:00"));
            }
        }
        assertTrue(seen);
    }
}
