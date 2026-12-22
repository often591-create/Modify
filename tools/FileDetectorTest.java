package com.often591.modify;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class FileDetectorTest {
    private static int checks;
    private static void check(boolean ok){checks++;if(!ok)throw new AssertionError("check #"+checks);}
    private static byte[] bytes(int... v){byte[] b=new byte[Math.max(v.length,16)];for(int i=0;i<v.length;i++)b[i]=(byte)v[i];return b;}
    private static FileDetector.Result d(byte[] b,String mime,String name){return FileDetector.detect(b,b.length,mime,name);}
    private static FileDetector.Result one(byte[] b,String mime,String name){return d(b,mime,name);}
    private static boolean has(List<ConvertPolicy.Mode> l,ConvertPolicy.Mode m){return l.contains(m);}
    private static List<ConvertPolicy.Mode> opts(FileDetector.Facts f,FileDetector.Result... r){return FileDetector.options(r,f);}
    public static void main(String[] args){
        FileDetector.Result png=one(bytes(0x89,'P','N','G'),"application/octet-stream","x");
        check(png.kind==FileDetector.Kind.IMAGE&&png.label.startsWith("PNG"));
        check(one(bytes(0xFF,0xD8,0xFF,0xE0),null,null).kind==FileDetector.Kind.IMAGE);
        check(one(bytes('R','I','F','F',0,0,0,0,'W','A','V','E'),null,"a.bin").kind==FileDetector.Kind.AUDIO);
        check(one(bytes('R','I','F','F',0,0,0,0,'W','E','B','P'),null,null).kind==FileDetector.Kind.IMAGE);
        check(one(bytes(0,0,0,24,'f','t','y','p','M','4','A',' '),null,null).kind==FileDetector.Kind.AUDIO);
        check(one(bytes(0,0,0,24,'f','t','y','p','i','s','o','m'),null,null).kind==FileDetector.Kind.VIDEO);
        check(one(bytes('%','P','D','F','-','1'),null,null).kind==FileDetector.Kind.PDF);
        check(one(bytes('I','D','3',3),null,null).kind==FileDetector.Kind.AUDIO);
        // suffix lies, content wins
        check(one(bytes(0x89,'P','N','G'),"application/pdf","fake.pdf").kind==FileDetector.Kind.IMAGE);
        FileDetector.Result zip=one(bytes('P','K',3,4),null,"a.zip");
        check(zip.kind==FileDetector.Kind.ARCHIVE&&zip.repack);
        check(one(bytes('P','K',3,4),null,"a.docx").kind==FileDetector.Kind.DOCX);
        check(one(bytes('P','K',3,4),null,"a.pptx").kind==FileDetector.Kind.PPTX);
        check(one(bytes('P','K',3,4),null,"a.xlsx").kind==FileDetector.Kind.XLSX);
        check(one(bytes('P','K',3,4),null,"a.apk").kind==FileDetector.Kind.OTHER);
        check(one(bytes('P','K',3,4),null,"a.docx").extract);
        check(FileDetector.options(new FileDetector.Result[]{one(bytes('P','K',3,4),null,"a.docx")},null).contains(ConvertPolicy.Mode.DOCX_TEXT));
        check(FileDetector.options(new FileDetector.Result[]{one(bytes('P','K',3,4),null,"a.xlsx")},null).contains(ConvertPolicy.Mode.XLSX_CSV));
        check(!FileDetector.options(new FileDetector.Result[]{one(bytes('P','K',3,4),null,"a.xlsx")},null).contains(ConvertPolicy.Mode.DOCX_TEXT));
        check(FileDetector.options(new FileDetector.Result[]{one(bytes('P','K',3,4),null,"a.pptx")},null).contains(ConvertPolicy.Mode.PPTX_TEXT));
        FileDetector.Result gz=one(bytes(0x1f,0x8b,8),null,"a.gz");
        check(gz.kind==FileDetector.Kind.ARCHIVE&&!gz.repack);
        byte[] csv="a,b\n1,2\n".getBytes(StandardCharsets.UTF_8);
        check(d(csv,"text/csv","t.csv").kind==FileDetector.Kind.CSV);
        check(d(csv,null,"t.txt").kind==FileDetector.Kind.TEXT);
        check(d("[[\"a\"]]".getBytes(StandardCharsets.UTF_8),null,"t.json").kind==FileDetector.Kind.JSON);
        check(d(new byte[]{1,2,0,3},null,"x.dat").kind==FileDetector.Kind.OTHER);
        check(FileDetector.detect(new byte[0],0,null,null).kind==FileDetector.Kind.OTHER);
        check(FileDetector.jsonTable("[[\"a\",\"b\"],[\"c\"]]".getBytes(StandardCharsets.UTF_8),19));
        check(FileDetector.jsonTable(" [ [ \"a\"]]".getBytes(StandardCharsets.UTF_8),11));
        check(!FileDetector.jsonTable("[1,2]".getBytes(StandardCharsets.UTF_8),5));
        check(!FileDetector.jsonTable("{\"a\":1}".getBytes(StandardCharsets.UTF_8),7));
        check(!FileDetector.jsonTable("[[1]]".getBytes(StandardCharsets.UTF_8),5));
        // options: only possible conversions
        List<ConvertPolicy.Mode> img=opts(null,png);
        check(has(img,ConvertPolicy.Mode.JPEG)&&has(img,ConvertPolicy.Mode.ICO)&&has(img,ConvertPolicy.Mode.IMAGE_PDF));
        check(!has(img,ConvertPolicy.Mode.PDF_PNG)&&!has(img,ConvertPolicy.Mode.AUDIO_WAV)&&!has(img,ConvertPolicy.Mode.CSV_JSON));
        List<ConvertPolicy.Mode> manyImg=opts(null,png,png);
        check(has(manyImg,ConvertPolicy.Mode.IMAGE_PDF)&&has(manyImg,ConvertPolicy.Mode.FILE_ZIP));
        check(!has(manyImg,ConvertPolicy.Mode.PNG)&&!has(manyImg,ConvertPolicy.Mode.FILE_GZIP));
        List<ConvertPolicy.Mode> pdf=opts(null,one(bytes('%','P','D','F','-'),null,null));
        check(has(pdf,ConvertPolicy.Mode.PDF_PNG)&&!has(pdf,ConvertPolicy.Mode.JPEG));
        check(!has(opts(null,one(bytes('%','P','D','F','-'),null,null),one(bytes('%','P','D','F','-'),null,null)),ConvertPolicy.Mode.PDF_PNG));
        FileDetector.Result mp4=one(bytes(0,0,0,24,'f','t','y','p','i','s','o','m'),null,null);
        FileDetector.Facts f=new FileDetector.Facts();
        List<ConvertPolicy.Mode> unreadable=opts(f,mp4);
        check(!has(unreadable,ConvertPolicy.Mode.AUDIO_WAV)&&!has(unreadable,ConvertPolicy.Mode.VIDEO_MP4)&&has(unreadable,ConvertPolicy.Mode.FILE_ZIP));
        f.audio=true;f.video=true;f.videoRemux=true;
        List<ConvertPolicy.Mode> noAac=opts(f,mp4);
        check(has(noAac,ConvertPolicy.Mode.AUDIO_WAV)&&has(noAac,ConvertPolicy.Mode.AAC_128)&&!has(noAac,ConvertPolicy.Mode.AUDIO_M4A)&&!has(noAac,ConvertPolicy.Mode.VIDEO_MP4));
        check(!has(unreadable,ConvertPolicy.Mode.AAC_128));
        f.audioAac=true;
        List<ConvertPolicy.Mode> aac=opts(f,mp4);
        check(has(aac,ConvertPolicy.Mode.AUDIO_M4A)&&has(aac,ConvertPolicy.Mode.VIDEO_MP4));
        FileDetector.Facts js=new FileDetector.Facts();
        FileDetector.Result json=d("{}".getBytes(StandardCharsets.UTF_8),null,"a.json");
        check(!has(opts(js,json),ConvertPolicy.Mode.JSON_CSV)&&has(opts(js,json),ConvertPolicy.Mode.TEXT_UTF8));
        js.jsonTable=true;check(has(opts(js,json),ConvertPolicy.Mode.JSON_CSV));
        check(has(opts(null,d(csv,"text/csv","a.csv")),ConvertPolicy.Mode.CSV_JSON));
        check(!has(opts(null,d(csv,null,"a.txt")),ConvertPolicy.Mode.CSV_JSON));
        check(has(opts(null,zip),ConvertPolicy.Mode.ARCHIVE_ZIP)&&!has(opts(null,gz),ConvertPolicy.Mode.ARCHIVE_ZIP));
        check(has(opts(null,zip),ConvertPolicy.Mode.ARCHIVE_EXTRACT)&&has(opts(null,gz),ConvertPolicy.Mode.ARCHIVE_EXTRACT));
        check(has(opts(null,one(bytes('P','K',3,4),null,"a.xapk")),ConvertPolicy.Mode.ARCHIVE_EXTRACT));
        check(!has(opts(null,png),ConvertPolicy.Mode.ARCHIVE_EXTRACT)&&!has(opts(null,zip,zip),ConvertPolicy.Mode.ARCHIVE_EXTRACT));
        // mixed selection: only pack together
        List<ConvertPolicy.Mode> mixed=opts(null,png,one(bytes('%','P','D','F','-'),null,null));
        check(mixed.size()==1&&mixed.get(0)==ConvertPolicy.Mode.FILE_ZIP);
        check(opts(null,new FileDetector.Result[0]).isEmpty());
        // every offered mode must pass policy validation for that count
        for(List<ConvertPolicy.Mode> l:new List[]{img,manyImg,pdf,aac,mixed,opts(null,zip)})
            for(ConvertPolicy.Mode m:(List<ConvertPolicy.Mode>)l)ConvertPolicy.validate(m,l==manyImg||l==mixed?2:1);
        for(ConvertPolicy.Mode m:ConvertPolicy.Mode.values())check(FileDetector.category(m)!=null);
        // v0.97: never offer a conversion the engine is known to reject.
        byte[] utf8="中文 text\n".getBytes(StandardCharsets.UTF_8);
        check(FileDetector.readableText(utf8,utf8.length,false));
        byte[] big5=bytes(0xA4,0xA4,0xA4,0xE5,'\n');
        check(!FileDetector.readableText(big5,5,false));
        check(FileDetector.readableText(bytes(0xFF,0xFE,'a',0),4,false));
        byte[] cut={'a',(byte)0xE4,(byte)0xB8};
        check(FileDetector.readableText(cut,3,true)&&!FileDetector.readableText(cut,3,false));
        check(!FileDetector.readableText(bytes(0xC0,0x80),2,false));        // overlong
        check(!FileDetector.readableText(bytes(0xED,0xA0,0x80),3,false));   // surrogate
        FileDetector.Result csvFile=new FileDetector.Result(FileDetector.Kind.CSV,"CSV 表格",false);
        FileDetector.Facts legacy=new FileDetector.Facts();legacy.textNotUtf8=true;
        List<ConvertPolicy.Mode> l=opts(legacy,csvFile);
        check(!has(l,ConvertPolicy.Mode.CSV_JSON)&&!has(l,ConvertPolicy.Mode.TEXT_UTF8)&&has(l,ConvertPolicy.Mode.FILE_ZIP));
        check(has(opts(new FileDetector.Facts(),csvFile),ConvertPolicy.Mode.CSV_JSON));
        FileDetector.Result wav=new FileDetector.Result(FileDetector.Kind.AUDIO,"WAV 音频",false);
        FileDetector.Facts hires=new FileDetector.Facts();hires.audio=true;hires.audioRate=96000;
        check(has(opts(hires,wav),ConvertPolicy.Mode.AAC_128)&&has(opts(hires,wav),ConvertPolicy.Mode.AUDIO_WAV));
        FileDetector.Facts odd=new FileDetector.Facts();odd.audio=true;odd.audioRate=37800;
        check(!has(opts(odd,wav),ConvertPolicy.Mode.AAC_128)&&has(opts(odd,wav),ConvertPolicy.Mode.AUDIO_WAV));
        // A UTF-16LE BOM (FF FE) is text, not an MPEG audio frame; real MPEG frames stay audio.
        byte[] utf16={(byte)0xFF,(byte)0xFE,'a',0,',',0,'b',0,'\n',0};
        check(FileDetector.detect(utf16,utf16.length,null,"a.txt").kind==FileDetector.Kind.TEXT);
        check(FileDetector.detect(utf16,utf16.length,null,"a.csv").kind==FileDetector.Kind.CSV);
        check(one(bytes(0xFF,0xFB,0x90,0x00),null,null).kind==FileDetector.Kind.AUDIO);
        check(one(bytes(0xFF,0xF1,0x50,0x80),null,null).kind==FileDetector.Kind.AUDIO);
        // v1.0.3: the whole file is checked, so a doomed text conversion is never listed.
        check(!has(checked(FileDetector.Kind.TEXT,new byte[TextConvert.MAX_BYTES+1]),ConvertPolicy.Mode.TEXT_UTF8));
        byte[] atLimit=new byte[TextConvert.MAX_BYTES];java.util.Arrays.fill(atLimit,(byte)'a');
        check(has(checked(FileDetector.Kind.TEXT,atLimit),ConvertPolicy.Mode.TEXT_UTF8));
        byte[] lateBig5=java.util.Arrays.copyOf(atLimit,9000);lateBig5[8000]=(byte)0xA4;lateBig5[8001]=(byte)0xA4;
        check(!has(checked(FileDetector.Kind.CSV,lateBig5),ConvertPolicy.Mode.CSV_JSON));
        byte[] quotes="size,note\n5\",ok\n".getBytes(StandardCharsets.UTF_8);
        List<ConvertPolicy.Mode> q=checked(FileDetector.Kind.CSV,quotes);
        check(!has(q,ConvertPolicy.Mode.CSV_JSON)&&has(q,ConvertPolicy.Mode.TEXT_UTF8)&&has(q,ConvertPolicy.Mode.FILE_ZIP));
        check(has(checked(FileDetector.Kind.CSV,"a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)),ConvertPolicy.Mode.CSV_JSON));
        FileDetector.Result empty=FileDetector.detect(new byte[0],0,null,"empty.txt");
        check(opts(null,empty).isEmpty());
        check(opts(null,png,empty).isEmpty());
        System.out.println("FileDetectorTest: "+checks+" checks passed");
    }
    private static List<ConvertPolicy.Mode> checked(FileDetector.Kind kind,byte[] all){
        FileDetector.Facts facts=new FileDetector.Facts();
        FileDetector.checkWholeText(kind,all,all.length,facts);
        return opts(facts,new FileDetector.Result(kind,"x",false));
    }
}
