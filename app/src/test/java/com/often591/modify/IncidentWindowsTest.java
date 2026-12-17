package com.often591.modify;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class IncidentWindowsTest {
    private IncidentIndex.Event e(long line,String stamp,String owner){
        return new IncidentIndex.Event(1,line,0,stamp,owner);
    }
    @Test public void intervalEdgesAndRepeatsDoNotInflateDistinctLines(){
        IncidentIndex.Event a=e(4,"12-31 23:59:50.000","one.app:remote");
        IncidentIndex.Event b=e(3,"12-31 23:59:59.999","one.app");
        IncidentIndex.Event c=e(2,"12-31 23:59:49.999","two.app");
        IncidentWindows w=new IncidentWindows(Arrays.asList(a,b,c,b),10,true);
        assertEquals(2,w.buckets.size());
        IncidentWindows.Bucket top=w.buckets.get(0);
        assertEquals(2,top.lines.size());assertEquals(3,top.events.size());assertEquals(1,top.packages.size());
        assertEquals(3,top.events.get(0).line);assertTrue(top.range().endsWith("23:59:59"));
    }
    @Test public void separatesSectionsDatesAndBadClocks(){
        IncidentIndex.Event first=e(10,"2026-02-10T11:30:02","app.one");
        IncidentIndex.Event second=e(11,"2026-02-10 11:30:03","app.one");
        second.section=new IncidentIndex.Section(9,0,"second");
        List<IncidentIndex.Event> rows=Arrays.asList(first,second,e(12,"02-10 11:30:03",""),
            e(13,"02-30 11:30:00","app.one"),e(14,"","app.one"),e(15,"12-01 25:30:05","app.one"));
        IncidentWindows all=new IncidentWindows(rows,300,false);
        assertEquals(3,all.missing);assertEquals(3,all.buckets.size());
        assertEquals(4,new IncidentWindows(rows,60,true).missing);
    }
}
