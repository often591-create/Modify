package com.often591.modify;

import android.content.Context;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** PDF text extraction, merging and splitting with the bundled PDFBox. */
final class PdfTools {
    private static final int MAX_PAGES=500;
    private static MemoryUsageSetting memory(Context app){
        MemoryUsageSetting m=MemoryUsageSetting.setupMixed(16L*1024*1024,512L*1024*1024);
        m.setTempDir(app.getCacheDir());return m;
    }
    private static PDDocument load(Context app,File file)throws IOException{
        PDFBoxResourceLoader.init(app);
        PDDocument document;
        try{document=PDDocument.load(file,memory(app));}
        catch(InvalidPasswordException e){throw new IOException("此 PDF 受密码保护，无法转换",e);}
        if(document.isEncrypted()){document.close();throw new IOException("此 PDF 受密码保护，无法转换");}
        if(document.getNumberOfPages()<1||document.getNumberOfPages()>MAX_PAGES){document.close();throw new IOException("PDF 页数必须在 1–500 页");}
        return document;
    }
    static void text(Context app,File file,OutputStream out)throws IOException{
        try(PDDocument document=load(app,file)){
            String text=new PDFTextStripper().getText(document);
            if(text.trim().isEmpty())throw new IOException("此 PDF 没有可提取的文字（可能是扫描图片）");
            out.write(text.getBytes("UTF-8"));
        }catch(RuntimeException|OutOfMemoryError e){throw new IOException("PDF 解析失败",e);}
    }
    static void merge(Context app,List<File> files,OutputStream out,AtomicBoolean cancel)throws IOException{
        List<PDDocument> open=new ArrayList<>();
        try(PDDocument target=new PDDocument(memory(app))){
            PDFMergerUtility merger=new PDFMergerUtility();
            int pages=0;
            for(File file:files){
                ExtendedConvert.check(cancel);
                PDDocument source=load(app,file);open.add(source);
                pages+=source.getNumberOfPages();
                if(pages>MAX_PAGES)throw new IOException("合并后超过 500 页");
                merger.appendDocument(target,source);
            }
            target.save(out);
        }catch(RuntimeException|OutOfMemoryError e){throw new IOException("PDF 合并失败",e);}
        finally{for(PDDocument d:open)d.close();}
    }
    static void split(Context app,File file,OutputStream out,AtomicBoolean cancel)throws IOException{
        try(PDDocument source=load(app,file)){
            ZipOutputStream zip=new ZipOutputStream(out);
            for(int i=0;i<source.getNumberOfPages();i++){
                ExtendedConvert.check(cancel);
                try(PDDocument one=new PDDocument(memory(app))){
                    one.importPage(source.getPage(i));
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();one.save(bytes);
                    zip.putNextEntry(new ZipEntry(String.format(Locale.ROOT,"page-%03d.pdf",i+1)));
                    bytes.writeTo(zip);zip.closeEntry();
                }
            }
            zip.finish();zip.flush();
        }catch(RuntimeException|OutOfMemoryError e){throw new IOException("PDF 拆分失败",e);}
    }
}
