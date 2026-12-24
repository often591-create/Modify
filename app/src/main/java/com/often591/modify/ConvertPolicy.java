package com.often591.modify;

/** Plain Java format rules shared by the converter and host regression tests. */
final class ConvertPolicy {
    enum Mode {
        JPEG("图片 → JPEG","image/jpeg",".jpg",false,false),
        PNG("图片 → PNG","image/png",".png",false,false),
        WEBP("图片 → WebP","image/webp",".webp",false,false),
        IMAGE_PDF("图片 → PDF（支持多张合并）","application/pdf",".pdf",true,false),
        PDF_PNG("PDF → PNG 图片 ZIP","application/zip",".zip",false,true),
        PDF_JPEG("PDF → JPEG 图片 ZIP","application/zip",".zip",false,true),
        AUDIO_WAV("提取音频 → WAV（无损，文件很大）","audio/wav",".wav",false,false),
        AUDIO_M4A("AAC 音轨 → M4A（原样封装，不重新编码）","audio/mp4",".m4a",false,false),
        VIDEO_MP4("兼容视频轨 → MP4（重新封装）","video/mp4",".mp4",false,false),
        CSV_JSON("CSV → JSON（字符串二维数组）","application/json",".json",false,false),
        JSON_CSV("JSON 二维字符串数组 → CSV","text/csv",".csv",false,false),
        TEXT_HTML("纯文字 → HTML","text/html",".html",false,false),
        TEXT_UTF8("UTF-8／带 BOM UTF-16 文本 → UTF-8","text/plain",".txt",false,false),
        TEXT_UTF16("UTF-8／带 BOM UTF-16 文本 → UTF-16LE","text/plain",".txt",false,false),
        FILE_ZIP("任意文件 → ZIP（支持多选）","application/zip",".zip",true,false),
        FILE_GZIP("单个文件 → GZIP","application/gzip",".gz",false,false),
        ARCHIVE_ZIP("RAR／7Z／TAR／ZIP → ZIP（重新压缩）","application/zip",".zip",false,false),
        BMP("图片 → BMP（24 位）","image/bmp",".bmp",false,false),
        ICO("图片 → ICO（256 像素以内）","image/x-icon",".ico",false,false),
        ARCHIVE_EXTRACT("压缩包 → 解压到新文件夹（不覆盖已有文件）","application/octet-stream","",false,false),
        AAC_96("音频 → M4A（AAC 96 kbps，体积最小）","audio/mp4",".m4a",false,false),
        AAC_128("音频 → M4A（AAC 128 kbps，通用）","audio/mp4",".m4a",false,false),
        AAC_192("音频 → M4A（AAC 192 kbps，较高音质）","audio/mp4",".m4a",false,false),
        AAC_256("音频 → M4A（AAC 256 kbps，高音质）","audio/mp4",".m4a",false,false),
        DOCX_TEXT("Word 文档 → 纯文本 TXT（只取文字）","text/plain",".txt",false,false),
        PPTX_TEXT("PowerPoint → 纯文本 TXT（每页文字）","text/plain",".txt",false,false),
        XLSX_CSV("Excel → CSV（第一个工作表）","text/csv",".csv",false,false),
        CSV_HTML("CSV → HTML 表格","text/html",".html",false,false),
        TXT_PDF("文字 → PDF","application/pdf",".pdf",false,false),
        DOCX_PDF("Word → PDF（只排文字）","application/pdf",".pdf",false,false),
        PPTX_PDF("PowerPoint → PDF（只排文字）","application/pdf",".pdf",false,false),
        CSV_PDF("CSV → PDF 表格","application/pdf",".pdf",false,false),
        XLSX_PDF("Excel → PDF 表格（第一个工作表）","application/pdf",".pdf",false,false),
        TXT_DOCX("文字 → Word（DOCX）","application/vnd.openxmlformats-officedocument.wordprocessingml.document",".docx",false,false),
        CSV_XLSX("CSV → Excel（XLSX）","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",".xlsx",false,false),
        XLSX_JSON("Excel → JSON（第一个工作表）","application/json",".json",false,false),
        XLSX_HTML("Excel → 网页表格（第一个工作表）","text/html",".html",false,false),
        JSONOBJ_CSV("JSON → CSV 表格","text/csv",".csv",false,false),
        JSONOBJ_XLSX("JSON → Excel（XLSX）","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",".xlsx",false,false),
        PDF_TEXT("PDF → 纯文本 TXT","text/plain",".txt",false,false),
        PDF_MERGE("合并多个 PDF","application/pdf",".pdf",true,false),
        PDF_SPLIT("PDF → 逐页拆分 ZIP","application/zip",".zip",false,false),
        AUDIO_FLAC("音频 → FLAC（无损，较小）","audio/flac",".flac",false,false),
        VIDEO_GIF("视频 → GIF 动图（前 15 秒）","image/gif",".gif",false,false),
        VIDEO_FRAMES("视频 → 每秒一张截图 ZIP","application/zip",".zip",false,false),
        VIDEO_720("压缩视频 → 720p MP4","video/mp4",".mp4",false,false),
        VIDEO_480("压缩视频 → 480p MP4（更小）","video/mp4",".mp4",false,false);
        boolean extended(){return ordinal()>=AUDIO_WAV.ordinal() && this!=BMP && this!=ICO && this!=ARCHIVE_EXTRACT;}
        boolean folder(){return this==ARCHIVE_EXTRACT;}
        boolean media(){return this==AUDIO_WAV||this==AUDIO_M4A||this==VIDEO_MP4||aac()
                ||this==AUDIO_FLAC||this==VIDEO_GIF||this==VIDEO_FRAMES||this==VIDEO_720||this==VIDEO_480;}
        boolean aac(){return this==AAC_96||this==AAC_128||this==AAC_192||this==AAC_256;}
        int kbps(){return this==AAC_96?96:this==AAC_128?128:this==AAC_192?192:this==AAC_256?256:0;}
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
    /** Decoded audio is only an intermediate step for AAC, so long recordings get a larger private limit. */
    static final long MAX_PCM_BYTES=3L*1024*1024*1024;
    /** A late cancel must never discard a successfully completed job. */
    static boolean cancelledFailure(boolean requested,boolean tokenSet,boolean failed){
        return requested&&tokenSet&&failed;
    }
    /** Only a folder explicitly created by ArchiveExtract for this job can be removed on cancel.
     * File picker metadata (even size zero) and a write attempt do not prove ownership. */
    static boolean discardable(boolean folder,boolean cancelledFailure,boolean hasTarget){
        return folder&&cancelledFailure&&hasTarget;
    }
    /** Check the remaining aggregate budget before writing a chunk to private cache. */
    static boolean fitsInputChunk(long copied,int count,long budget){
        return budget>=0&&budget<=MAX_INPUT_BYTES&&copied>=0&&copied<=budget
                &&count>0&&count<=budget-copied;
    }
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
    static final class Report {
        final long inputBytes, outputBytes;
        final int items;
        Report(long inputBytes, long outputBytes, int items) {
            if (inputBytes < 0 || outputBytes < 0 || items < 1)
                throw new IllegalArgumentException("转换大小统计无效");
            this.inputBytes = inputBytes;
            this.outputBytes = outputBytes;
            this.items = items;
        }
    }
    static String exactBytes(long bytes) {
        if (bytes < 0) throw new IllegalArgumentException("负数大小无效");
        return String.format(java.util.Locale.US, "%,d B", bytes);
    }
    static int sizeDeltaPercent(long inputBytes, long outputBytes) {
        if (inputBytes <= 0 || outputBytes < 0) return Integer.MIN_VALUE;
        long rounded = Math.round((outputBytes - (double) inputBytes) * 100.0 / inputBytes);
        if (rounded > 999999L) return 999999;
        if (rounded < -100L) return -100;
        return (int) rounded;
    }
    static String signedPercent(int percent) {
        if (percent == Integer.MIN_VALUE) return "";
        return (percent > 0 ? "+" : "") + percent + "%";
    }
    static String filename(Mode mode,int count) {
        return filename(mode,count,"Converted");
    }
    static String filename(Mode mode,int count,String label) {
        return "Modify-"+label+(mode.multiple?"-"+count:"")+mode.suffix;
    }
    private ConvertPolicy(){}
}
