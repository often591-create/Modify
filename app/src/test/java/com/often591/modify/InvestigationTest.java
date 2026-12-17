package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class InvestigationTest {
    @Test public void appProcessIsExactAndCountsOmitPersonalData(){
        IncidentIndex.Event event=new IncidentIndex.Event(1,99,100,"private-time","org.example:work");
        event.exception="private-data";
        assertTrue(CaseNotes.owns(event,"org.example"));
        assertFalse(CaseNotes.owns(event,"org.exam"));
        CaseNotes notes=new CaseNotes("sample");
        notes.set(event,1);notes.set(event,2);
        assertEquals(1,notes.size());
        assertEquals("A · 0\n\nB · 1\n  crash × 1\n\nC · 0",
            notes.summary(Collections.singletonList(event),new String[]{"","A","B","C"},new String[]{"hang","crash"}));
        notes.set(event,0);assertEquals(0,notes.size());
    }
    @Test public void droppedCallbacksBreakRuns(){
        FrameSeries series=new FrameSeries();
        for(int i=0;i<7;i++)series.add(new FrameSeries.Frame("App",i==6?1:11,10,1,2,i==2?1:0,i==4,true));
        FrameSeries.Stats stats=new FrameSeries.Stats(series.snapshot());
        assertEquals(2,stats.longest);assertEquals(600d/7,stats.ratio(),1e-8);
    }
}
