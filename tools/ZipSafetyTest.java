package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Run with -Xmx64m: malicious ZIPs must be rejected before ZipFile metadata allocation. */
public final class ZipSafetyTest {
    private static int checks;
    private static ByteBuffer b(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static void rejected(File file, String message) throws Exception {
        checks++;
        try { ZipSafety.check(file); }
        catch (IOException expected) {
            if (message != null && !expected.getMessage().contains(message))
                throw new AssertionError("Wrong rejection for " + file + ": " + expected, expected);
            return;
        }
        throw new AssertionError("Unsafe ZIP accepted: " + file);
    }
    private static void accepted(File file) throws Exception { ZipSafety.check(file); checks++; }
    private static byte[] name(int length, int index) {
        byte[] name = new byte[length]; Arrays.fill(name, (byte)'a');
        byte[] suffix = ("-" + index + ".txt").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(suffix, 0, name, length - suffix.length, suffix.length); return name;
    }
    private static void local(RandomAccessFile out, byte[] name) throws Exception {
        out.write(b(30).putInt(0x04034b50).putShort((short)20).putShort((short)0).putShort((short)0)
                .putInt(0).putInt(0).putInt(0).putInt(0).putShort((short)name.length).putShort((short)0).array());
        out.write(name);
    }
    private static void central(RandomAccessFile out, byte[] name, long offset, boolean zip64) throws Exception {
        out.write(b(46).putInt(0x02014b50).putShort((short)45).putShort((short)45).putShort((short)0).putShort((short)0)
                .putInt(0).putInt(0).putInt(0).putInt(0).putShort((short)name.length).putShort((short)(zip64?12:0))
                .putShort((short)0).putShort((short)0).putShort((short)0).putInt(0).putInt(zip64?-1:(int)offset).array());
        out.write(name);
        if (zip64) out.write(b(12).putShort((short)1).putShort((short)8).putLong(offset).array());
    }
    private static void end(RandomAccessFile out, int count, long size, long offset, boolean zip64) throws Exception {
        if (zip64) {
            long zip64At = out.getFilePointer();
            out.write(b(56).putInt(0x06064b50).putLong(44).putShort((short)45).putShort((short)45)
                    .putInt(0).putInt(0).putLong(count).putLong(count).putLong(size).putLong(offset).array());
            out.write(b(20).putInt(0x07064b50).putInt(0).putLong(zip64At).putInt(1).array());
        }
        out.write(b(22).putInt(0x06054b50).putShort((short)0).putShort((short)0)
                .putShort((short)(zip64?65535:count)).putShort((short)(zip64?65535:count))
                .putInt(zip64?-1:(int)size).putInt(zip64?-1:(int)offset).putShort((short)0).array());
    }
    private static File namesArchive(Path dir, String file, int count, int nameLength) throws Exception {
        File result = dir.resolve(file).toFile();
        try (RandomAccessFile out = new RandomAccessFile(result, "rw")) {
            long[] offsets = new long[count];
            for (int i=0;i<count;i++) { offsets[i]=out.getFilePointer(); local(out,name(nameLength,i)); }
            long cen=out.getFilePointer();
            for (int i=0;i<count;i++) central(out,name(nameLength,i),offsets[i],false);
            end(out,count,out.getFilePointer()-cen,cen,false);
        }
        return result;
    }
    private static File zip64(Path dir, String name, long localOffset) throws Exception {
        File result=dir.resolve(name).toFile();
        try (RandomAccessFile out=new RandomAccessFile(result,"rw")) {
            out.seek(localOffset); local(out,new byte[]{'x'}); long cen=out.getFilePointer();
            central(out,new byte[]{'x'},localOffset,true); end(out,1,out.getFilePointer()-cen,cen,true);
        }
        return result;
    }
    private static void patch16(File f,long offset,int value) throws Exception {
        try (RandomAccessFile out=new RandomAccessFile(f,"rw")) { out.seek(offset);out.write(b(2).putShort((short)value).array()); }
    }
    private static void patch32(File f,long offset,long value) throws Exception {
        try (RandomAccessFile out=new RandomAccessFile(f,"rw")) { out.seek(offset);out.write(b(4).putInt((int)value).array()); }
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("modify-zip-safety-");
        try {
            File normal=dir.resolve("normal.zip").toFile();
            try (ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(normal.toPath()))) {
                out.putNextEntry(new ZipEntry("folder/base.apk"));out.write(new byte[]{1,2,3});out.closeEntry();
                out.setComment("合法 ZIP 注释");
            }
            accepted(normal);
            File empty=dir.resolve("empty.zip").toFile();
            try (ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(empty.toPath()))) {}
            accepted(empty);
            accepted(namesArchive(dir,"reasonable.zip",100,100));

            File oversized=namesArchive(dir,"large-central.zip",10000,4000);
            check(oversized.length()>80_000_000,"Proof archive unexpectedly small");
            rejected(oversized,"16 MiB");
            File hugeNames=namesArchive(dir,"name-budget.zip",400,3000);rejected(hugeNames,"1 MiB");
            File tooMany=namesArchive(dir,"entry-budget.zip",10001,20);rejected(tooMany,"10000");

            File standard64=zip64(dir,"small64.zip",0);accepted(standard64);
            try (ZipFile zip=new ZipFile(standard64)) { check(zip.getEntry("x")!=null,"ZIP64 fixture invalid"); }
            // Sparse file tests true 64-bit offsets without allocating or reading 4 GiB.
            File sparse64=zip64(dir,"large-offset64.zip",0x100000000L+4096);accepted(sparse64);
            try (ZipFile zip=new ZipFile(sparse64)) { check(zip.getEntry("x")!=null,"Large-offset ZIP64 fixture invalid"); }
            File missing64=zip64(dir,"missing-locator.zip",0);patch32(missing64,missing64.length()-42,0);rejected(missing64,"定位");
            File wrong64=zip64(dir,"wrong64.zip",0);patch32(wrong64,wrong64.length()-42+16,2);rejected(wrong64,"分卷");
            File inconsistent64=zip64(dir,"inconsistent64.zip",0);patch16(inconsistent64,inconsistent64.length()-22+10,2);rejected(inconsistent64,"不一致");
            File multi=namesArchive(dir,"multidisk.zip",1,20);patch16(multi,multi.length()-22+4,1);rejected(multi,"分卷");
            File extra=namesArchive(dir,"extra-entry.zip",2,20);patch16(extra,extra.length()-22+8,1);patch16(extra,extra.length()-22+10,1);rejected(extra,null);
            File badLocal=namesArchive(dir,"bad-local.zip",1,20);patch32(badLocal,0,0);rejected(badLocal,"本地条目签名");
            File trailing=namesArchive(dir,"trailing.zip",1,20);
            try (RandomAccessFile out=new RandomAccessFile(trailing,"rw")) {out.seek(out.length());out.write(1);}rejected(trailing,"尾随");
            File shortFile=dir.resolve("short.zip").toFile();Files.write(shortFile.toPath(),new byte[8]);rejected(shortFile,null);
            if (args.length>0) accepted(new File(args[0]));
            System.out.println("ZipSafetyTest: "+checks+" metadata bounds / ZIP64 checks passed");
        } finally {
            try (java.util.stream.Stream<Path> files=Files.walk(dir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});
            }
        }
    }
}
