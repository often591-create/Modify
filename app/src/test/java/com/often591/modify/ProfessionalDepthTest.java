package com.often591.modify;

import org.junit.Test;
import java.util.*;
import java.math.BigInteger;
import static org.junit.Assert.*;

public class ProfessionalDepthTest {
    @Test public void permissionsTreatUnknownAsDistinctFromNotDeclared(){
        AccessPolicy.Row row=new AccessPolicy.Row("a.b","a",12345,34,false,1,1,7,3,1);
        assertTrue(PermissionIntersection.excludes(row,1,false));
        assertFalse(PermissionIntersection.excludes(row,2,true));
        assertFalse(PermissionIntersection.excludes(row,4,false));
        assertTrue(PermissionIntersection.excludes(row,4,true));
        assertFalse(PermissionIntersection.excludes(row,8,true));
        assertTrue(PermissionIntersection.matches(row,1,0,true));
    }
    @Test public void appsMatrixIntersectsFlagsAndKeepsUnknownSizes(){
        long[] sizes={-1,1,2,100*1048576L,3};
        int[] targets={0,35,35,26,35},flags={7,1,3,4,7};
        Map<Integer,ApkFootprint.Group> result=ApkFootprint.matrix(sizes,targets,flags,3);
        assertEquals(2,result.size());assertEquals(1,result.get(0).missing);
        assertEquals(Arrays.asList(4,2),result.get(351).rows);assertEquals(5,result.get(351).bytes);
        assertTrue(ApkFootprint.matrix(sizes,targets,flags,8).isEmpty());
    }
    @Test public void monitorIntersectsOnlyValidSpans(){
        ReadingWindow cpu=new ReadingWindow(new float[]{82,83,90,99,98},new long[]{1,1001,2001,3001,4001},new int[]{1,1,2,2,2});
        ReadingWindow ram=new ReadingWindow(new float[]{80,80,Float.NaN,95,85},new long[]{501,1501,2501,3501,4501});
        ReadingWindow.Joint pressure=new ReadingWindow.Joint(cpu.runs(80,1000),ram.runs(80,1000));
        assertEquals(2,pressure.spans.size());assertEquals(1000,pressure.total);
        assertArrayEquals(new long[]{501,1001,1},pressure.spans.get(0));
        assertArrayEquals(new long[]{3501,4001,2},pressure.spans.get(1));
        assertEquals(0,new ReadingWindow.Joint(cpu.runs(80,100),ram.runs(80,100)).total);
        ReadingWindow back=new ReadingWindow(new float[]{90,90,90},new long[]{501,1501,450});
        assertEquals(0,new ReadingWindow.Joint(cpu.runs(80,1000),back.runs(80,1000)).total);
    }
    @Test public void folderRejectsDuplicateKeysAndClassifiesChanges(){
        RecordDiff first=new RecordDiff(),second=new RecordDiff();
        first.put("a","file 10");first.put("A","directory");first.put("b","file 4");
        second.put("a","file 11");second.put("b","file 4");second.put("c","file 10");
        assertThrows(IllegalArgumentException.class,()->second.put("c","changed"));
        List<String> rows=first.compare(second,false);
        assertEquals(3,rows.size());assertTrue(rows.get(0).startsWith("− A"));
        assertTrue(rows.get(1).startsWith("Δ a"));assertTrue(rows.get(2).startsWith("+ c"));
        assertTrue(first.compare(first,false).isEmpty());
    }
    @Test public void recycleGroupsByFullDestinationNotBasename(){
        Map<String,List<Integer>> hits=RecordDiff.collisions(Arrays.asList(null,"","a/x","b/x","a/x","a/X","a/x"));
        assertEquals(1,hits.size());assertEquals(Arrays.asList(2,4,6),hits.get("a/x"));
    }
    @Test public void vendorChangesPreserveBothRiskLabels(){
        RecordDiff a=new RecordDiff(),b=new RecordDiff();
        a.put("one.pkg","global · safe");b.put("one.pkg","cn · caution");
        a.put("other.pkg","same");b.put("other.pkg","same");
        assertEquals(2,a.compare(b,true).size());assertEquals(1,a.compare(b,false).size());
        assertTrue(a.compare(b,false).get(0).contains("safe\nB  cn · caution"));
    }
    @Test public void orderedAdbDistinguishesMovedAndDuplicateLines(){
        OrderedDiff d=new OrderedDiff(new String[]{"A","B","A"},new String[]{"B","A","A"});
        assertEquals(Arrays.asList("− A1  A","+ B3  A"),d.edits);
        assertEquals(1,d.added);assertEquals(1,d.removed);
        assertTrue(new OrderedDiff(new String[]{"x"},new String[]{"x"}).edits.isEmpty());
        assertThrows(IllegalArgumentException.class,()->new OrderedDiff(new String[4001],new String[0]));
    }
    @Test public void orderedAdbMaximalDisjointInput(){
        String[] a=new String[4000],b=new String[4000];Arrays.fill(a,"a");Arrays.fill(b,"b");
        OrderedDiff diff=new OrderedDiff(a,b);
        assertEquals(8000,diff.edits.size());assertEquals("− A4000  a",diff.edits.get(3999));
    }
    private LabRun.Row row(long t,int phase,int origin,double value){
        return new LabRun.Row(t,phase,origin,value,value,0,0,0,0,0,0,0);
    }
    @Test public void labSeparatesPhaseSourceAndGaps(){
        LabRun run=new LabRun(0,1000);
        for(int i=0;i<6;i++)run.append(row(1000*i,0,i<3?1:2,5+i));
        run.phase=1;
        for(int i=6;i<9;i++)run.append(row(1000*i,1,2,7));
        run.append(row(10000,1,2,Double.NaN));run.append(row(11000,1,2,20));
        run.append(row(14000,1,2,25));run.append(row(15000,1,2,27));
        List<SegmentFit> fits=SegmentFit.split(run,0);
        assertEquals(3,fits.size());assertEquals(60,fits.get(0).slope,1e-8);
        assertEquals(1,fits.get(1).r2,1e-8);assertTrue(Double.isNaN(fits.get(2).r2));
        assertEquals(2,SegmentFit.split(run,1).size());
    }
    @Test public void labFindsLargestResidualOnIrregularTimeAxis(){
        LabRun run=new LabRun(0,1000);
        for(int t:new int[]{0,950,2010,2920,4000})run.append(row(t,0,1,t==2010?50:10));
        SegmentFit f=SegmentFit.split(run,0).get(0);
        assertEquals(2,f.worst);assertTrue(f.residual>30);assertTrue(f.r2<.01);
    }
    @Test public void geekUnsignedAndNegativeBitFields(){
        BigInteger n=LocalCodec.bits("-1",64);
        assertEquals(new BigInteger("18446744073709551615"),LocalCodec.field(n,0,63,64));
        assertEquals(BigInteger.ONE,LocalCodec.field(n,63,63,64));
        assertEquals(BigInteger.valueOf(11),LocalCodec.field(LocalCodec.bits("0xabcd",16),8,11,16));
        assertThrows(IllegalArgumentException.class,()->LocalCodec.bits("-129",8));
        assertThrows(IllegalArgumentException.class,()->LocalCodec.field(n,1,0,64));
    }
}
