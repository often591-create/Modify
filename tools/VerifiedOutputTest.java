package com.often591.modify;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
final class VerifiedOutputTest{
    static int n;
    interface Checked{void run()throws Exception;}
    static void check(boolean value){if(!value)throw new AssertionError("output case "+n);n++;}
    static void refuse(Checked op)throws Exception{try{op.run();throw new AssertionError("Expected refusal");}catch(IOException expected){n++;}}
    static void header(ConvertPolicy.Mode mode,byte[] bytes){check(VerifiedOutput.header(mode,bytes,bytes.length,bytes.length));check(!VerifiedOutput.header(mode,bytes,0,0));}
    static byte[] ascii(String value){return value.getBytes(StandardCharsets.US_ASCII);}
    public static void main(String[] args)throws Exception{
        header(ConvertPolicy.Mode.JPEG,new byte[]{(byte)0xff,(byte)0xd8,(byte)0xff});
        header(ConvertPolicy.Mode.PNG,new byte[]{(byte)0x89,0x50,0x4e,0x47,13,10,26,10});
        header(ConvertPolicy.Mode.WEBP,ascii("RIFF0000WEBP"));
        header(ConvertPolicy.Mode.IMAGE_PDF,ascii("%PDF-1.7"));
        for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.PDF_PNG,ConvertPolicy.Mode.PDF_JPEG,ConvertPolicy.Mode.FILE_ZIP,ConvertPolicy.Mode.ARCHIVE_ZIP}){
            header(mode,new byte[]{0x50,0x4b,3,4});check(VerifiedOutput.header(mode,new byte[]{0x50,0x4b,5,6},4,22));
        }
        header(ConvertPolicy.Mode.AUDIO_WAV,ascii("RIFF0000WAVE"));
        for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.AUDIO_M4A,ConvertPolicy.Mode.VIDEO_MP4,ConvertPolicy.Mode.AAC_96,ConvertPolicy.Mode.AAC_128,ConvertPolicy.Mode.AAC_192,ConvertPolicy.Mode.AAC_256})
            header(mode,ascii("0000ftyp"));
        header(ConvertPolicy.Mode.FILE_GZIP,new byte[]{0x1f,(byte)0x8b,8});
        header(ConvertPolicy.Mode.BMP,ascii("BM"));
        header(ConvertPolicy.Mode.ICO,new byte[]{0,0,1,0});
        check(!VerifiedOutput.header(ConvertPolicy.Mode.PNG,ascii("RIFF0000WEBP"),12,12));
        check(!VerifiedOutput.header(ConvertPolicy.Mode.ARCHIVE_EXTRACT,new byte[0],0,0));
        for(ConvertPolicy.Mode mode:new ConvertPolicy.Mode[]{ConvertPolicy.Mode.TEXT_UTF8,ConvertPolicy.Mode.JSON_CSV,ConvertPolicy.Mode.DOCX_TEXT,ConvertPolicy.Mode.PPTX_TEXT,ConvertPolicy.Mode.XLSX_CSV})
            check(VerifiedOutput.header(mode,new byte[0],0,0));
        byte[] bytes=new byte[200001];for(int i=0;i<bytes.length;i++)bytes[i]=(byte)i;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        VerifiedOutput saved=VerifiedOutput.write(new ByteArrayInputStream(bytes),out,bytes.length,()->false,p->{});
        check(Arrays.equals(bytes,out.toByteArray()));
        saved.verify(new ByteArrayInputStream(bytes),()->false,p->{});n++;
        for(int offset:new int[]{0,65535,65536,bytes.length-1}){
            byte[] modified=bytes.clone();modified[offset]^=1;
            refuse(()->saved.verify(new ByteArrayInputStream(modified),()->false,p->{}));
        }
        refuse(()->saved.verify(new ByteArrayInputStream(Arrays.copyOf(bytes,bytes.length-1)),()->false,p->{}));
        refuse(()->saved.verify(new ByteArrayInputStream(Arrays.copyOf(bytes,bytes.length+1)),()->false,p->{}));
        refuse(()->saved.verify(null,()->false,p->{}));
        AtomicBoolean cancelled=new AtomicBoolean();
        refuse(()->saved.verify(new ByteArrayInputStream(bytes),cancelled::get,p->cancelled.set(true)));
        refuse(()->VerifiedOutput.write(new ByteArrayInputStream(bytes),null,bytes.length,()->false,p->{}));
        VerifiedOutput zero=VerifiedOutput.write(new ByteArrayInputStream(new byte[0]),new ByteArrayOutputStream(),0,()->false,p->{});
        zero.verify(new ByteArrayInputStream(new byte[0]),()->false,p->{});n++;
        refuse(()->zero.verify(new ByteArrayInputStream(new byte[]{1}),()->false,p->{}));
        System.out.println("VerifiedOutput: "+n+" format, corruption, truncation, extra bytes and cancellation checks passed");
    }
}
