package com.often591.modify;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class LabBookTest {
    @Rule public TemporaryFolder root=new TemporaryFolder();
    private LabRun example(){
        LabRun r=new LabRun(1000,1000);
        for(int i=0;i<10;i++){
            r.phase=i>=8?1:0;
            r.append(new LabRun.Row(1000L*i+(i>=6?5000:0),r.phase,1,i,i==4?Double.NaN:100-i,25,4100,2,8,1,0,1));
        }
        return r;
    }
    @Test public void excludesMissingBreaksAndPhaseBoundary(){
        LabRun run=example();
        LabSignals s=new LabSignals(run,1,-1,90);
        assertEquals(4,s.spans.size());
        assertEquals(1,s.phaseBreaks);assertEquals(1,s.delayBreaks);
        assertEquals(2,s.missingBreaks);assertEquals(0,s.sourceBreaks);
        assertEquals(4,s.breaks);assertEquals(5000,s.above);assertEquals(5000,s.observed);
        assertEquals(3000,LabSignals.duration(run,s.spans.get(0)));
        assertEquals(9,s.count[0]);assertEquals(-1,s.correlation[0],1e-9);
        assertTrue(Double.isNaN(s.correlation[2]));
        assertTrue(Double.isNaN(new LabSignals(run,0,1,0).correlation[1]));
    }
    @Test public void mixedCpuSourcesDoNotProduceMisleadingDeltasOrCorrelations(){
        LabRun run=new LabRun(1000,1000);
        for(int i=0;i<12;i++){
            run.phase=i<6?0:1;
            run.append(new LabRun.Row(1000L*i,run.phase,i<5?1:2,i,20+i,25+i,4100,2,8,1,0,1));
        }
        LabRun.Stats a=new LabRun.Stats(run.rows,0,0,0),b=new LabRun.Stats(run.rows,0,1,0);
        assertFalse(a.comparableCpu(b));assertTrue(b.comparableCpu(b));
        assertFalse(b.comparableCpu(new LabRun.Stats(example().rows,0,0,0)));
        LabSignals cpu=new LabSignals(run,0,-1,0);
        assertEquals(1,cpu.sourceBreaks);assertEquals(1,cpu.phaseBreaks);
        assertEquals(9000,cpu.observed);assertEquals(3,cpu.spans.size());
        assertTrue(Double.isNaN(cpu.correlation[1]));
        LabSignals ram=new LabSignals(run,1,-1,0);
        assertTrue(Double.isNaN(ram.correlation[0]));
        assertEquals(1,ram.correlation[2],1e-9);
        assertEquals(1,new LabSignals(run,1,1,0).correlation[0],1e-9);
    }
    @Test public void comparisonDurationsMatchDetailedSpansForAllMetricsAndPhases(){
        LabRun run=example();
        for(int col=0;col<LabRun.COLUMNS.length;col++)for(int phase=-1;phase<=1;phase++){
            LabSignals details=new LabSignals(run,col,phase,4);
            LabSignals timing=LabSignals.timingOnly(run,col,phase,4);
            long total=0;
            for(LabSignals.Span span:details.spans)total+=LabSignals.duration(run,span);
            assertEquals(total,timing.above);assertEquals(details.observed,timing.observed);
            assertEquals(details.breaks,timing.breaks);assertTrue(timing.spans.isEmpty());
        }
    }
    @Test public void ratesUseOnlyValidReadings(){
        LabRun r=example();
        assertEquals("4/7 (57.14%)",new LabRun.Stats(r.rows,1,0,97).share());
        r.rows.clear();
        assertEquals("—",new LabRun.Stats(r.rows,1,0,97).share());
    }
    @Test public void singleSampleHasNoDuration(){
        LabSignals s=new LabSignals(example(),0,-1,9);
        assertEquals(0,s.above);assertEquals(9,s.spans.get(0).peak);
    }
    @Test public void localFilesUseGeneratedIdsAndInvalidEntriesCanBeRemoved()throws Exception{
        File dir=root.newFolder();LabRun r=example();
        LabBook.save(dir,"../遊戲",r);
        LabBook.Entry e=LabBook.load(dir).get(0);
        assertEquals(dir,e.file.getParentFile());assertEquals("../遊戲",e.name);
        assertEquals(r.csv(),e.data.csv());
        try(FileOutputStream bad=new FileOutputStream(new File(dir,"bad.run"))){bad.write(3);}
        for(LabBook.Entry item:LabBook.load(dir))if(item.data==null)LabBook.remove(item);
        assertEquals(1,LabBook.load(dir).size());
        LabBook.remove(e);assertTrue(LabBook.load(dir).isEmpty());
    }
    @Test public void failedValidationPublishesNothing()throws Exception{
        File dir=root.newFolder();
        try{LabBook.save(dir,"empty",new LabRun(1,1000));fail();}catch(IOException expected){}
        assertEquals(0,dir.list().length);
    }
}
