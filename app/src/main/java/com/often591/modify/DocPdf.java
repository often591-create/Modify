package com.often591.modify;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import java.io.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Lays text and tables out on A4 pages with the phone's own fonts. Original styling is not kept. */
final class DocPdf {
    private static final int W=595,H=842,M=40,MAX_PAGES=500;
    private final PdfDocument document=new PdfDocument();
    private final AtomicBoolean cancel;
    private PdfDocument.Page page;
    private int pages;
    private float y;
    private DocPdf(AtomicBoolean cancel){this.cancel=cancel;}

    private Canvas canvas()throws IOException{
        if(page==null){
            if(++pages>MAX_PAGES)throw new IOException("内容超过 500 页，无法生成 PDF");
            page=document.startPage(new PdfDocument.PageInfo.Builder(W,H,pages).create());
            page.getCanvas().drawColor(Color.WHITE);y=M;
        }
        return page.getCanvas();
    }
    private void end(){if(page!=null){document.finishPage(page);page=null;}}
    private static TextPaint paint(float size){
        TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(size);return p;
    }
    private static StaticLayout layout(CharSequence text,TextPaint p,int width){
        return StaticLayout.Builder.obtain(text,0,text.length(),p,width).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
    }
    /** One paragraph, split between lines when it crosses a page boundary. */
    private void paragraph(String text,TextPaint p)throws IOException{
        ExtendedConvert.check(cancel);
        StaticLayout block=layout(text.isEmpty()?" ":text,p,W-2*M);
        int line=0;
        while(line<block.getLineCount()){
            Canvas c=canvas();
            int top=block.getLineTop(line),last=line;
            while(last<block.getLineCount()&&y+block.getLineBottom(last)-top<=H-M)last++;
            if(last==line){end();continue;}
            int bottom=block.getLineBottom(last-1);
            c.save();c.translate(M,y-top);c.clipRect(0,top,W-2*M,bottom);block.draw(c);c.restore();
            y+=bottom-top;line=last;
            if(line<block.getLineCount())end();
        }
    }
    static void text(String text,OutputStream out,AtomicBoolean cancel)throws IOException{
        DocPdf pdf=new DocPdf(cancel);
        try{
            TextPaint p=paint(11);
            for(String line:text.split("\r\n|\r|\n",-1))pdf.paragraph(line,p);
            pdf.canvas();pdf.end();pdf.document.writeTo(out);
        }finally{pdf.document.close();}
    }
    static void table(List<List<String>> rows,OutputStream out,AtomicBoolean cancel)throws IOException{
        int columns=1;
        for(List<String> row:rows)columns=Math.max(columns,row.size());
        if(columns>20)throw new IOException("表格超过 20 列，A4 页面放不下");
        DocPdf pdf=new DocPdf(cancel);
        try{
            TextPaint p=paint(columns>8?7:10);
            Paint border=new Paint();border.setStyle(Paint.Style.STROKE);border.setColor(Color.GRAY);
            float width=(W-2f*M)/columns;
            for(List<String> row:rows){
                ExtendedConvert.check(cancel);
                StaticLayout[] cells=new StaticLayout[row.size()];
                int height=(int)p.getTextSize()+8;
                for(int i=0;i<cells.length;i++){
                    cells[i]=layout(row.get(i),p,(int)width-6);
                    height=Math.max(height,cells[i].getHeight()+6);
                }
                if(height>H-2*M)throw new IOException("某个单元格内容过长，一页放不下");
                pdf.canvas();
                if(pdf.y+height>H-M)pdf.end();
                Canvas c=pdf.canvas();
                for(int i=0;i<columns;i++){
                    float x=M+i*width;
                    c.drawRect(x,pdf.y,x+width,pdf.y+height,border);
                    if(i<cells.length){c.save();c.translate(x+3,pdf.y+3);cells[i].draw(c);c.restore();}
                }
                pdf.y+=height;
            }
            pdf.canvas();pdf.end();pdf.document.writeTo(out);
        }finally{pdf.document.close();}
    }
}
