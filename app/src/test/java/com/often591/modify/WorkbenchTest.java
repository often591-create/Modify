package com.often591.modify;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class WorkbenchTest {
    private static FileIntegrity.Result read(byte...bytes)throws Exception{
        return FileIntegrity.read(new ByteArrayInputStream(bytes),()->false,n->{});
    }
    @Test public void duplicatesRequireAllThreeProperties()throws Exception{
        FileIntegrity.Result a=read((byte)1),b=read((byte)2);
        BenchPolicy.Groups g=BenchPolicy.group(Arrays.asList(a,b,null,
                new FileIntegrity.Result(1,a.sha256,b.sha512),
                new FileIntegrity.Result(2,a.sha256,a.sha512),
                new FileIntegrity.Result(1,b.sha256,a.sha512),null));
        assertEquals(0,g.sets);assertEquals(0,g.copies);
    }
    @Test public void copiesAreCountedOnceInInputOrder()throws Exception{
        FileIntegrity.Result a=read((byte)7,(byte)8),b=read();
        BenchPolicy.Groups g=BenchPolicy.group(Arrays.asList(a,null,b,a,b,a));
        assertArrayEquals(new boolean[]{false,false,false,true,true,true},g.extra);
        assertArrayEquals(new int[]{1,0,2,1,2,1},g.group);
        assertEquals(2,g.sets);assertEquals(3,g.copies);assertEquals(4,g.bytes);
    }
    @Test public void resultSummaryNeverWrapsNegative(){
        FileIntegrity.Result r=new FileIntegrity.Result(Long.MAX_VALUE,"a","b");
        assertEquals(Long.MAX_VALUE,BenchPolicy.group(Arrays.asList(r,r,r)).bytes);
    }
    @Test public void namesCannotForgeAdditionalReportLines(){
        assertEquals("A__B_C__D",BenchPolicy.clean(" A\r\nB\u202eC/\\D "));
        assertEquals("",BenchPolicy.clean(null));
        assertEquals(256,BenchPolicy.clean(new String(new char[320]).replace('\0','x')).length());
    }
    @Test public void ratesUseActualElapsedTimeAndRejectCounterResets(){
        assertEquals(1000,TrafficHistory.rate(12,1512,1500));
        assertEquals(-1,TrafficHistory.rate(100,20,1000));
        assertEquals(-1,TrafficHistory.rate(-1,9,1000));
        assertEquals(-1,TrafficHistory.rate(1,2,0));
        assertEquals(-1,TrafficHistory.rate(0,20,8000));
        assertEquals(0,TrafficHistory.rate(15,15,999));
    }
    @Test public void gapsAndOldPeaksLeaveTheWindow(){
        TrafficHistory h=new TrafficHistory();
        h.add(1,0,0);h.add(1001,9000,1);
        assertEquals(9000,h.latest(h.down));
        h.breakLine();h.add(2001,30000,2);
        assertEquals(-1,h.latest(h.down));
        for(int i=3;i<=100;i++)h.add(1000L*i+1,30000+i,2*i);
        assertEquals(61,h.count);assertEquals(1,h.peak(h.down));assertEquals(2,h.peak(h.up));
        h.add(1,0,0);assertEquals(1,h.count);assertEquals(-1,h.latest(h.up));
    }
    @Test public void strictChecksumListAcceptsGnuBinaryAndTextModes()throws Exception{
        FileIntegrity.Result r=read((byte)2),other=read();
        String first="\ufeff"+r.sha256.toUpperCase(java.util.Locale.ROOT)+" *a file.apk\r\n";
        BenchManifest reference=BenchManifest.parse(first+other.sha256+"  图片.zip\n");
        assertNotNull(reference);
        BenchManifest.Review good=reference.review(Arrays.asList("图片.zip","a file.apk"),Arrays.asList(other,r));
        assertTrue(good.exact());
        BenchManifest.Review mismatch=reference.review(Arrays.asList("a file.apk","new"),Arrays.asList(other,r));
        assertFalse(mismatch.exact());
        assertEquals(BenchManifest.Status.CHANGED,mismatch.rows[0]);
        assertEquals(BenchManifest.Status.UNLISTED,mismatch.rows[1]);
        assertTrue(mismatch.missing.contains("图片.zip"));
        assertFalse(reference.review(Arrays.asList("图片.zip"),Arrays.asList(other)).exact());
    }
    @Test public void duplicateOrMissingDisplayNamesNeverPass()throws Exception{
        FileIntegrity.Result r=read((byte)0);
        BenchManifest manifest=BenchManifest.parse(r.sha256+"  sample");
        BenchManifest.Review x=manifest.review(Arrays.asList("sample","sample",null),Arrays.asList(r,r,r));
        assertFalse(x.exact());assertEquals(0,x.matches);
        assertEquals(BenchManifest.Status.AMBIGUOUS,x.rows[0]);
        assertEquals(BenchManifest.Status.AMBIGUOUS,x.rows[1]);
        assertEquals(BenchManifest.Status.UNKNOWN,x.rows[2]);
        assertFalse(manifest.review(Arrays.asList("sample"),java.util.Collections.singletonList(null)).exact());
    }
    @Test public void rejectsMalformedLinesAndExtraPathsRatherThanPartiallyMatching()throws Exception{
        String hex=read().sha256;
        for(String suffix:new String[]{"  ","  file\nmalformed","  ../file","  a\u202eb","  \\abc","  ."," file","  a\u0000b",
                "  a\n"+hex+" *a","  sample "})
            assertNull(BenchManifest.parse(hex+suffix));
        assertNull(BenchManifest.parse("g"+hex.substring(1)+"  file"));
        assertNull(BenchManifest.parse(null));
        assertNull(BenchManifest.parse(""));
        StringBuilder lines=new StringBuilder();
        for(int i=0;i<32;i++)lines.append(hex).append("  ").append(i).append('\n');
        assertNotNull(BenchManifest.parse(lines.toString()));
        assertNull(BenchManifest.parse(lines.append(hex).append("  extra").toString()));
    }
}
