package com.often591.modify;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Verify private-stage format and the bytes actually persisted by a selected document provider. */
final class VerifiedOutput {
    final long length;private final byte[] digest;
    private VerifiedOutput(long length,byte[] digest){this.length=length;this.digest=digest;}
    static void validate(File file,ConvertPolicy.Mode mode)throws IOException{
        long size=file.length();
        if(!file.isFile()||size<0||size>ConvertPolicy.MAX_INPUT_BYTES)throw new IOException("转换输出大小无效");
        byte[] header=new byte[12];int read=0;
        try(InputStream input=new FileInputStream(file)){
            while(read<header.length){int n=input.read(header,read,header.length-read);if(n<=0)break;read+=n;}
        }
        if(!header(mode,header,read,size))throw new IOException("转换引擎未产生符合目标格式的文件");
    }
    static boolean header(ConvertPolicy.Mode mode,byte[] data,int n,long size){
        if(mode==null||mode.folder()||data==null||n<0||n>data.length||size<n||size<0||size>ConvertPolicy.MAX_INPUT_BYTES)return false;
        switch(mode){
            case JPEG:return starts(data,n,0,0xff,0xd8,0xff);
            case PNG:return starts(data,n,0,0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a);
            case WEBP:return ascii(data,n,0,"RIFF")&&ascii(data,n,8,"WEBP");
            case IMAGE_PDF:return ascii(data,n,0,"%PDF-");
            case PDF_PNG:case PDF_JPEG:case FILE_ZIP:case ARCHIVE_ZIP:
                return starts(data,n,0,0x50,0x4b,3,4)||starts(data,n,0,0x50,0x4b,5,6);
            case AUDIO_WAV:return ascii(data,n,0,"RIFF")&&ascii(data,n,8,"WAVE");
            case AUDIO_M4A:case VIDEO_MP4:case AAC_96:case AAC_128:case AAC_192:case AAC_256:return ascii(data,n,4,"ftyp");
            case FILE_GZIP:return starts(data,n,0,0x1f,0x8b,8);
            case CSV_HTML:return ascii(data,n,0,"<!doctype");
            case BMP:return ascii(data,n,0,"BM");
            case ICO:return starts(data,n,0,0,0,1,0);
            case TEXT_UTF8:case DOCX_TEXT:case PPTX_TEXT:case JSON_CSV:case XLSX_CSV:return true;
            case TXT_PDF:case DOCX_PDF:case PPTX_PDF:case CSV_PDF:case XLSX_PDF:case PDF_MERGE:return ascii(data,n,0,"%PDF-");
            case TXT_DOCX:case CSV_XLSX:case JSONOBJ_XLSX:case PDF_SPLIT:case VIDEO_FRAMES:return starts(data,n,0,0x50,0x4b,3,4);
            case AUDIO_FLAC:return ascii(data,n,0,"fLaC");
            case VIDEO_GIF:return ascii(data,n,0,"GIF89a");
            case VIDEO_720:case VIDEO_480:return ascii(data,n,4,"ftyp");
            case XLSX_HTML:return ascii(data,n,0,"<!doctype");
            default:return size>0;
        }
    }
    private static boolean starts(byte[] data,int n,int offset,int... expected){
        if(offset+expected.length>n)return false;
        for(int i=0;i<expected.length;i++)if((data[offset+i]&255)!=expected[i])return false;return true;
    }
    private static boolean ascii(byte[] data,int n,int offset,String text){
        if(offset+text.length()>n)return false;
        for(int i=0;i<text.length();i++)if((data[offset+i]&255)!=text.charAt(i))return false;return true;
    }
    static VerifiedOutput write(InputStream stage,OutputStream output,long size,BooleanSupplier cancel,LongConsumer progress)throws IOException{
        if(output==null)throw new IOException("无法取得输出写入权限");
        return consume(stage,output,size,cancel,progress);
    }
    void verify(InputStream input,BooleanSupplier cancel,LongConsumer progress)throws IOException{
        if(!Arrays.equals(digest,consume(input,null,length,cancel,progress).digest))
            throw new IOException("保存文件与转换结果 SHA-256 不一致");
    }
    private static VerifiedOutput consume(InputStream in,OutputStream out,long size,BooleanSupplier cancel,LongConsumer progress)throws IOException{
        if(in==null||size<0||size>ConvertPolicy.MAX_INPUT_BYTES)throw new IOException("无法核实输出文件");
        MessageDigest digest;
        try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException error){throw new IllegalStateException(error);}
        long count=0;byte[] buffer=new byte[65536];
        while(count<size){
            check(cancel);int n=in.read(buffer,0,(int)Math.min(buffer.length,size-count));
            if(n<0)throw new EOFException("输出文件提前结束");
            if(n==0){int value=in.read();if(value<0)throw new EOFException("输出文件提前结束");buffer[0]=(byte)value;n=1;}
            check(cancel);digest.update(buffer,0,n);if(out!=null)out.write(buffer,0,n);
            count+=n;progress.accept(count);
        }
        check(cancel);
        if(in.read()!=-1)throw new IOException("输出文件长度与转换结果不同");
        check(cancel);return new VerifiedOutput(count,digest.digest());
    }
    private static void check(BooleanSupplier cancel)throws InterruptedIOException{
        if(cancel.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("已取消输出核对");
    }
}
