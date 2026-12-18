package com.often591.modify;

import java.math.BigInteger;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReviewTest {
    @org.junit.Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
    private FileIntegrity.Result hash(Path file)throws IOException{
        try(InputStream in=Files.newInputStream(file)){return FileIntegrity.read(in,()->false,n->{});}
    }
    @Test public void failedReadIsExcludedAndRealFileCanBeRetried()throws Exception{
        Path file=temp.newFile("duplicate.bin").toPath();
        byte[] data=new byte[262151];new Random(42).nextBytes(data);Files.write(file,data);
        FileIntegrity.Result good=hash(file);
        try(InputStream in=new FilterInputStream(Files.newInputStream(file)){
            boolean readOnce;
            @Override public int read(byte[] b,int off,int len)throws IOException{
                if(readOnce)throw new IOException("interrupted read");
                readOnce=true;return super.read(b,off,Math.min(1024,len));
            }
        }){
            assertThrows(IOException.class,()->FileIntegrity.read(in,()->false,n->{}));
        }
        BenchPolicy.Groups group=BenchPolicy.group(Arrays.asList(good,null,hash(file)));
        assertArrayEquals(new boolean[]{false,false,true},BenchPolicy.deselect(group,BenchPolicy.keepers(group)));
        assertArrayEquals(data,Files.readAllBytes(file));
    }
    @Test public void mixedManifestAgainstRealFile()throws Exception{
        Path file=temp.newFile("sample.bin").toPath();
        Files.write(file,"abc".getBytes(StandardCharsets.UTF_8));
        FileIntegrity.Result actual=hash(file);
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",actual.sha256);
        String manifest=actual.sha256+"  sample.bin\r\n"+actual.sha512+"  sample.bin\nbad\n"+actual.sha256+"  second";
        Path list=temp.newFile("SHA256SUMS").toPath();
        Files.write(list,manifest.getBytes(StandardCharsets.UTF_8));
        String text=new String(Files.readAllBytes(list),StandardCharsets.UTF_8);
        Map<String,FileIntegrity.Identity> ids=FileIntegrity.identities(FileIntegrity.review(actual,text));
        assertEquals(0,ids.get("sample.bin").state());
        assertEquals(1,ids.get("second").state());
        Files.write(file,new byte[]{0});
        assertEquals(2,FileIntegrity.identities(FileIntegrity.review(hash(file),text)).get("sample.bin").state());
    }
    private RecordDiff snapshot(Path folder)throws IOException{
        RecordDiff result=new RecordDiff();
        try(DirectoryStream<Path> files=Files.newDirectoryStream(folder)){
            for(Path f:files)result.put(f.getFileName().toString(),String.valueOf(Files.size(f)));
        }
        return result;
    }
    @Test public void realFolderUpdatesAreClassified()throws Exception{
        Path root=temp.newFolder("folder").toPath();
        Path input=Files.createFile(root.resolve("before")),changed=Files.createFile(root.resolve("changed"));
        Files.createFile(root.resolve("same"));
        RecordDiff baseline=snapshot(root);
        Files.move(input,root.resolve("after"));
        Files.write(changed,new byte[]{4,8,15,16,23,42});
        List<String> diff=baseline.compare(snapshot(root),false);
        assertEquals(3,diff.size());assertTrue(diff.get(0).startsWith("+ after\n"));
        assertTrue(diff.get(1).startsWith("− before\n"));assertTrue(diff.get(2).startsWith("Δ changed\n"));
    }
    @Test public void reorderThenWriteAndReopenArchive()throws Exception{
        BatchOrder draft=new BatchOrder(Arrays.asList("a","b","c","d"));
        draft.arrange("3,1",true);
        Path file=temp.newFile("ordered.zip").toPath();
        try(java.util.zip.ZipOutputStream out=new java.util.zip.ZipOutputStream(Files.newOutputStream(file))){
            for(int id:draft.indices()){
                out.putNextEntry(new java.util.zip.ZipEntry("file-"+id));out.write(id);out.closeEntry();
            }
        }
        try(java.util.zip.ZipInputStream in=new java.util.zip.ZipInputStream(Files.newInputStream(file))){
            for(int id:new int[]{2,0,1,3}){
                assertEquals("file-"+id,in.getNextEntry().getName());assertEquals(id,in.read());
            }
            assertNull(in.getNextEntry());
        }
    }
    @Test public void labCsvFilePreservesSegmentsAndErrors()throws Exception{
        LabRun run=new LabRun(1000,1000);
        for(int i=0;i<12;i++)run.append(new LabRun.Row(i*1000,0,i<6?1:2,10+i%3,60,35,4100,0,0,5,5,1));
        Path csv=temp.newFile("reading.csv").toPath();
        Files.write(csv,run.csv().getBytes(StandardCharsets.UTF_8));
        try(InputStream input=Files.newInputStream(csv)){
            List<SegmentFit> replay=SegmentFit.split(LabCsv.read(input),0);
            assertEquals(2,replay.size());
            for(int i=0;i<2;i++){
                SegmentFit before=SegmentFit.split(run,0).get(i);
                assertEquals(before.rmse,replay.get(i).rmse,0);assertEquals(before.worst,replay.get(i).worst);
            }
        }
    }
    @Test public void dismissalNeverReversesAndEndsAtSquareIcon(){
        for(int[] size:new int[][]{{1080,2400},{2400,1080},{720,720},{1001,2320}}){
            int width=size[0],height=size[1],oldWidth=width,oldHeight=height;
            float previous=1;
            for(int i=0;i<=1000;i++){
                float p=ZoomMotion.dismissal(1-i/1000f);
                assertTrue(p<=previous&&p>=0);previous=p;
                int w=width-2*ZoomMotion.inset(width,height,p),h=height-2*ZoomMotion.inset(height,width,p);
                assertTrue(w<=oldWidth&&h<=oldHeight&&w>0&&h>0);
                oldWidth=w;oldHeight=h;
            }
            assertTrue(Math.abs(oldWidth-oldHeight)<=1);
            assertEquals(0,previous,0);
        }
    }
    @Test public void repeatedLabelsKeepIndicesAndDiffRetainsEmptyLastLine(){
        List<String> labels=Arrays.asList("alpha\n","alpha\n","alpha");
        assertEquals("A #2   ·   B #1\n\nsame",RowComparison.report(labels,1,0,"same","limit"));
        assertTrue(RowComparison.report(labels,2,1,"same","limit").contains("+ B2"));
        assertTrue(RowComparison.report(labels,0,2,"same","limit").contains("− A2"));
    }
    @Test public void noQuadraticWorkForHugeInputs(){
        for(String value:new String[]{String.join("",Collections.nCopies(301,"\n")),
                String.join("",Collections.nCopies(8193,"z"))})
            assertTrue(RowComparison.report(Arrays.asList(value,"b"),0,1,"same","limit").endsWith("limit"));
    }
    @Test public void orderAppendPreservesDuplicatesAndUndo(){
        BatchOrder draft=new BatchOrder(Arrays.asList("x","x","a","b"));
        draft.move(3,0);
        assertEquals(Arrays.asList(1,0,3,2),draft.preview("3-2",true));
        assertThrows(IllegalArgumentException.class,()->draft.arrange("1,1",true));
        draft.arrange("3-2",true);
        assertEquals(Arrays.asList(1,0,3,2),draft.indices());
        draft.restore(false);assertEquals(Arrays.asList(3,0,1,2),draft.indices());
        draft.restore(true);assertEquals(Arrays.asList(1,0,3,2),draft.indices());
    }
    @Test public void onlyOpaquePairsContributeToPopulationDeviation(){
        RegionStats r=new RegionStats(new int[]{-1,0xff000000,-1},new int[]{-1,-1,0},3,0,100,0,100);
        for(int i=0;i<4;i++){
            assertEquals(127.5,r.deviation(0,i),0);
            assertEquals(0,r.deviation(1,i),0);
        }
        assertTrue(Double.isNaN(new RegionStats(new int[]{0},new int[]{0},1,0,100,0,100).deviation(0,0)));
    }
    @Test public void allContiguousBitFieldsRoundTrip(){
        for(int width:new int[]{8,16,32,64}){
            BigInteger word=LocalCodec.bits("-2",width);
            for(int i=0;i<width;i++)for(int j=i;j<width;j++){
                BigInteger flip=LocalCodec.editField(word,i,j,width,0);
                assertEquals(word,LocalCodec.editField(flip,i,j,width,0));
                BigInteger clear=LocalCodec.editField(word,i,j,width,1);
                BigInteger fill=LocalCodec.editField(word,i,j,width,2);
                assertEquals(BigInteger.ZERO,LocalCodec.field(clear,i,j,width));
                assertEquals(BigInteger.ONE.shiftLeft(j-i+1).subtract(BigInteger.ONE),LocalCodec.field(fill,i,j,width));
                assertEquals(flip.xor(word),clear.xor(fill));
                assertEquals(fill,LocalCodec.bits("0x"+fill.toString(16),width));
            }
        }
        assertThrows(IllegalArgumentException.class,()->LocalCodec.editField(BigInteger.ZERO,2,1,8,0));
    }
    @Test public void regressionRejectsOverlappingTimestampsAndMeasuresNoise(){
        LabRun run=new LabRun(0,1000);
        for(int t:new int[]{0,1000,2000,2000,3000,4000})
            run.rows.add(new LabRun.Row(t,0,1,t==1000?3:0,0,0,0,0,0,0,0,0));
        List<SegmentFit> fits=SegmentFit.split(run,0);
        assertEquals(2,fits.size());
        assertEquals(Math.sqrt(2),fits.get(0).rmse,1e-9);
        assertEquals(0,fits.get(1).rmse,0);
    }
}
