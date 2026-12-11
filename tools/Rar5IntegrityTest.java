package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;

/** Independent streaming/header regressions for the libarchive stored RAR5 CRC gap. */
public final class Rar5IntegrityTest {
    private static int checks;
    private interface Action { void run() throws Exception; }
    private static void check(boolean condition) { checks++; if (!condition) throw new AssertionError("check " + checks); }
    private static void reject(Action action, String message) throws Exception {
        checks++;
        try { action.run(); }
        catch (IOException expected) {
            if (message != null && (expected.getMessage() == null || !expected.getMessage().contains(message))) throw expected;
            return;
        }
        throw new AssertionError("Accepted invalid RAR5: " + message);
    }
    private static void append(ByteArrayOutputStream out, byte[] data) { out.write(data, 0, data.length); }
    private static void le32(ByteArrayOutputStream out, long value) { for (int i=0;i<4;i++) out.write((int)(value >>> (8*i)) & 255); }
    private static void variable(ByteArrayOutputStream out, long value) {
        do { int next=(int)(value & 127); value >>>=7; out.write(value == 0 ? next : next | 128); } while(value != 0);
    }
    private static long crc(byte[] data) { CRC32 crc=new CRC32();crc.update(data);return crc.getValue(); }
    private static byte[] header(byte[] data) {
        ByteArrayOutputStream body=new ByteArrayOutputStream();variable(body,data.length);append(body,data);
        ByteArrayOutputStream out=new ByteArrayOutputStream();le32(out,crc(body.toByteArray()));append(out,body.toByteArray());return out.toByteArray();
    }
    private static byte[] record(String name, byte[] payload, long size, long crc, boolean directory, int extraFlags) {
        ByteArrayOutputStream body=new ByteArrayOutputStream();
        variable(body,2);variable(body,2|extraFlags);variable(body,payload.length);
        variable(body,(directory?1:0)|(crc>=0?4:0));variable(body,size);variable(body,directory?040755:0100644);
        if(crc>=0)le32(body,crc);
        variable(body,0);variable(body,1);byte[] filename=name.getBytes(StandardCharsets.UTF_8);variable(body,filename.length);append(body,filename);
        ByteArrayOutputStream out=new ByteArrayOutputStream();append(out,header(body.toByteArray()));append(out,payload);return out.toByteArray();
    }
    private static byte[] archive(byte[]... records) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();append(out,new byte[]{'R','a','r','!',26,7,1,0});
        append(out,header(new byte[]{1,0,0}));for(byte[] record:records)append(out,record);append(out,header(new byte[]{5,0,0}));return out.toByteArray();
    }
    private static Rar5Integrity index(File file, byte[] bytes) throws Exception { Files.write(file.toPath(),bytes);return Rar5Integrity.read(file); }
    private static void verify(Rar5Integrity index, String name, byte[] bytes, boolean directory) throws Exception {
        index.begin(name,bytes.length,directory);
        int split=bytes.length/2;index.update(bytes,0,split);index.update(bytes,split,bytes.length-split);
        index.finishEntry();index.finishArchive();checks++;
    }
    public static void main(String[] args) throws Exception {
        File file=Files.createTempFile("modify-rar5-crc-",".rar").toFile();
        byte[] payload="signed apk bytes".getBytes(StandardCharsets.UTF_8);
        byte[] valid=archive(record("base.apk",payload,payload.length,crc(payload),false,0));
        try {
            verify(index(file,valid),"base.apk",payload,false);
            Rar5Integrity corrupt=index(file,valid);corrupt.begin("base.apk",payload.length,false);
            byte[] damage=payload.clone();damage[3]^=0x55;corrupt.update(damage,0,damage.length);
            reject(corrupt::finishEntry,"CRC");
            byte[] zero={(byte)0x9d,0x0a,(byte)0xd9,0x6d};check(crc(zero)==0);
            byte[] zeroArchive=archive(record("zero.apk",zero,zero.length,0,false,0));
            verify(index(file,zeroArchive),"zero.apk",zero,false);
            Rar5Integrity zeroBad=index(file,zeroArchive);zeroBad.begin("zero.apk",zero.length,false);
            byte[] changed=zero.clone();changed[0]^=1;zeroBad.update(changed,0,changed.length);
            reject(zeroBad::finishEntry,"CRC");
            byte[] headerCorrupt=valid.clone();headerCorrupt[16]^=1;
            reject(()->index(file,headerCorrupt),"文件头 CRC");
            reject(()->index(file,Arrays.copyOf(valid,valid.length-1)),null);
            reject(()->index(file,Arrays.copyOf(valid,valid.length-8)),"未完整结束");
            reject(()->index(file,archive(record("base.apk",payload,payload.length,-1,false,0))),"缺少可验证");
            reject(()->index(file,archive(record("base.apk",payload,ArchivePolicy.MAX_SOURCE+1,crc(payload),false,0))),"过大");
            ByteArrayOutputStream oversizedData=new ByteArrayOutputStream();variable(oversizedData,2);variable(oversizedData,2);variable(oversizedData,Long.MAX_VALUE);
            reject(()->index(file,archive(header(oversizedData.toByteArray()))),"数据越界");
            verify(index(file,archive(record("empty",new byte[0],0,-1,false,0))),"empty",new byte[0],false);
            verify(index(file,archive(record("folder/",new byte[0],0,-1,true,0))),"folder/",new byte[0],true);
            reject(()->index(file,archive(record("../base.apk",payload,payload.length,crc(payload),false,0))),"路径");
            reject(()->index(file,archive(record("base.apk",payload,payload.length,crc(payload),false,8))),"分卷");
            byte[] rec=record("base.apk",payload,payload.length,crc(payload),false,0);
            reject(()->index(file,archive(rec,rec)),"重复");
            Rar5Integrity skipped=index(file,valid);skipped.begin("base.apk",payload.length,false);
            reject(skipped::beforeNext,"完整读取");
            Rar5Integrity shortRead=index(file,valid);shortRead.begin("base.apk",payload.length,false);shortRead.update(payload,0,1);
            reject(shortRead::finishEntry,"不完整");
            Rar5Integrity tooMuch=index(file,valid);tooMuch.begin("base.apk",payload.length,false);
            reject(()->tooMuch.update(new byte[payload.length+1],0,payload.length+1),"超出");
            reject(()->index(file,valid).begin("different.apk",payload.length,false),"不一致");
            reject(()->index(file,valid).begin("base.apk",payload.length+1,false),"不一致");
            reject(()->index(file,valid).finishArchive(),"部分条目");
            byte[] official=Base64.getMimeDecoder().decode(Files.readAllBytes(Paths.get("app/src/androidTest/assets/archive-fixtures/test_read_format_rar5_compressed.rar.b64")));
            index(file,official);checks++;
        } finally { file.delete(); }
        System.out.println("Rar5IntegrityTest: "+checks+" header/streaming CRC checks passed");
    }
}
