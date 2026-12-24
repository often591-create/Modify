package com.often591.modify;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Offline SAF-based conversion; no arbitrary filesystem access or Shizuku. */
final class ConvertEngine {
    interface Progress { void update(int done,int total,String step); }
    private final Context app;
    private final AtomicBoolean cancelled;
    private final Progress progress;
    private final ArrayList<File> temporary=new ArrayList<>();
    private final ArrayList<String> names=new ArrayList<>();
    private ConvertEngine(Context app,AtomicBoolean cancelled,Progress progress){
        this.app=app.getApplicationContext();this.cancelled=cancelled;this.progress=progress;
    }
    static ConvertPolicy.Report run(Context context,List<Uri> inputs,Uri output,ConvertPolicy.Mode mode,
                    AtomicBoolean cancelled,Progress progress,AtomicBoolean written) throws IOException {
        ConvertPolicy.validate(mode,inputs.size());
        if(output==null||!"content".equals(output.getScheme())) throw new IOException("输出必须通过 Android 文档选择器指定");
        if(inputs.contains(output))throw new IOException("不能用原文件作为输出位置");
        ConvertEngine engine=new ConvertEngine(context,cancelled,progress);
        try{return engine.convert(inputs,output,mode,written);}finally{engine.cleanup();}
    }
    private void check() throws InterruptedIOException {
        if(cancelled.get()||Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消转换，保存位置可能保留不完整文件");
    }
    private void notifyProgress(int done,int total,String step){
        progress.update(done,total,step);
    }
    private File copyInput(Uri uri,int index,long budget) throws IOException {
        check();
        if(budget<=0)throw new IOException("单次输入总量超过 1 GiB");
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("只接受文档选择器授权的本地文件");
        File file=File.createTempFile("modify-convert-"+index+"-", ".input",app.getCacheDir());
        temporary.add(file);
        names.add(ExtendedConvert.displayName(app,uri,index));
        long copied=0;
        try(InputStream input=app.getContentResolver().openInputStream(uri);
            OutputStream output=new FileOutputStream(file)){
            if(input==null)throw new IOException("未取得读取授权");
            byte[] buffer=new byte[65536];
            for(int n;(n=input.read(buffer))!=-1;){
                check();
                if(n==0)throw new IOException("读取无进展");
                if(!ConvertPolicy.fitsInputChunk(copied,n,budget))throw new IOException("单次输入总量超过 1 GiB");
                copied+=n;
                if(app.getCacheDir().getUsableSpace()<n+32L*1024*1024)throw new IOException("暂存空间不足");
                output.write(buffer,0,n);
            }
        }
        if(copied==0)throw new IOException("输入文件为空");
        return file;
    }
    /** Package-private seam for emulator round-trip tests; never exposed by intents. */
    static void convertLocalForTest(Context context,List<File> files,OutputStream output,
            ConvertPolicy.Mode mode,AtomicBoolean cancel,Progress progress) throws IOException {
        ConvertPolicy.validate(mode,files.size());
        ConvertEngine engine=new ConvertEngine(context,cancel,progress);
        try {
            List<File> prepared=engine.preparePdf(files,mode);
            engine.validateSources(prepared,mode);
            engine.writeFiles(prepared,output,mode);
        } finally {engine.cleanup();}
    }
    private ConvertPolicy.Report convert(List<Uri> inputs,Uri output,ConvertPolicy.Mode mode,AtomicBoolean written) throws IOException {
        ConvertPolicy.validate(mode,inputs.size());
        ArrayList<File> files=new ArrayList<>();
        long sourceBytes=0;
        for(int i=0;i<inputs.size();i++){
            notifyProgress(i,inputs.size(),"读取文件 "+(i+1)+"/"+inputs.size());
            File file=copyInput(inputs.get(i),i,ConvertPolicy.MAX_INPUT_BYTES-sourceBytes);
            sourceBytes+=file.length();
            if(sourceBytes>ConvertPolicy.MAX_INPUT_BYTES)throw new IOException("单次输入总量超过 1 GiB");
            files.add(file);
        }
        check();
        // Inspect the source before opening/truncating the target SAF document.
        files=new ArrayList<>(preparePdf(files,mode));
        validateSources(files,mode);
        // Finish conversion in private cache before opening the user-selected output.
        File stage=File.createTempFile("modify-convert-output-",mode.suffix,app.getCacheDir());
        temporary.add(stage);
        if(mode.media()) ExtendedConvert.media(app,files.get(0),stage,mode,cancelled,progress);
        else try(OutputStream out=ExtendedConvert.boundedOutput(stage)){
            writeFiles(files,out,mode);
            check();out.flush();
        }
        check();
        VerifiedOutput.validate(stage,mode);
        final long size=stage.length();
        notifyProgress(0,1000,"保存转换结果");
        check();
        written.set(true); // The selected document may now be truncated.
        VerifiedOutput saved;
        try(InputStream in=new FileInputStream(stage);
            OutputStream out=app.getContentResolver().openOutputStream(output,"wt")){
            saved=VerifiedOutput.write(in,out,size,cancelled::get,n->
                    notifyProgress((int)Math.min(1000,n*1000/Math.max(1,size)),1000,"保存转换结果"));
            out.flush();check();
        }
        check();
        notifyProgress(0,1000,"读取并核对已保存文件");
        try(InputStream in=app.getContentResolver().openInputStream(output)){
            saved.verify(in,cancelled::get,n->
                    notifyProgress((int)Math.min(1000,n*1000/Math.max(1,size)),1000,"读取并核对已保存文件"));
        }catch(Exception failure){
            throw new IOException("保存文件未通过 SHA-256／长度回读验证："+failure.getMessage(),failure);
        }
        check();
        notifyProgress(1,1,"转换、保存及回读验证完成");
        return new ConvertPolicy.Report(sourceBytes,saved.length,1);
    }
    private List<File> preparePdf(List<File> files,ConvertPolicy.Mode mode)throws IOException {
        if(!mode.pdfInput)return files;
        File source=files.get(0);
        try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer pdf=new PdfRenderer(fd)){
            return files;
        }catch(SecurityException protectedPdf){
            // PdfRenderer reports a password-protected PDF this way, not as an IOException.
            throw new IOException("此 PDF 受密码保护，无法转换",protectedPdf);
        }catch(IOException unsupported){
            check();
            if(source.length()>64L*1024*1024)throw new IOException("旧版 Android 无法读取此 PDF，兼容修复仅支持 64 MiB 以内",unsupported);
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(app);
            File normalized=File.createTempFile("modify-pdf-compatible-",".pdf",app.getCacheDir());
            temporary.add(normalized);
            com.tom_roush.pdfbox.io.MemoryUsageSetting memory=com.tom_roush.pdfbox.io.MemoryUsageSetting.setupMixed(16L*1024*1024,128L*1024*1024);
            memory.setTempDir(app.getCacheDir());
            try(com.tom_roush.pdfbox.pdmodel.PDDocument document=com.tom_roush.pdfbox.pdmodel.PDDocument.load(source,memory)){
                if(document.isEncrypted())throw new IOException("不支持加密 PDF");
                if(document.getNumberOfPages()<1||document.getNumberOfPages()>ConvertPolicy.MAX_PAGES)throw new IOException("PDF 页数必须在 1–100 页");
                check();notifyProgress(0,-1,"正在生成兼容 PDF");
                try(OutputStream out=ExtendedConvert.boundedOutput(normalized)){document.save(out);}
                check();return Collections.singletonList(normalized);
            }catch(RuntimeException|OutOfMemoryError failure){throw new IOException("PDF 兼容解析失败",failure);}
        }
    }
    private void validateSources(List<File> files,ConvertPolicy.Mode mode) throws IOException{
        if(mode.extended())return;
        if(mode.pdfInput){
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(files.get(0),ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer pdf=new PdfRenderer(fd)) {
                if(pdf.getPageCount()<1||pdf.getPageCount()>ConvertPolicy.MAX_PAGES)
                    throw new IOException("PDF 页数必须在 1–100 页");
            }catch(IOException|RuntimeException e){throw new IOException("无法读取此 PDF：这台手机的系统自带 PDF 渲染器不支持它（旧版 Android 的限制），或 PDF 受到保护",e);}
        }else{
            for(File file:files){BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(file.getAbsolutePath(),opts);
                if(opts.outWidth<1||opts.outHeight<1)throw new IOException("文件不是 Android 可解码的图片");
                ConvertPolicy.sample(opts.outWidth,opts.outHeight);
            }
        }
    }
    private void writeFiles(List<File> files,OutputStream out,ConvertPolicy.Mode mode) throws IOException {
        try {
            if(mode.extended())ExtendedConvert.convert(app,files,names,out,mode,cancelled,progress);
            else if(mode.pdfInput)pdfImages(files.get(0),out,mode);
            else if(mode==ConvertPolicy.Mode.IMAGE_PDF)imagesPdf(files,out);
            else imageFile(files.get(0),out,mode);
            check();out.flush();
        }catch(OutOfMemoryError e){throw new IOException("图片解码时内存不足，请使用更小的文件",e);}
    }
    private Bitmap decode(File file) throws IOException{
        check();
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
        if(bounds.outWidth<1||bounds.outHeight<1)throw new IOException("不是 Android 可解码的图片");
        BitmapFactory.Options settings=new BitmapFactory.Options();
        settings.inSampleSize=ConvertPolicy.sample(bounds.outWidth,bounds.outHeight);
        settings.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap bitmap=BitmapFactory.decodeFile(file.getAbsolutePath(),settings);
        if(bitmap==null)throw new IOException("无法解码图片");
        try{
            ExifInterface exif=new ExifInterface(file.getAbsolutePath());
            int orientation=exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix=new Matrix();
            switch(orientation){
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:matrix.setScale(-1,1);break;
                case ExifInterface.ORIENTATION_ROTATE_180:matrix.setRotate(180);break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:matrix.setScale(1,-1);break;
                case ExifInterface.ORIENTATION_TRANSPOSE:matrix.setRotate(90);matrix.postScale(-1,1);break;
                case ExifInterface.ORIENTATION_ROTATE_90:matrix.setRotate(90);break;
                case ExifInterface.ORIENTATION_TRANSVERSE:matrix.setRotate(270);matrix.postScale(-1,1);break;
                case ExifInterface.ORIENTATION_ROTATE_270:matrix.setRotate(270);break;
                default:return bitmap;
            }
            Bitmap rotated=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
            if(rotated!=bitmap)bitmap.recycle();
            return rotated;
        }catch(IOException ignored){return bitmap;}
    }
    private static Bitmap opaque(Bitmap source){
        Bitmap result=Bitmap.createBitmap(source.getWidth(),source.getHeight(),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(result);canvas.drawColor(Color.WHITE);canvas.drawBitmap(source,0,0,null);
        return result;
    }
    private static void encode(Bitmap image,OutputStream out,Bitmap.CompressFormat format)throws IOException{
        if(!image.compress(format,format==Bitmap.CompressFormat.PNG?100:88,out))
            throw new IOException("图片编码器返回失败");
    }
    private void imageFile(File file,OutputStream out,ConvertPolicy.Mode mode)throws IOException{
        Bitmap bitmap=decode(file),use=bitmap;
        try{
            check();notifyProgress(0,1,"正在转换图片");
            if(mode==ConvertPolicy.Mode.BMP){writeBmp(bitmap,out);notifyProgress(1,1,"图片转换完成");return;}
            if(mode==ConvertPolicy.Mode.ICO){writeIco(bitmap,out);notifyProgress(1,1,"图片转换完成");return;}
            Bitmap.CompressFormat format=mode==ConvertPolicy.Mode.JPEG?Bitmap.CompressFormat.JPEG
                    :mode==ConvertPolicy.Mode.PNG?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.WEBP;
            if(mode==ConvertPolicy.Mode.JPEG)use=opaque(bitmap);
            encode(use,out,format);notifyProgress(1,1,"图片转换完成");
        }finally{if(use!=bitmap)use.recycle();bitmap.recycle();}
    }
    private static void le(OutputStream out,int value,int bytes)throws IOException{
        for(int i=0;i<bytes;i++)out.write(value >>> (8*i));
    }
    private void writeBmp(Bitmap bitmap,OutputStream out)throws IOException{
        int w=bitmap.getWidth(),h=bitmap.getHeight(),stride=(w*3+3)&~3;
        int size=stride*h;
        out.write('B');out.write('M');le(out,54+size,4);le(out,0,4);le(out,54,4);
        le(out,40,4);le(out,w,4);le(out,h,4);le(out,1,2);le(out,24,2);
        le(out,0,4);le(out,size,4);le(out,2835,4);le(out,2835,4);le(out,0,4);le(out,0,4);
        int[] pixels=new int[w];byte[] row=new byte[stride];
        for(int y=h-1;y>=0;y--){
            check();bitmap.getPixels(pixels,0,w,0,y,w,1);
            for(int x=0;x<w;x++){
                int p=pixels[x],a=p>>>24;
                for(int c=0;c<3;c++){int v=(p>>>(8*c))&255;row[x*3+c]=(byte)((v*a+255*(255-a)+127)/255);}
            }
            out.write(row);
        }
    }
    private void writeIco(Bitmap bitmap,OutputStream out)throws IOException{
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        double scale=Math.min(1d,256d/Math.max(w,h));
        int width=Math.max(1,(int)Math.round(w*scale)),height=Math.max(1,(int)Math.round(h*scale));
        Bitmap icon=Bitmap.createScaledBitmap(bitmap,width,height,true);
        try{
            check();ByteArrayOutputStream png=new ByteArrayOutputStream();
            encode(icon,png,Bitmap.CompressFormat.PNG);check();
            le(out,0,2);le(out,1,2);le(out,1,2);
            out.write(width==256?0:width);out.write(height==256?0:height);
            out.write(0);out.write(0);le(out,1,2);le(out,32,2);le(out,png.size(),4);le(out,22,4);
            png.writeTo(out);
        }finally{if(icon!=bitmap)icon.recycle();}
    }
    private void imagesPdf(List<File> files,OutputStream out)throws IOException{
        PdfDocument document=new PdfDocument();
        try{
            for(int i=0;i<files.size();i++){
                check();Bitmap bitmap=decode(files.get(i));
                try{
                    // A4 at PDF points. Scale to fit; never stretch or crop.
                    PdfDocument.PageInfo info=new PdfDocument.PageInfo.Builder(595,842,i+1).create();
                    PdfDocument.Page page=document.startPage(info);
                    Canvas canvas=page.getCanvas();canvas.drawColor(Color.WHITE);
                    float scale=Math.min(555f/bitmap.getWidth(),802f/bitmap.getHeight());
                    float width=bitmap.getWidth()*scale,height=bitmap.getHeight()*scale;
                    float x=(595-width)/2,y=(842-height)/2;
                    canvas.drawBitmap(bitmap,null,new android.graphics.RectF(x,y,x+width,y+height),new Paint(Paint.FILTER_BITMAP_FLAG));
                    document.finishPage(page);
                }finally{bitmap.recycle();}
                notifyProgress(i+1,files.size(),"排版 PDF "+(i+1)+"/"+files.size());
            }
            check();document.writeTo(out);
        }finally{document.close();}
    }
    private void pdfImages(File file,OutputStream out,ConvertPolicy.Mode mode)throws IOException{
        try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer pdf=new PdfRenderer(fd);
            ZipOutputStream zip=new ZipOutputStream(new FilterOutputStream(out){
                @Override public void close() throws IOException { flush(); }
                // FilterOutputStream would otherwise forward every byte separately.
                @Override public void write(byte[] b,int off,int len) throws IOException { out.write(b,off,len); }
            })){
            int pages=pdf.getPageCount();
            if(pages<1||pages>ConvertPolicy.MAX_PAGES)throw new IOException("PDF 页数必须在 1–100 页");
            for(int i=0;i<pages;i++){
                check();
                try(PdfRenderer.Page page=pdf.openPage(i)){
                    // At most 2x native PDF dimensions and 16 MP decoded per page.
                    int w=page.getWidth(),h=page.getHeight();
                    if(w<1||h<1)throw new IOException("PDF 页面尺寸错误");
                    int sample=ConvertPolicy.sample((int)Math.min(Integer.MAX_VALUE,w*2L),
                            (int)Math.min(Integer.MAX_VALUE,h*2L));
                    int width=Math.max(1,(int)Math.ceil(w*2d/sample)),height=Math.max(1,(int)Math.ceil(h*2d/sample));
                    if((long)width*height>ConvertPolicy.MAX_PIXELS || width>ConvertPolicy.MAX_SIDE || height>ConvertPolicy.MAX_SIDE)
                        throw new IOException("PDF 页面像素过大");
                    Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                    try{
                        bitmap.eraseColor(Color.WHITE);
                        page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        String extension=mode==ConvertPolicy.Mode.PDF_PNG?".png":".jpg";
                        zip.putNextEntry(new ZipEntry(String.format(Locale.ROOT,"page-%03d%s",i+1,extension)));
                        encode(bitmap,zip,mode==ConvertPolicy.Mode.PDF_PNG?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG);
                        zip.closeEntry();
                    }finally{bitmap.recycle();}
                }
                notifyProgress(i+1,pages,"正在转换 PDF 第 "+(i+1)+"/"+pages+" 页");
            }
            check();zip.finish();
        }catch(RuntimeException e){throw new IOException("PDF 渲染失败或文件受到保护",e);}
    }
    private void cleanup(){for(File f:temporary)if(f!=null)f.delete();}
}

