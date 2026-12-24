package com.often591.modify;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;

/** Local file/data/archive conversions with bounded output and no shell execution. */
final class ExtendedConvert {
    static final long LIMIT=ConvertPolicy.MAX_INPUT_BYTES;
    static void check(AtomicBoolean cancel)throws IOException{
        if(cancel.get()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("已取消转换");
    }
    static String displayName(Context app,Uri uri,int index){
        String name=null;
        try(Cursor cursor=app.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst())name=cursor.getString(0);
        }catch(RuntimeException ignored){}
        if(name==null||name.isEmpty())return "file-"+(index+1);
        name=name.replace('/','_').replace('\\','_').replace(':','_').replace('\n','_').replace('\r','_').replace('\0','_');
        if(name.equals(".")||name.equals("..")||name.length()>200)return "file-"+(index+1);
        return name;
    }
    static long querySize(Context app,Uri uri){
        if(uri==null)return -1L;
        try(Cursor cursor=app.getContentResolver().query(uri,new String[]{OpenableColumns.SIZE},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()&&!cursor.isNull(0)){
                long size=cursor.getLong(0);
                if(size>=0)return size;
            }
        }catch(RuntimeException ignored){}
        try(android.content.res.AssetFileDescriptor afd=app.getContentResolver().openAssetFileDescriptor(uri,"r")){
            if(afd!=null){
                long length=afd.getLength();
                if(length>=0)return length;
            }
        }catch(IOException|RuntimeException ignored){}
        return -1L;
    }
    static OutputStream boundedOutput(File file)throws IOException{
        return new FilterOutputStream(new FileOutputStream(file)){
            long count;
            void reserve(int n)throws IOException{
                if(n>LIMIT-count||file.getParentFile().getUsableSpace()<n+32L*1024*1024)throw new IOException("输出超过 1 GiB 或剩余空间不足");
                count+=n;
            }
            @Override public void write(int b)throws IOException{reserve(1);out.write(b);}
            @Override public void write(byte[] b,int off,int len)throws IOException{reserve(len);out.write(b,off,len);}
        };
    }
    private static OutputStream shield(OutputStream out){return new FilterOutputStream(out){@Override public void close()throws IOException{flush();}@Override public void write(byte[] b,int o,int l)throws IOException{out.write(b,o,l);}};}
    /** Detection and conversion share this, so JSON → CSV is only listed when it will succeed. */
    static boolean convertsToCsv(String text){
        Writer discard=new Writer(){
            @Override public void write(char[] c,int off,int len){}
            @Override public void flush(){}
            @Override public void close(){}
        };
        try{jsonToCsv(text,discard,new AtomicBoolean());return true;}
        catch(IOException|RuntimeException e){return false;}
    }
    private static void jsonToCsv(String text,Writer csv,AtomicBoolean cancel)throws IOException{
        JsonReader json=new JsonReader(new StringReader(text));
        json.setLenient(false);
        int cells=0,rows=0;
        try{
            json.beginArray();while(json.hasNext()){
                check(cancel);if(++rows>TextConvert.MAX_CELLS)throw new IOException("JSON 行数过多");
                json.beginArray();boolean first=true;
                while(json.hasNext()){
                    if(++cells>TextConvert.MAX_CELLS||json.peek()!=JsonToken.STRING)throw new IOException("仅支持字符串二维数组，拒绝自动改变数字、对象或 null");
                    if(!first)csv.write(',');first=false;TextConvert.csvCell(csv,json.nextString());
                }
                if(first)throw new IOException("不能无损表示空数组行");
                json.endArray();csv.write("\r\n");
            }
            json.endArray();if(json.peek()!=JsonToken.END_DOCUMENT)throw new IOException("JSON 末尾有额外数据");
        }catch(IllegalStateException e){throw new IOException("需要 JSON 二维字符串数组",e);}
        csv.flush();
    }
    static void convert(Context app,List<File> inputs,List<String> names,OutputStream out,ConvertPolicy.Mode mode,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        check(cancel);
        switch(mode){
            case CSV_HTML: {
                Writer html = new BufferedWriter(new OutputStreamWriter(shield(out), StandardCharsets.UTF_8));
                TextConvert.table(TextConvert.read(inputs.get(0)), html, cancel::get);
                html.flush();
                break;
            }
            case CSV_JSON: {
                List<List<String>> rows=TextConvert.csv(TextConvert.read(inputs.get(0)));
                JsonWriter json=new JsonWriter(new OutputStreamWriter(shield(out),StandardCharsets.UTF_8));
                json.beginArray();for(List<String> row:rows){check(cancel);json.beginArray();for(String s:row)json.value(s);json.endArray();}json.endArray();json.flush();break;
            }
            case JSON_CSV:
                jsonToCsv(TextConvert.read(inputs.get(0)),new OutputStreamWriter(shield(out),StandardCharsets.UTF_8),cancel);break;
            case TEXT_HTML:out.write(TextConvert.html(TextConvert.read(inputs.get(0))).getBytes(StandardCharsets.UTF_8));break;
            case TEXT_UTF8:out.write(TextConvert.read(inputs.get(0)).getBytes(StandardCharsets.UTF_8));break;
            case TEXT_UTF16:out.write(new byte[]{(byte)255,(byte)254});out.write(TextConvert.read(inputs.get(0)).getBytes(StandardCharsets.UTF_16LE));break;
            case FILE_ZIP:{
                try(ZipOutputStream zip=new ZipOutputStream(shield(out))){
                    Set<String> used=new HashSet<>();
                    for(int i=0;i<inputs.size();i++){
                        String name=i<names.size()?names.get(i):"file-"+(i+1);
                        ArchivePolicy.safeName(name);
                        String unique=name;for(int n=2;!used.add(unique);n++)unique=n+"-"+name;
                        zip.putNextEntry(new ZipEntry(unique));
                        try(InputStream in=new FileInputStream(inputs.get(i))){copy(in,zip,cancel,LIMIT,null);}
                        zip.closeEntry();progress.update(i+1,inputs.size(),"压缩 "+unique);
                    }
                    zip.finish();
                }break;
            }
            case FILE_GZIP:{
                try(GZIPOutputStream gzip=new GZIPOutputStream(shield(out));InputStream in=new FileInputStream(inputs.get(0))){copy(in,gzip,cancel,LIMIT,null);gzip.finish();}
                break;
            }
            case ARCHIVE_ZIP:repack(app,inputs.get(0),out,cancel,progress);break;
            case DOCX_TEXT:try{out.write(OfficeText.docx(inputs.get(0),()->check(cancel)).getBytes(StandardCharsets.UTF_8));}catch(OutOfMemoryError e){throw new IOException("文件内容过大，内存不足",e);}break;
            case PPTX_TEXT:try{out.write(OfficeText.pptx(inputs.get(0),()->check(cancel)).getBytes(StandardCharsets.UTF_8));}catch(OutOfMemoryError e){throw new IOException("文件内容过大，内存不足",e);}break;
            case XLSX_CSV:try{String csv=OfficeText.xlsx(inputs.get(0),()->check(cancel));out.write(new byte[]{(byte)0xEF,(byte)0xBB,(byte)0xBF});out.write(csv.getBytes(StandardCharsets.UTF_8));}catch(OutOfMemoryError e){throw new IOException("文件内容过大，内存不足",e);}break;
            case TXT_PDF:DocPdf.text(TextConvert.read(inputs.get(0)),out,cancel);break;
            case DOCX_PDF:DocPdf.text(OfficeText.docx(inputs.get(0),()->check(cancel)),out,cancel);break;
            case PPTX_PDF:DocPdf.text(OfficeText.pptx(inputs.get(0),()->check(cancel)),out,cancel);break;
            case CSV_PDF:DocPdf.table(TextConvert.csv(TextConvert.read(inputs.get(0))),out,cancel);break;
            case XLSX_PDF:DocPdf.table(sheetRows(inputs.get(0),cancel),out,cancel);break;
            case TXT_DOCX:OfficeWrite.docx(TextConvert.read(inputs.get(0)),shield(out));break;
            case CSV_XLSX:OfficeWrite.xlsx(TextConvert.csv(TextConvert.read(inputs.get(0))),shield(out));break;
            case XLSX_JSON:writeJson(sheetRows(inputs.get(0),cancel),out,cancel);break;
            case XLSX_HTML:{
                Writer html=new BufferedWriter(new OutputStreamWriter(shield(out),StandardCharsets.UTF_8));
                TextConvert.table(OfficeText.xlsx(inputs.get(0),()->check(cancel)),html,cancel::get);
                html.flush();break;
            }
            case JSONOBJ_CSV:{
                Writer csv=new BufferedWriter(new OutputStreamWriter(shield(out),StandardCharsets.UTF_8));
                csv.write('\uFEFF');
                for(List<String> row:records(TextConvert.read(inputs.get(0)))){
                    check(cancel);
                    for(int i=0;i<row.size();i++){if(i>0)csv.write(',');csv.write(OfficeText.csv(row.get(i)));}
                    csv.write("\r\n");
                }
                csv.flush();break;
            }
            case JSONOBJ_XLSX:OfficeWrite.xlsx(records(TextConvert.read(inputs.get(0))),shield(out));break;
            case PDF_TEXT:PdfTools.text(app,inputs.get(0),out);break;
            case PDF_MERGE:PdfTools.merge(app,inputs,out,cancel);break;
            case PDF_SPLIT:PdfTools.split(app,inputs.get(0),shield(out),cancel);break;
            default:throw new IOException("转换模式需要媒体文件输出");
        }
        check(cancel);progress.update(1,1,"转换完成");
    }
    private static List<List<String>> sheetRows(File file,AtomicBoolean cancel)throws IOException{
        return TextConvert.csv(OfficeText.xlsx(file,()->check(cancel)));
    }
    private static void writeJson(List<List<String>> rows,OutputStream out,AtomicBoolean cancel)throws IOException{
        JsonWriter json=new JsonWriter(new OutputStreamWriter(shield(out),StandardCharsets.UTF_8));
        json.beginArray();for(List<String> row:rows){check(cancel);json.beginArray();for(String s:row)json.value(s);json.endArray();}json.endArray();json.flush();
    }
    static boolean convertsRecords(String text){
        try{records(text);return true;}catch(IOException|RuntimeException e){return false;}
    }
    /** [{"a":1},{"b":"x"}] → header row plus one row per object. Nested values are refused. */
    private static List<List<String>> records(String text)throws IOException{
        JsonReader json=new JsonReader(new StringReader(text));
        List<String> keys=new ArrayList<>();List<Map<String,String>> objects=new ArrayList<>();
        int cells=0;
        try{
            json.beginArray();
            while(json.hasNext()){
                Map<String,String> object=new HashMap<>();
                json.beginObject();
                while(json.hasNext()){
                    String key=json.nextName(),value;
                    JsonToken token=json.peek();
                    if(token==JsonToken.STRING||token==JsonToken.NUMBER)value=json.nextString();
                    else if(token==JsonToken.BOOLEAN)value=String.valueOf(json.nextBoolean());
                    else if(token==JsonToken.NULL){json.nextNull();value="";}
                    else throw new IOException("不支持嵌套的 JSON");
                    if(!keys.contains(key)){if(keys.size()>=200)throw new IOException("JSON 字段过多");keys.add(key);}
                    object.put(key,value);
                    if(++cells>TextConvert.MAX_CELLS)throw new IOException("JSON 数据过多");
                }
                json.endObject();objects.add(object);
                if(objects.size()>TextConvert.MAX_CELLS)throw new IOException("JSON 行数过多");
            }
            json.endArray();
            if(json.peek()!=JsonToken.END_DOCUMENT)throw new IOException("JSON 末尾有额外数据");
        }catch(IllegalStateException e){throw new IOException("需要由对象组成的 JSON 数组",e);}
        if(keys.isEmpty()||(long)keys.size()*objects.size()>TextConvert.MAX_CELLS)throw new IOException("JSON 没有可转换的数据或过大");
        List<List<String>> rows=new ArrayList<>();rows.add(keys);
        for(Map<String,String> object:objects){
            List<String> row=new ArrayList<>();
            for(String key:keys){String v=object.get(key);row.add(v==null?"":v);}
            rows.add(row);
        }
        return rows;
    }
    static long copy(InputStream in,OutputStream out,AtomicBoolean cancel,long max,CRC32 crc)throws IOException{
        byte[] buffer=new byte[65536];long size=0;
        for(int n;(n=in.read(buffer))!=-1;){
            check(cancel);if(n==0)throw new IOException("读取无进展");
            if(n>max-size)throw new IOException("数据超过安全上限");
            size+=n;out.write(buffer,0,n);if(crc!=null)crc.update(buffer,0,n);
        }return size;
    }
    private static void repack(Context app,File file,OutputStream out,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        ArchiveFormat format=ArchiveFormat.detect(file);
        if(format==ArchiveFormat.UNKNOWN||format.compressedStream())throw new IOException("当前重压缩支持 ZIP、RAR/RAR5、7Z、TAR；单流压缩文件暂不支持重封装");
        Set<String> used=new HashSet<>();long expanded=0;int count=0;
        try(ZipOutputStream target=new ZipOutputStream(shield(out))){
            if(format==ArchiveFormat.ZIP){
                ZipSafety.check(file);
                try(ZipFile zip=ZipNames.open(file)){
                    if(zip.getEntry("AndroidManifest.xml")!=null||zip.getEntry("BundleConfig.pb")!=null)throw new IOException("Android 安装包不能作为普通压缩包重写");
                    Enumeration<? extends ZipEntry> entries=zip.entries();
                    while(entries.hasMoreElements()){
                        check(cancel);ZipEntry e=entries.nextElement();
                        String name=ArchivePolicy.safeName(e.getName());
                        if(!used.add(name)||++count>ArchivePolicy.MAX_ENTRIES)throw new IOException("重复或过多条目");
                        long size=e.getSize();ArchivePolicy.sizes(e.getCompressedSize(),size,expanded);
                        target.putNextEntry(new ZipEntry(name+(e.isDirectory()?"/":"")));
                        CRC32 crc=new CRC32();long actual;
                        try(InputStream in=zip.getInputStream(e)){actual=copy(in,target,cancel,Math.min(LIMIT-expanded,size),crc);}
                        if(actual!=size||crc.getValue()!=e.getCrc())throw new IOException("ZIP 条目完整性检查失败");
                        expanded+=actual;target.closeEntry();progress.update(count,-1,"重新压缩 "+name);
                    }
                }
            }else{
                try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app,new ArchiveReader.Progress(){
                    public boolean cancelled(){return cancel.get();}
                    public void update(long done,long total,String stage){}
                });ArchiveDecoder.Reader reader=decoder.open(file,format)){
                    byte[] buffer=new byte[65536];
                    for(ArchiveDecoder.Entry e;(e=reader.next())!=null;){
                        check(cancel);if(e.directory&&".".equals(e.name))continue;
                        String name=ArchivePolicy.safeName(e.name);
                        if(!used.add(name)||++count>ArchivePolicy.MAX_ENTRIES||e.size>LIMIT-expanded)throw new IOException("重复、过多或过大条目");
                        target.putNextEntry(new ZipEntry(name+(e.directory?"/":"")));
                        long length=0;
                        for(int n;(n=reader.read(buffer,0,buffer.length))!=-1;){
                            check(cancel);
                            if(n<=0||e.directory||n>LIMIT-expanded||e.size>=0&&n>e.size-length)throw new IOException("条目大小异常");
                            length+=n;expanded+=n;target.write(buffer,0,n);
                            if(expanded>16*1024*1024L&&expanded/Math.max(1,file.length())>1000)throw new IOException("压缩比异常");
                        }
                        if(e.size>=0&&e.size!=length)throw new IOException("条目不完整");
                        target.closeEntry();progress.update(count,-1,"重新压缩 "+name);
                    }
                }
            }
            target.finish();
        }
    }
    static void media(Context app,File source,File target,ConvertPolicy.Mode mode,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        MediaConvert.convert(app,source,target,mode,cancel,progress);
    }
}
