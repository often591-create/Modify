package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.file.Files;

public final class CapturePolicyTest {
    private static int assertions;
    private static void check(boolean value,String message) {
        assertions++; if (!value) throw new AssertionError(message);
    }
    private static byte[] box(int type,int payload) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeInt(8+payload); output.writeInt(type); output.write(new byte[payload]);
        return bytes.toByteArray();
    }
    private static byte[] combine(byte[]... values) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (byte[] value : values) bytes.write(value);
        return bytes.toByteArray();
    }
    private static boolean valid(File file,byte[] bytes) throws Exception {
        Files.write(file.toPath(),bytes); return CapturePolicy.finalizedMp4(file);
    }
    public static void main(String[] args) throws Exception {
        check(CapturePolicy.token("0123456789abcdef0123456789abcdef"),"valid nonce");
        for (String bad : new String[]{null,"","0".repeat(31),"0".repeat(33),"F".repeat(32),"../../../tmp/a"})
            check(!CapturePolicy.token(bad),"bad nonce rejected");
        check(CapturePolicy.seconds(1) && CapturePolicy.seconds(180),"inclusive duration bounds");
        check(!CapturePolicy.seconds(0) && !CapturePolicy.seconds(181) && !CapturePolicy.seconds(-1),"unbounded/invalid recording rejected");
        check(CapturePolicy.coordinate(1079,1080),"last pixel accepted");
        check(!CapturePolicy.coordinate(1080,1080),"off-screen pixel rejected");
        check(!CapturePolicy.coordinate(-1,1080),"negative coordinate rejected");
        check(!CapturePolicy.coordinate(0,0),"missing display rejected");
        check(!CapturePolicy.coordinate(0,Integer.MAX_VALUE),"absurd display rejected");
        check(CapturePolicy.swipeDuration(50) && CapturePolicy.swipeDuration(10000),"bounded swipe");
        check(!CapturePolicy.swipeDuration(0) && !CapturePolicy.swipeDuration(10001),"invalid swipe rejected");
        File file = File.createTempFile("modify-capture-policy-",".mp4");
        try {
            byte[] ftyp=box(0x66747970,8),moov=box(0x6d6f6f76,8),mdat=box(0x6d646174,16);
            check(valid(file,combine(ftyp,mdat,moov)),"finalized layout");
            check(valid(file,combine(ftyp,moov,mdat)),"fast start layout");
            check(!valid(file,combine(ftyp,mdat)),"terminated video without moov rejected");
            check(!valid(file,combine(ftyp,moov)),"empty video without mdat rejected");
            check(!valid(file,combine(ftyp,box(0x6d6f6f76,0),mdat)),"empty moov rejected");
            check(!valid(file,new byte[8]),"short input rejected");
            byte[] corrupt=combine(ftyp,mdat,moov); corrupt[0]=0x7f;
            check(!valid(file,corrupt),"oversized box rejected");
            check(!valid(file,combine(ftyp,mdat,moov,new byte[]{1})),"truncated trailing box rejected");
        } finally { file.delete(); }
        System.out.println("Capture policy regression checks passed: " + assertions);
    }
}
