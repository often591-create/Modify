package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ReportBundleTest {
    @Test public void structureLinesAreVerifiedAndV6ReportsStayReadable()throws Exception{
        ReportBundle bundle=new ReportBundle(tmp.newFolder(),65536);
        String text="\ufeff  == dumpstate: 2026-12-16\r\n\nBuild: test\nDUMP OF SERVICE power\n"
                +"DUMP OF SERVICE battery\n------ SYSTEM LOG\nend";
        bundle.input(new ByteArrayInputStream(utf(text)),"bugreport.txt");
        bundle.finish();
        ReportBundle loaded=ReportBundle.load(bundle.dir);
        assertTrue(loaded.verified);
        assertTrue(loaded.structureAvailable);
        assertArrayEquals(new long[]{1,3,4,6},loaded.sources.get(0).evidence.structure);
        File index=new File(bundle.dir,ReportBundle.INDEX_FILE);
        try(RandomAccessFile f=new RandomAccessFile(index,"rw")){
            f.readInt();f.readUTF();f.readUTF();f.skipBytes(52);
            long offset=f.getFilePointer();
            for(long bad:new long[]{-1,2,3,7,8}){
                f.seek(offset);f.writeLong(bad);
                assertThrows(IOException.class,()->ReportBundle.load(bundle.dir));
            }
            f.seek(0);f.writeInt(0x4d525036);
            byte[] tail=new byte[(int)(f.length()-offset-32)];
            f.seek(offset+32);f.readFully(tail);f.seek(offset);f.write(tail);f.setLength(offset+tail.length);
        }
        ReportBundle old=ReportBundle.load(bundle.dir);
        assertTrue(old.verified);
        assertFalse(old.structureAvailable);
    }
    @Test public void legacyDigestDoesNotClaimVerificationSinceImport()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),65536);
        b.input(new ByteArrayInputStream(utf(MAIN)),"report.txt");
        File text=b.finish(),index=new File(b.dir,ReportBundle.INDEX_FILE);
        byte[] data=Files.readAllBytes(index.toPath());
        try(RandomAccessFile f=new RandomAccessFile(index,"rw")){
            f.writeInt(0x4d525034);
            f.readUTF();f.readUTF();f.skipBytes(8);
            int start=(int)f.getFilePointer();
            f.write(data,start+76,data.length-start-76);
            f.setLength(data.length-76);
        }
        ReportBundle legacy=ReportBundle.load(b.dir);
        assertNull(legacy.sources.get(0).sha);
        assertArrayEquals(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(text.toPath())),legacy.openedDigest);
        assertTrue(legacy.lineMap.lines()>0);
        byte[] raw=Files.readAllBytes(text.toPath());raw[0]^=1;
        assertThrows(IOException.class,()->LogLookup.verifiedScan(new ByteArrayInputStream(raw),"android",false,legacy.openedDigest));
    }
    @Test public void indexDoesNotHideIndependentNamedReport()throws Exception{
        Map<String,String> entries=new LinkedHashMap<>();
        entries.put("first/main_entry.txt","vendor.txt");
        entries.put("first/vendor.txt",MAIN+"first");
        entries.put("first/bugreport-decoy.txt",MAIN+"decoy");
        entries.put("second/bugreport-valid.txt",MAIN+"second");
        ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
        b.input(new ByteArrayInputStream(pack(entries)),"both.zip");
        File selected=b.finish(options->{
            assertEquals(2,options.size());
            assertEquals("first/vendor.txt",options.get(0).name);
            assertEquals("second/bugreport-valid.txt",options.get(1).name);
            return 1;
        });
        assertArrayEquals(utf(MAIN+"second"),Files.readAllBytes(selected.toPath()));
        assertEquals(1,ReportBundle.load(b.dir).sources.size());
    }
    @Test public void invalidSelectionCountsRejectedAndV5StillChecksDigest()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),65536);
        b.input(new ByteArrayInputStream(utf(MAIN)),"report.txt");
        File report=b.finish(),index=new File(b.dir,ReportBundle.INDEX_FILE);
        int offset;
        try(RandomAccessFile f=new RandomAccessFile(index,"rw")){
            assertEquals(0x4d525037,f.readInt());
            f.readUTF();f.readUTF();f.skipBytes(40);
            offset=(int)f.getFilePointer();
            f.writeInt(2);
        }
        assertThrows(IOException.class,()->ReportBundle.load(b.dir));
        byte[] data=Files.readAllBytes(index.toPath());
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(index))){
            out.writeInt(0x4d525035);
            out.write(data,4,offset-4);
            out.write(data,offset+44,data.length-offset-44);
        }
        assertTrue(ReportBundle.load(b.dir).verified);
        data=Files.readAllBytes(report.toPath());data[0]^=1;Files.write(report.toPath(),data);
        assertThrows(IOException.class,()->ReportBundle.load(b.dir));
    }
    @Test public void cacheRejectsSameLengthChangeAndMissingPrimary()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),65536);
        b.input(new ByteArrayInputStream(utf(MAIN)),"report.txt");
        File file=b.finish();
        assertTrue(ReportBundle.load(b.dir).verified);
        byte[] raw=Files.readAllBytes(file.toPath());raw[0]^=1;Files.write(file.toPath(),raw);
        assertThrows(IOException.class,()->ReportBundle.load(b.dir));
        Files.delete(file.toPath());
        assertThrows(IOException.class,()->ReportBundle.load(b.dir));
    }
    @Test public void distinctMainPointersRequireChoiceAndIsolateAttachments()throws Exception{
        Map<String,String> entries=new LinkedHashMap<>();
        for(String id:new String[]{"first","second"}){
            entries.put(id+"/main_entry.txt","dumpstate.txt");
            entries.put(id+"/dumpstate.txt",MAIN+id);
            entries.put(id+"/FS/data/anr/anr_1","ANR in demo."+id);
        }
        byte[] data=pack(entries);
        ReportBundle bundle=new ReportBundle(tmp.newFolder(),1<<20);
        bundle.input(new ByteArrayInputStream(data),"two.zip");
        assertThrows(BugReportFiles.Invalid.class,()->bundle.finish());
        assertThrows(InterruptedIOException.class,()->bundle.finish(options->-1));
        assertFalse(new File(bundle.dir,"report.txt").exists());
        File main=bundle.finish(options->{
            assertEquals(2,options.size());
            return options.get(0).name.startsWith("second/")?0:1;
        });
        assertArrayEquals(utf(MAIN+"second"),Files.readAllBytes(main.toPath()));
        ReportBundle loaded=ReportBundle.load(bundle.dir);
        assertEquals(2,loaded.distinctMains);
        assertEquals(0,loaded.duplicateMains);
        assertEquals(3,loaded.excludedSources);
        assertTrue(loaded.sources.stream().allMatch(src->src.name.startsWith("second/")));
        assertArrayEquals(utf("ANR in demo.second"),Files.readAllBytes(new File(bundle.dir,"FS/data/anr/anr_1").toPath()));
    }
    @Test public void sameContentOnlyOpensOnceAndNoSharedAttribution()throws Exception{
        for(boolean same:new boolean[]{true,false}){
            Map<String,String> entries=new LinkedHashMap<>();
            entries.put("bugreport-a.txt",MAIN);
            entries.put("bugreport-b.txt",same?MAIN:MAIN+"b");
            entries.put("extra.log","ANR in demo.unassigned");
            ReportBundle bundle=new ReportBundle(tmp.newFolder(),1<<20);
            bundle.input(new ByteArrayInputStream(pack(entries)),"both.zip");
            bundle.finish(options->{assertFalse(same);return 0;});
            ReportBundle result=ReportBundle.load(bundle.dir);
            assertEquals(same?2:1,result.sources.size());
            assertEquals(same?1:2,result.distinctMains);
            assertEquals(same?1:0,result.duplicateMains);
            assertEquals(same?1:2,result.excludedSources);
        }
    }
    @Test public void emptyPointerCannotFallThroughToAnotherDump()throws Exception{
        Map<String,String> entries=new LinkedHashMap<>();
        entries.put("main_entry.txt","");
        entries.put("other.txt",MAIN);
        assertThrows(BugReportFiles.Invalid.class,()->zip(entries));
    }
    @Test public void doesNotAcceptAmbiguousPointers()throws Exception{
        for(String value:new String[]{""," \nreport.txt","report.txt\nother.txt","report.txt\u0000"}){
            Map<String,String> files=new LinkedHashMap<>();
            files.put("main_entry.txt",value);files.put("report.txt",MAIN);files.put("other.txt",MAIN);
            assertThrows(BugReportFiles.Invalid.class,()->zip(files));
        }
    }
    @Test public void gzipByMagicAndCorruptTrailer()throws Exception{
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        try(GZIPOutputStream gzip=new GZIPOutputStream(raw)){gzip.write(utf(MAIN));}
        byte[] bytes=raw.toByteArray();
        ReportBundle ok=new ReportBundle(tmp.newFolder(),65536);
        ok.input(new ByteArrayInputStream(bytes),"data");ok.finish();assertTrue(ok.verified);
        ReportBundle small=new ReportBundle(tmp.newFolder(),16);
        assertThrows(IOException.class,()->small.input(new ByteArrayInputStream(bytes),"bugreport.txt.gz"));
        bytes[bytes.length-5]^=1;
        ReportBundle broken=new ReportBundle(tmp.newFolder(),65536);
        assertThrows(IOException.class,()->broken.input(new ByteArrayInputStream(bytes),"demo.gz"));
    }
    @Test public void bomlessUnicodePreservesReport()throws Exception{
        for(java.nio.charset.Charset charset:new java.nio.charset.Charset[]{StandardCharsets.UTF_16LE,StandardCharsets.UTF_16BE}){
            ReportBundle b=new ReportBundle(tmp.newFolder(),65536);
            b.input(new ByteArrayInputStream(MAIN.getBytes(charset)),"report.txt");
            assertArrayEquals(utf(MAIN),Files.readAllBytes(b.finish().toPath()));assertTrue(b.verified);
        }
        assertEquals(0,ReportBundle.byteOrder(new byte[512],512));
    }
    @Test public void largeVendorPaddingDoesNotChangeOffsetsOrSelectSidecar()throws Exception{
        Map<String,String> entries=new LinkedHashMap<>();
        String row=String.join("",Collections.nCopies(100,"a"))+"\u0000\u0000\u0000\u0000\u0000\n";
        String text=MAIN+String.join("",Collections.nCopies(16000,row))+"ANR in demo.vendor";
        entries.put("vendor.txt",text);
        entries.put("main_entry.txt","vendor.txt");
        entries.put("dumpstate_log.txt","am_low_memory: []");
        ReportBundle b=zip(entries);
        assertTrue(b.verified);
        ReportBundle.Source s=b.sources.get(0);
        assertEquals("vendor.txt",s.name);assertEquals(80000,s.evidence.padding);
        assertEquals(utf(text).length,s.bytes);
        assertTrue(b.context(s.evidence.lastOffset[0],s.evidence.lastLine[0]).contains("demo.vendor"));
    }
    @Test public void missingOrInvalidTargetNeverPromotesAnotherSource()throws Exception{
        for(String bad:new String[]{null,"","ANR in demo.fake","Build fingerprint: example\nsignal 11 (SIGSEGV)","binary\u0000blob"}){
            Map<String,String> entries=new LinkedHashMap<>();
            entries.put("main_entry.txt","report.txt");
            if(bad!=null)entries.put("report.txt",bad);
            entries.put("another.txt",MAIN);
            assertThrows(BugReportFiles.Invalid.class,()->zip(entries));
        }
        Map<String,String> entries=new LinkedHashMap<>();
        entries.put("bugreport-phone.txt","broken");entries.put("dumpstate_log.txt","ANR in demo.fake");
        assertThrows(BugReportFiles.Invalid.class,()->zip(entries));
    }
    @Test public void unrelatedArchiveRejectedAndStandaloneLogMarkedPartial()throws Exception{
        assertThrows(BugReportFiles.Invalid.class,()->zip(Collections.singletonMap("readme.txt","placeholder")));
        assertFalse(zip(Collections.singletonMap("events.log","ANR in demo.fake")).verified);
        ReportBundle b=new ReportBundle(tmp.newFolder(),65536);
        b.input(new ByteArrayInputStream(pack(Collections.singletonMap("events.log","ANR in demo.fake"))),"bugreport-phone.zip");
        assertThrows(BugReportFiles.Invalid.class,b::finish);
    }
    @Test public void malformedUtf8KeepsOtherEvidenceOnLine()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),65536);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(utf(MAIN+"FATAL EXCEPTION: bad "));out.write(255);
        b.input(new ByteArrayInputStream(out.toByteArray()),"dumpstate.txt");b.finish();
        assertTrue(b.verified);assertEquals(1,b.sources.get(0).evidence.damaged);
        assertEquals(2,b.sources.get(0).evidence.counts[2]);
    }
    private static byte[] wrapper(String name,byte[] content)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream out=new ZipOutputStream(bytes)){
            out.putNextEntry(new ZipEntry("unrelated.zip"));out.write(utf("not a zip"));out.closeEntry();
            out.putNextEntry(new ZipEntry(name));out.write(content);out.closeEntry();
            out.putNextEntry(new ZipEntry("after.log"));out.write(utf("am_low_memory: []"));out.closeEntry();
        }
        return bytes.toByteArray();
    }
    @Test public void originalPhoneBundleAndPartlyExtractedFolderFindSameMain()throws Exception{
        Map<String,String> entries=new LinkedHashMap<>();
        entries.put("main_entry.txt","bugreport-main.txt\n");
        entries.put("bugreport-main.txt",MAIN+"field\u0000value\nANR in demo.game");
        entries.put("FS/data/anr/anr_01","Input dispatching timed out");
        byte[] inner=pack(entries);
        String path="logs/BUGREPORT-phone model.ZIP";
        for(boolean folder:new boolean[]{false,true}){
            ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
            if(folder)b.file(path,new ByteArrayInputStream(inner),false);
            else b.input(new ByteArrayInputStream(wrapper(path,inner)),"phone.zip");
            assertArrayEquals(utf(MAIN+"field value\nANR in demo.game"),Files.readAllBytes(b.finish().toPath()));
            ReportBundle result=ReportBundle.load(b.dir);
            assertEquals(path+"!/bugreport-main.txt",result.sources.get(0).name);
            assertEquals(2,result.sources.get(0).evidence.counts[0]);
            assertTrue(new File(b.dir,"FS/data/anr/anr_01").isFile());
            if(!folder)assertTrue(result.sources.stream().anyMatch(s->s.name.equals("after.log")&&s.evidence.counts[3]==1));
        }
    }
    private static byte[] gzipText(String body)throws IOException{
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(GZIPOutputStream gzip=new GZIPOutputStream(buffer)){gzip.write(utf(body));}
        return buffer.toByteArray();
    }
    @Test public void vendorZipWithoutBugreportNameIsDiscovered()throws Exception{
        byte[] inner=pack(Collections.singletonMap("dumpstate.txt",MAIN));
        for(boolean folder:new boolean[]{true,false}){
            ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
            if(folder)b.file("vendor/2026.ZIP",new ByteArrayInputStream(inner),false);
            else b.input(new ByteArrayInputStream(wrapper("vendor/2026.ZIP",inner)),"export.zip");
            b.finish();
            ReportBundle checked=ReportBundle.load(b.dir);
            assertTrue(checked.verified);
            assertEquals("vendor/2026.ZIP!/dumpstate.txt",checked.sources.get(0).name);
        }
    }
    @Test public void encryptedAuxiliaryDoesNotMaskReadableMainButNamedReportIsRequired()throws Exception{
        byte[] data=pack(Collections.singletonMap("other.txt","auxiliary"));
        data[6]|=1;
        ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
        b.file("extra.zip",new ByteArrayInputStream(data),false);
        b.file("dumpstate.txt",new ByteArrayInputStream(utf(MAIN)),false);
        b.finish();
        assertTrue(b.verified);
        assertEquals(ReportBundle.UNREADABLE,b.sources.get(1).state);
        ReportBundle fail=new ReportBundle(tmp.newFolder(),1<<20);
        assertThrows(IOException.class,()->fail.file("bugreport.zip",new ByteArrayInputStream(data),false));
    }
    @Test public void nonReportZipNeverSuppliesFallbackEvidence()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
        byte[] other=pack(Collections.singletonMap("app.log","ANR in demo.game\n"));
        b.file("attachments.zip",new ByteArrayInputStream(other),false);
        assertThrows(IOException.class,b::finish);
    }
    @Test public void gzipReportBesideIndexedFolderRemainsSelectable()throws Exception{
        ReportBundle bundle=new ReportBundle(tmp.newFolder(),1<<20);
        bundle.file("one/main_entry.txt",new ByteArrayInputStream(utf("vendor.txt")),false);
        bundle.file("one/vendor.txt",new ByteArrayInputStream(utf(MAIN+"one")),false);
        bundle.file("two/dumpstate.txt.GZ",new ByteArrayInputStream(gzipText(MAIN+"two")),false);
        File selected=bundle.finish(options->{
            assertEquals(2,options.size());
            assertEquals("two/dumpstate.txt.GZ",options.get(1).name);
            return 1;
        });
        assertArrayEquals(utf(MAIN+"two"),Files.readAllBytes(selected.toPath()));
        assertEquals(2,ReportBundle.load(bundle.dir).excludedSources);
    }
    @Test public void compressedDumpInsideFolderOrArchive()throws Exception{
        byte[] encoded=gzipText(MAIN);
        String name="reports/dumpstate.txt.gz";
        for(boolean folder:new boolean[]{true,false}){
            ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
            if(folder)b.file(name,new ByteArrayInputStream(encoded),false);
            else b.input(new ByteArrayInputStream(wrapper(name,encoded)),"vendor.zip");
            assertArrayEquals(utf(MAIN),Files.readAllBytes(b.finish().toPath()));
            assertTrue(ReportBundle.load(b.dir).verified);
            assertEquals(name,b.sources.get(0).name);
        }
    }
    @Test public void compressedDumpChecksBudgetTrailerAndContent()throws Exception{
        String name="dumpstate.txt.gz";
        byte[] data=gzipText(MAIN);
        ReportBundle limited=new ReportBundle(tmp.newFolder(),data.length+utf(MAIN).length-1);
        assertThrows(IOException.class,()->limited.file(name,new ByteArrayInputStream(data),false));
        data[data.length-5]^=1;
        ReportBundle damaged=new ReportBundle(tmp.newFolder(),1<<20);
        assertThrows(IOException.class,()->damaged.file(name,new ByteArrayInputStream(data),false));
        ReportBundle invalid=new ReportBundle(tmp.newFolder(),1<<20);
        assertThrows(IOException.class,()->invalid.file(name,new ByteArrayInputStream(gzipText("ANR in demo.game")),false));
    }
    @Test public void invalidEmbeddedReportCannotSilentlyFallBackToOtherLogs()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
        byte[] invalid=wrapper("bugreport.zip",utf("broken"));
        assertThrows(IOException.class,()->b.input(new ByteArrayInputStream(invalid),"original.zip"));
    }
    @Test public void nestedArchivesShareBudgetAndBoundDepth()throws Exception{
        byte[] payload=pack(Collections.singletonMap("bugreport-main.txt",MAIN));
        ReportBundle b=new ReportBundle(tmp.newFolder(),payload.length+10);
        byte[] zipped=wrapper("bugreport.zip",payload);
        assertThrows(BugReportFiles.Invalid.class,()->b.input(new ByteArrayInputStream(zipped),"original.zip"));
        for(int i=0;i<4;i++)payload=wrapper("bugreport.zip",payload);
        ReportBundle deep=new ReportBundle(tmp.newFolder(),1<<20);
        ByteArrayInputStream stream=new ByteArrayInputStream(payload);
        assertThrows(BugReportFiles.Invalid.class,()->deep.input(stream,"original.zip"));
    }
    @Test public void contextUsesNormalizedBytePositionsNotCharacterIndexes()throws Exception{
        String data="名字\n"+String.join("",Collections.nCopies(70000,"z"))+"\n前\nANR in app.one\r\n後\nline\nhidden\nANR in app.two";
        ReportBundle b=zip(Collections.singletonMap("one.txt",data));
        ReportEvidence e=b.sources.get(0).evidence;
        String excerpt=b.context(e.firstOffset[0],e.firstLine[0]);
        assertTrue(excerpt.contains("▶ 4  ANR in app.one"));assertTrue(excerpt.contains("3  前"));
        assertFalse(excerpt.contains("hidden"));
        assertTrue(b.context(e.lastOffset[0],e.lastLine[0]).contains("▶ 8  ANR in app.two"));
        assertTrue(new File(b.dir,ReportBundle.INDEX_FILE).delete());
        assertThrows(IOException.class,()->b.context(0,1));
    }
    @Test public void rotatedUtf16LogsPreserveUnicodeAndCrashOwner()throws Exception{
        String content="== dumpstate: 2026-12-16 12:00:00\nro.product.model=測試機\nFATAL EXCEPTION: main\nAndroidRuntime: Process: demo.crash, PID: 9\n";
        for(java.nio.charset.Charset codec:Arrays.asList(StandardCharsets.UTF_16BE,StandardCharsets.UTF_16LE)){
            ReportBundle b=new ReportBundle(tmp.newFolder(),1<<20);
            b.file("events.log.1",new ByteArrayInputStream(("\ufeff"+content).getBytes(codec)),false);
            assertArrayEquals(utf(content),Files.readAllBytes(b.finish().toPath()));
            ReportEvidence e=ReportBundle.load(b.dir).sources.get(0).evidence;
            assertEquals("測試機",e.facts.get("ro.product.model"));
            assertEquals("2026-12-16 12:00:00",e.facts.get("captured"));
            assertEquals("demo.crash",e.owners[2]);
        }
    }
    @Test public void streamingLargeFileIncludesFinalUnterminatedLine()throws Exception{
        byte[] chunk=utf(String.join("",Collections.nCopies(1024,"12-16 00:00:01 I PackageManager: loading application resources\n")));
        ReportEvidence e=new ReportEvidence();
        for(int i=0;i<600;i++)e.read(chunk,chunk.length);
        byte[] last=utf("ANR in demo.hang");
        e.read(last,last.length);e.finish();
        assertEquals(614401,e.lines);assertEquals(e.lines,e.firstLine[0]);assertEquals(0,e.skipped);
    }
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static final String MAIN = "== dumpstate: 2026-12-16\n[ro.product.model]: [Demo]\n"+
            "MemTotal:    123456 kB\nCurrent Battery Service state:\n  temperature: 374\n"+
            "12-16 10:00:00.000  100  100 I am_anr: [0,123,com.example.demo,1,Hang]\n"+
            "12-16 10:00:01.200 123 123 E AndroidRuntime: FATAL EXCEPTION: main\n";
    static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static byte[] pack(Map<String,String> files)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream out=new ZipOutputStream(bytes)){
            for(Map.Entry<String,String> e:files.entrySet()){
                out.putNextEntry(new ZipEntry(e.getKey()));out.write(utf(e.getValue()));out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
    private ReportBundle zip(Map<String,String> files)throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),1L<<24);
        b.input(new ByteArrayInputStream(pack(files)),"wrong.extension");
        b.finish();return ReportBundle.load(b.dir);
    }
    @Test public void extractedAndCompressedGiveIdenticalEvidence()throws Exception{
        Map<String,String> files=new LinkedHashMap<>();
        files.put("nested/main_entry.txt","dumpstate.txt\r\n");
        files.put("nested/bugreport-decoy.txt",MAIN+MAIN);
        files.put("nested/dumpstate.txt",MAIN);
        files.put("nested/FS/data/anr/anr_01","Subject: Input dispatching timed out\n");
        files.put("nested/FS/data/tombstones/tombstone_00","signal 11 (SIGSEGV), code 1\n");
        files.put("nested/FS/data/tombstones/tombstone_01","signal 35 (unrelated)\n");
        files.put("nested/FS/data/tombstones/tombstone_02.pb","native data");
        files.put("nested/extra.LOG","java.lang.OutOfMemoryError\n");
        files.put("nested/other/extra.LOG","WATCHDOG KILLING SYSTEM PROCESS");
        files.put("nested/kernel.log","Kernel panic\n");
        ReportBundle a=zip(files), b=new ReportBundle(tmp.newFolder(),1L<<24);
        for(Map.Entry<String,String> f:files.entrySet())b.file(f.getKey(),new ByteArrayInputStream(utf(f.getValue())),false);
        b.finish();b=ReportBundle.load(b.dir);
        for(ReportBundle x:Arrays.asList(a,b)){
            assertArrayEquals(utf(MAIN),Files.readAllBytes(new File(x.dir,"report.txt").toPath()));
            assertTrue(new File(x.dir,"FS/data/anr/anr_01").isFile());
            assertTrue(new File(x.dir,"FS/data/tombstones/tombstone_00").isFile());
            assertFalse(new File(x.dir,"FS/data/tombstones/tombstone_02.pb").exists());
            assertEquals(files.size(),x.sources.size());
            ReportEvidence e=x.sources.get(0).evidence;
            assertEquals("Demo",e.facts.get("ro.product.model"));assertEquals("374",e.facts.get("battery.temperature"));
            assertEquals(1,e.counts[0]);assertEquals(6,e.firstLine[0]);assertEquals("com.example.demo",e.owners[0]);
            assertEquals("12-16 10:00:00.000",e.stamps[0]);assertEquals(1,e.counts[2]);
            long[] hits=new long[14];
            for(ReportBundle.Source s:x.sources)if(s.evidence!=null)
                for(int i=0;i<14;i++)hits[i]+=s.evidence.counts[i];
            for(int index:new int[]{5,6,7,11,13})assertEquals(1,hits[index]);
        }
    }
    @Test public void txtAndLogAreDetectedByContent()throws Exception{
        for(String name:new String[]{"report.txt","events.LOG","capture"}){
            ReportBundle b=new ReportBundle(tmp.newFolder(),utf(MAIN).length);
            b.input(new ByteArrayInputStream(utf(MAIN)),name);b.finish();
            assertTrue(b.sources.get(0).evidence.dump);
            assertEquals(7,b.sources.get(0).evidence.lines);
        }
    }
    @Test public void invalidPathsAndBinaryAreNeverPassedToReader()throws Exception{
        Map<String,String> files=new LinkedHashMap<>();
        files.put("../other.txt","bad");files.put("main_entry.txt","../other.txt");
        files.put("raw.log","binary\u0000content");files.put("safe.txt",MAIN);
        assertThrows(BugReportFiles.Invalid.class,()->zip(files));
        files.remove("main_entry.txt");
        ReportBundle b=zip(files);
        assertEquals("safe.txt",b.sources.get(0).name);
        assertFalse(new File(b.dir.getParent(),"other.txt").exists());
        assertEquals(1,b.sources.stream().filter(s->s.state==ReportBundle.BINARY).count());
        assertEquals(1,b.sources.stream().filter(s->s.state==ReportBundle.UNSAFE).count());
    }
    @Test public void boundedEvenForIgnoredZipData()throws Exception{
        ReportBundle b=new ReportBundle(tmp.newFolder(),2);
        byte[] zipped=pack(Collections.singletonMap("other.bin","123"));
        assertThrows(BugReportFiles.Invalid.class,()->b.input(new ByteArrayInputStream(zipped),"a"));
        assertThrows(BugReportFiles.Invalid.class,b::finish);
        Thread.currentThread().interrupt();
        try{assertThrows(InterruptedIOException.class,b::finish);}finally{Thread.interrupted();}
    }
    @Test public void eventWindowKeepsTimestampsAndMultipleProcesses()throws Exception{
        String text="12-01 00:00:01 ANR in demo.app\n12-01 00:00:03 ANR in demo.two\n12-01 00:00:04 ANR in demo.app\n";
        ReportEvidence e=zip(Collections.singletonMap("events.log",text)).sources.get(0).evidence;
        assertEquals(3,e.counts[0]);assertEquals(3,e.lastLine[0]);assertEquals("12-01 00:00:04",e.lastStamp[0]);
        assertEquals(2,e.affected.get("demo.app").intValue());assertEquals(1,e.affected.get("demo.two").intValue());
    }
    @Test public void skipLongLineWithoutMixingEvidence()throws Exception{
        String text=String.join("",Collections.nCopies(20000,"x"))+"FATAL EXCEPTION: secret\nANR in com.demo.one\n";
        ReportBundle b=zip(Collections.singletonMap("a.log",text));
        ReportEvidence e=b.sources.get(0).evidence;
        assertEquals(1,e.skipped);assertEquals(1,e.counts[0]);assertEquals(0,e.counts[2]);
        assertEquals(2,e.firstLine[0]);
    }
}
