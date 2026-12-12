package com.often591.modify;

/** Plain Java format rules shared by the converter and host regression tests. */
final class ConvertPolicy {
    enum Mode {
        JPEG("图片 → JPEG","image/jpeg",".jpg",false,false),
        PNG("图片 → PNG","image/png",".png",false,false),
        WEBP("图片 → WebP","image/webp",".webp",false,false),
        IMAGE_PDF("图片 → PDF（支持多张合并）","application/pdf",".pdf",true,false),
        PDF_PNG("PDF → PNG 图片 ZIP","application/zip",".zip",false,true),
        PDF_JPEG("PDF → JPEG 图片 ZIP","application/zip",".zip",false,true);
        final String label, mime, suffix;
        final boolean multiple, pdfInput;
        Mode(String label,String mime,String suffix,boolean multiple,boolean pdfInput){
            this.label=label;this.mime=mime;this.suffix=suffix;this.multiple=multiple;this.pdfInput=pdfInput;
        }
        static Mode fromIndex(int index) {
            if(index<0 || index>=values().length) throw new IllegalArgumentException("未知转换格式");
            return values()[index];
        }
    }
    static final int MAX_IMAGES=32,MAX_PAGES=100,MAX_PIXELS=16000000,MAX_SIDE=8192;
    static final long MAX_INPUT_BYTES=1024L*1024*1024;
    static void validate(Mode mode,int files) {
        if(mode==null||files<1||files>MAX_IMAGES || (!mode.multiple && files!=1))
            throw new IllegalArgumentException("请选择正确数量的文件；多图合并最多 32 张");
    }
    static int sample(int width,int height) {
        if(width<1||height<1)throw new IllegalArgumentException("无法读取图片尺寸");
        int factor=1;
        while((long)Math.ceil(width/(double)factor)*Math.ceil(height/(double)factor)>MAX_PIXELS
                || Math.ceil(width/(double)factor)>MAX_SIDE || Math.ceil(height/(double)factor)>MAX_SIDE){
            if(factor>1<<20)throw new IllegalArgumentException("图片过大");
            factor*=2;
        }
        return factor;
    }
    static String filename(Mode mode,int count) {
        return "Modify-"+(mode.pdfInput?"PDF页面":mode.multiple?"合并图片":"转换图片")
                + (mode.multiple?"-"+count+"张":"")+mode.suffix;
    }
    private ConvertPolicy(){}
}
