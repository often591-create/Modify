package com.often591.modify;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Plain Java content sniffing and "only what is really possible" format lists for the converter. */
final class FileDetector {
    static int readPrefix(java.io.InputStream in,byte[] buffer)throws java.io.IOException{
        int size=0;
        while(size<buffer.length){
            int count=in.read(buffer,size,buffer.length-size);
            if(count<0)break;
            if(count==0)throw new java.io.InterruptedIOException("No progress");
            size+=count;
        }
        return size;
    }
    enum Kind {
        IMAGE("图片"),PDF("PDF 文档"),DOCX("Word 文档"),PPTX("PowerPoint"),XLSX("Excel 表格"),AUDIO("音频"),VIDEO("视频"),CSV("CSV 表格"),JSON("JSON 数据"),
        TEXT("纯文本"),ARCHIVE("压缩包"),OTHER("其他文件");
        final String label;
        Kind(String label){this.label=label;}
    }
    /** What was recognised: a kind, a human label, and whether an archive can be re-packed to ZIP. */
    static final class Result {
        final Kind kind;final String label;final boolean repack,extract;
        Result(Kind kind,String label,boolean repack){this(kind,label,repack,false);}
        Result(Kind kind,String label,boolean repack,boolean extract){this.kind=kind;this.label=label;this.repack=repack;this.extract=extract;}
    }
    /** Facts only the device can find out (media tracks) or that need the whole head (JSON shape). */
    static final class Facts {
        boolean audio,audioAac,video,videoRemux,jsonTable,jsonRecords,flac;
        /** Source sample rate of the first audio track; 0 when unknown. */
        int audioRate;
        /** A text file whose start is neither valid UTF-8 nor BOM-marked UTF-16 (e.g. Big5 or GBK). */
        boolean textNotUtf8;
        /** A text file over the converter's size limit, or a CSV its strict parser rejects. */
        boolean textTooLarge,csvInvalid;
    }
    static final int HEAD=512;

    static Result detect(byte[] b,int n,String mime,String name){
        String ext=extension(name),type=mime==null?"":mime.toLowerCase(Locale.ROOT);
        if(n<=0)return new Result(Kind.OTHER,"空文件",false);
        if(is(b,n,0,0x89,'P','N','G'))return image("PNG");
        if(is(b,n,0,0xFF,0xD8,0xFF))return image("JPEG");
        if(is(b,n,0,'G','I','F','8'))return image("GIF");
        if(is(b,n,0,0,0,1,0)&&("ico".equals(ext)||type.contains("icon")))return image("ICO");
        if(is(b,n,0,'B','M')&&("bmp".equals(ext)||type.endsWith("bmp")))return image("BMP");
        if(is(b,n,0,'%','P','D','F','-'))return new Result(Kind.PDF,"PDF 文档",false);
        if(is(b,n,0,'R','I','F','F')&&n>=12){
            if(is(b,n,8,'W','A','V','E'))return new Result(Kind.AUDIO,"WAV 音频",false);
            if(is(b,n,8,'W','E','B','P'))return image("WebP");
            if(is(b,n,8,'A','V','I',' '))return new Result(Kind.VIDEO,"AVI 视频",false);
        }
        if(n>=12&&is(b,n,4,'f','t','y','p')){
            String brand=new String(b,8,4,StandardCharsets.ISO_8859_1);
            if(brand.equals("M4A ")||brand.equals("M4B "))return new Result(Kind.AUDIO,"M4A 音频",false);
            if(brand.startsWith("hei")||brand.startsWith("mif")||brand.startsWith("avi"))return image("HEIF／AVIF");
            if(brand.equals("qt  "))return new Result(Kind.VIDEO,"QuickTime 视频",false);
            return new Result(Kind.VIDEO,brand.startsWith("3g")?"3GP 视频":"MP4 视频",false);
        }
        if(is(b,n,0,0x1A,0x45,0xDF,0xA3))return new Result(Kind.VIDEO,"Matroska／WebM",false);
        if(is(b,n,0,'O','g','g','S'))return new Result(Kind.AUDIO,"Ogg 音频",false);
        if(is(b,n,0,'f','L','a','C'))return new Result(Kind.AUDIO,"FLAC 音频",false);
        if(is(b,n,0,'#','!','A','M','R'))return new Result(Kind.AUDIO,"AMR 音频",false);
        if(is(b,n,0,'I','D','3')||n>=2&&(b[0]&255)==0xFF&&(b[1]&0xE0)==0xE0&&(b[1]&255)!=0xFE)return new Result(Kind.AUDIO,"MP3／AAC 音频",false);
        ArchiveFormat archive=ArchiveFormat.detect(b,n);
        if(archive==ArchiveFormat.ZIP){
            if("docx".equals(ext))return new Result(Kind.DOCX,"Word 文档（DOCX）",false,true);
            if("pptx".equals(ext))return new Result(Kind.PPTX,"PowerPoint（PPTX）",false,true);
            if("xlsx".equals(ext))return new Result(Kind.XLSX,"Excel 表格（XLSX）",false,true);
        }
        if(archive==ArchiveFormat.ZIP&&containerExtension(ext))
            return new Result(Kind.OTHER,ext.toUpperCase(Locale.ROOT)+" 文件（ZIP 容器）",false,true);
        if(archive!=ArchiveFormat.UNKNOWN)
            return new Result(Kind.ARCHIVE,archive.name().replace("SEVEN_Z","7Z")+" 压缩包",!archive.compressedStream(),true);
        if(textLike(b,n)){
            if("csv".equals(ext)||type.equals("text/csv"))return new Result(Kind.CSV,"CSV 表格",false);
            if("json".equals(ext)||type.equals("application/json"))return new Result(Kind.JSON,"JSON 数据",false);
            return new Result(Kind.TEXT,"纯文本",false);
        }
        return new Result(Kind.OTHER,"未识别的文件",false);
    }
    /**
     * Checks a whole single text file against what the converter enforces, so nothing is listed that
     * is bound to fail. {@code n} above the text limit means the file is too large. Sets the facts and
     * returns a note for the screen, or null when there is nothing to report.
     */
    static String checkWholeText(Kind kind,byte[] all,int n,Facts facts){
        if(n>TextConvert.MAX_BYTES){facts.textTooLarge=true;return "超过 4 MiB，文字转换不支持，只能打包";}
        String text;
        try{text=TextConvert.decode(java.util.Arrays.copyOf(all,n));}
        catch(java.io.IOException e){facts.textNotUtf8=true;return "不是 UTF-8 编码，可能是 Big5／GBK；文字转换暂不支持，只能打包";}
        if(kind==Kind.CSV)try{TextConvert.csv(text);}
        catch(java.io.IOException e){facts.csvInvalid=true;return e.getMessage()+"，不能转 JSON";}
        return null;
    }
    /** True for [["a","b"],...] which is the only JSON shape the converter can turn into CSV. */
    static boolean jsonTable(byte[] b,int n){
        int i=0;
        if(n>=3&&(b[0]&255)==0xEF&&(b[1]&255)==0xBB&&(b[2]&255)==0xBF)i=3;
        int depth=0;
        for(;i<n;i++){
            int c=b[i]&255;
            if(c==' '||c=='\t'||c=='\r'||c=='\n')continue;
            if(c=='['){if(++depth==2){
                for(i++;i<n;i++){
                    int d=b[i]&255;
                    if(d==' '||d=='\t'||d=='\r'||d=='\n')continue;
                    return d=='"';
                }
                return false;
            }}else return false;
        }
        return false;
    }
    static List<ConvertPolicy.Mode> options(Result[] files,Facts facts){
        List<ConvertPolicy.Mode> out=new ArrayList<>();
        int count=files==null?0:files.length;
        if(count<1||count>ConvertPolicy.MAX_IMAGES)return out;
        for(Result r:files)if(r==null||"空文件".equals(r.label))return out;
        Kind kind=files[0].kind;boolean same=true;
        for(Result r:files)if(r.kind!=kind)same=false;
        if(same){
            Facts f=facts==null?new Facts():facts;
            switch(kind){
                case IMAGE:
                    add(out,count,ConvertPolicy.Mode.JPEG,ConvertPolicy.Mode.PNG,ConvertPolicy.Mode.WEBP,
                        ConvertPolicy.Mode.BMP,ConvertPolicy.Mode.ICO,ConvertPolicy.Mode.IMAGE_PDF);break;
                case PDF:add(out,count,ConvertPolicy.Mode.PDF_PNG,ConvertPolicy.Mode.PDF_JPEG,ConvertPolicy.Mode.PDF_TEXT,
                    ConvertPolicy.Mode.PDF_SPLIT);
                    if(count>1)add(out,count,ConvertPolicy.Mode.PDF_MERGE);break;
                case DOCX:if(count==1)add(out,count,ConvertPolicy.Mode.DOCX_TEXT,ConvertPolicy.Mode.DOCX_PDF,ConvertPolicy.Mode.ARCHIVE_EXTRACT);break;
                case PPTX:if(count==1)add(out,count,ConvertPolicy.Mode.PPTX_TEXT,ConvertPolicy.Mode.PPTX_PDF,ConvertPolicy.Mode.ARCHIVE_EXTRACT);break;
                case XLSX:if(count==1)add(out,count,ConvertPolicy.Mode.XLSX_CSV,ConvertPolicy.Mode.XLSX_PDF,ConvertPolicy.Mode.XLSX_JSON,
                    ConvertPolicy.Mode.XLSX_HTML,ConvertPolicy.Mode.ARCHIVE_EXTRACT);break;
                case AUDIO:case VIDEO:
                    if(count==1){
                        if(f.audio)add(out,count,ConvertPolicy.Mode.AUDIO_WAV);
                        if(f.audio&&(f.audioRate<=0||PcmMix.aacRate(f.audioRate)>0))add(out,count,ConvertPolicy.Mode.AAC_96,
                            ConvertPolicy.Mode.AAC_128,ConvertPolicy.Mode.AAC_192,ConvertPolicy.Mode.AAC_256);
                        if(f.audio&&f.audioAac)add(out,count,ConvertPolicy.Mode.AUDIO_M4A);
                        if(f.audio&&f.flac)add(out,count,ConvertPolicy.Mode.AUDIO_FLAC);
                        if(f.video&&f.videoRemux&&(!f.audio||f.audioAac))add(out,count,ConvertPolicy.Mode.VIDEO_MP4);
                        if(f.video&&f.videoRemux)add(out,count,ConvertPolicy.Mode.VIDEO_720,ConvertPolicy.Mode.VIDEO_480);
                        if(f.video)add(out,count,ConvertPolicy.Mode.VIDEO_GIF,ConvertPolicy.Mode.VIDEO_FRAMES);
                    }break;
                case CSV:case JSON:case TEXT:
                    if(f.textNotUtf8||f.textTooLarge)break; // the strict, size-limited reader would reject it
                    if(kind==Kind.JSON){
                        if(f.jsonTable)add(out,count,ConvertPolicy.Mode.JSON_CSV);
                        if(f.jsonRecords)add(out,count,ConvertPolicy.Mode.JSONOBJ_CSV,ConvertPolicy.Mode.JSONOBJ_XLSX);
                        add(out,count,ConvertPolicy.Mode.TEXT_HTML,ConvertPolicy.Mode.TEXT_UTF8,ConvertPolicy.Mode.TEXT_UTF16);break;
                    }
                    if(kind==Kind.TEXT){add(out,count,ConvertPolicy.Mode.TXT_PDF,ConvertPolicy.Mode.TXT_DOCX,ConvertPolicy.Mode.TEXT_HTML,ConvertPolicy.Mode.TEXT_UTF8,ConvertPolicy.Mode.TEXT_UTF16);break;}
                    if(!f.csvInvalid)add(out,count,ConvertPolicy.Mode.CSV_XLSX,ConvertPolicy.Mode.CSV_PDF,
                        ConvertPolicy.Mode.CSV_JSON,ConvertPolicy.Mode.CSV_HTML);
                    add(out,count,ConvertPolicy.Mode.TEXT_HTML,ConvertPolicy.Mode.TEXT_UTF8,ConvertPolicy.Mode.TEXT_UTF16);break;
                case ARCHIVE:
                    if(count==1&&files[0].extract)add(out,count,ConvertPolicy.Mode.ARCHIVE_EXTRACT);
                    if(count==1&&files[0].repack)add(out,count,ConvertPolicy.Mode.ARCHIVE_ZIP);break;
                case OTHER:if(count==1&&files[0].extract)add(out,count,ConvertPolicy.Mode.ARCHIVE_EXTRACT);break;
                default:break;
            }
        }
        add(out,count,ConvertPolicy.Mode.FILE_ZIP,ConvertPolicy.Mode.FILE_GZIP);
        return out;
    }
    static String category(ConvertPolicy.Mode mode){
        switch(mode){
            case JPEG:case PNG:case WEBP:case BMP:case ICO:case PDF_PNG:case PDF_JPEG:return "图片";
            case IMAGE_PDF:case TXT_PDF:case DOCX_PDF:case PPTX_PDF:case CSV_PDF:case XLSX_PDF:case TXT_DOCX:case CSV_XLSX:
            case JSONOBJ_XLSX:case PDF_MERGE:case PDF_SPLIT:return "文档";
            case AUDIO_WAV:case AUDIO_M4A:case AAC_96:case AAC_128:case AAC_192:case AAC_256:case AUDIO_FLAC:return "音频";
            case VIDEO_MP4:case VIDEO_GIF:case VIDEO_FRAMES:case VIDEO_720:case VIDEO_480:return "视频";
            case CSV_HTML:case CSV_JSON:case JSON_CSV:case TEXT_HTML:case TEXT_UTF8:case TEXT_UTF16:case DOCX_TEXT:case PPTX_TEXT:case XLSX_CSV:case XLSX_JSON:case XLSX_HTML:case JSONOBJ_CSV:case PDF_TEXT:return "文本／数据";
            default:return "压缩／打包";
        }
    }
    static final String[] CATEGORIES={"图片","文档","音频","视频","文本／数据","压缩／打包"};
    private static void add(List<ConvertPolicy.Mode> out,int count,ConvertPolicy.Mode... modes){
        for(ConvertPolicy.Mode m:modes)
            if((m.multiple||count==1)&&!out.contains(m))out.add(m);
    }
    private static Result image(String name){return new Result(Kind.IMAGE,name+" 图片",false);}
    private static boolean is(byte[] b,int n,int offset,int... magic){
        if(n<offset+magic.length)return false;
        for(int i=0;i<magic.length;i++)if((b[offset+i]&255)!=(magic[i]&255))return false;
        return true;
    }
    private static boolean containerExtension(String ext){
        switch(ext){
            case "docx":case "xlsx":case "pptx":case "apk":case "xapk":case "apks":case "jar":case "epub":
            case "odt":case "ods":case "odp":case "aab":return true;
            default:return false;
        }
    }
    private static boolean textLike(byte[] b,int n){
        int start=0;
        if(n>=2&&((b[0]&255)==0xFF&&(b[1]&255)==0xFE||(b[0]&255)==0xFE&&(b[1]&255)==0xFF))return true;
        if(n>=3&&(b[0]&255)==0xEF&&(b[1]&255)==0xBB&&(b[2]&255)==0xBF)start=3;
        for(int i=start;i<n;i++){
            int c=b[i]&255;
            if(c==0||c<9||c>13&&c<32&&c!=27)return false;
        }
        return true;
    }
    /**
     * Strict UTF-8 check of a file's first bytes. A BOM-marked UTF-16 start counts as readable.
     * When {@code truncated}, an incomplete multi-byte sequence at the very end is accepted.
     */
    static boolean readableText(byte[] b,int n,boolean truncated){
        if(n>=2&&((b[0]&255)==0xFF&&(b[1]&255)==0xFE||(b[0]&255)==0xFE&&(b[1]&255)==0xFF))return true;
        int i=n>=3&&(b[0]&255)==0xEF&&(b[1]&255)==0xBB&&(b[2]&255)==0xBF?3:0;
        while(i<n){
            int c=b[i]&255,need,min;
            if(c<0x80){i++;continue;}
            if(c>=0xC2&&c<=0xDF){need=1;min=0x80;}
            else if(c>=0xE0&&c<=0xEF){need=2;min=0x800;}
            else if(c>=0xF0&&c<=0xF4){need=3;min=0x10000;}
            else return false;
            if(i+need>=n)return truncated&&tailOk(b,i+1,n); // sequence cut off by the sample end
            int v=c&(0x3F>>need);
            for(int k=1;k<=need;k++){int d=b[i+k]&255;if((d&0xC0)!=0x80)return false;v=v<<6|(d&0x3F);}
            if(v<min||v>0x10FFFF||v>=0xD800&&v<=0xDFFF)return false;
            i+=need+1;
        }
        return true;
    }
    private static boolean tailOk(byte[] b,int from,int n){
        for(int k=from;k<n;k++)if((b[k]&0xC0)!=0x80)return false;
        return true;
    }
    static String extension(String name){
        if(name==null)return "";
        int dot=name.lastIndexOf('.');
        return dot<0||dot==name.length()-1?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
    }
    private FileDetector(){}
}
