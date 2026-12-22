package com.often591.modify;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Unpack an archive into a brand-new folder the user picked. Never overwrites, never leaves the folder. */
final class ArchiveExtract {
    /** Where entries go; the Android implementation writes through the Storage Access Framework. */
    interface Target {
        void directory(String path)throws IOException;
        OutputStream file(String path)throws IOException;
    }
    static ConvertPolicy.Report run(Context app,Uri source,Uri tree,AtomicBoolean cancel,ConvertEngine.Progress progress,Uri[] created)throws IOException{
        File file=File.createTempFile("modify-extract-",".bin",app.getCacheDir());
        try{
            progress.update(0,-1,"读取压缩包");
            try(InputStream in=app.getContentResolver().openInputStream(source);OutputStream out=new FileOutputStream(file)){
                if(in==null)throw new IOException("无法读取压缩包");
                ExtendedConvert.copy(in,out,cancel,ConvertPolicy.MAX_INPUT_BYTES,null);
            }
            ContentResolver cr=app.getContentResolver();
            Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            Uri root=DocumentsContract.createDocument(cr,parent,DocumentsContract.Document.MIME_TYPE_DIR,
                    folderName(ExtendedConvert.displayName(app,source,0)));
            if(root==null)throw new IOException("无法在所选位置新建文件夹（Android 不允许直接选 Download 等根目录，请选其下的子文件夹）");
            if(created!=null&&created.length>0)created[0]=root;
            return extractReport(app,file,file.length(),ExtendedConvert.displayName(app,source,0),new SafTarget(cr,root),cancel,progress);
        }finally{file.delete();}
    }
    static String folderName(String name){
        String base=name==null?"":name;
        int dot=base.lastIndexOf('.');
        if(dot>0)base=base.substring(0,dot);
        base=base.replace('/','_').replace('\\','_').replace(':','_').trim();
        return base.isEmpty()||base.equals(".")||base.equals("..")?"解压结果":base;
    }
    /** Core loop, shared with the emulator tests through a plain directory target. */
    static int extract(Context app,File archive,Target target,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        return extract(app,archive,archive.getName(),target,cancel,progress);
    }
    static int extract(Context app,File archive,String sourceName,Target target,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        return extractReport(app,archive,Math.max(0L,archive.length()),sourceName,target,cancel,progress).items;
    }
    static ConvertPolicy.Report extractReport(Context app,File archive,long inputBytes,String sourceName,Target target,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        ArchiveFormat format=ArchiveFormat.detect(archive);
        if(format==ArchiveFormat.UNKNOWN)throw new IOException("无法识别压缩包格式");
        if(format.compressedStream())return extractStream(app,archive,inputBytes,format,sourceName,target,cancel,progress);
        Set<String> used=new HashSet<>();long expanded=0;int count=0;
        if(format==ArchiveFormat.ZIP){
            ZipSafety.check(archive);
            try(ZipFile zip=ZipNames.open(archive)){
                Enumeration<? extends ZipEntry> entries=zip.entries();
                while(entries.hasMoreElements()){
                    ExtendedConvert.check(cancel);ZipEntry e=entries.nextElement();
                    String name=ArchivePolicy.safeName(e.getName());
                    if(!used.add(name.toLowerCase(Locale.ROOT))||++count>ArchivePolicy.MAX_ENTRIES)throw new IOException("压缩包有重复或过多条目");
                    if(e.isDirectory()){target.directory(name);continue;}
                    long size=e.getSize();ArchivePolicy.sizes(e.getCompressedSize(),size,expanded);
                    if(size>ExtendedConvert.LIMIT-expanded)throw new IOException("解压后超过 1 GiB 安全上限");
                    CRC32 crc=new CRC32();long actual;
                    try(InputStream in=zip.getInputStream(e);OutputStream out=target.file(name)){
                        actual=ExtendedConvert.copy(in,out,cancel,size,crc);
                    }
                    if(actual!=size||crc.getValue()!=e.getCrc())throw new IOException("ZIP 条目完整性检查失败："+name);
                    expanded+=actual;progress.update(count,-1,"解压 "+name);
                }
            }
        }else{
            try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app,new ArchiveReader.Progress(){
                public boolean cancelled(){return cancel.get();}
                public void update(long done,long total,String stage){}
            });ArchiveDecoder.Reader reader=decoder.open(archive,format)){
                byte[] buffer=new byte[65536];
                for(ArchiveDecoder.Entry e;(e=reader.next())!=null;){
                    ExtendedConvert.check(cancel);
                    if(e.directory&&".".equals(e.name)){finishDirectory(reader,e);continue;}
                    String name=ArchivePolicy.safeName(e.name);
                    if(!used.add(name.toLowerCase(Locale.ROOT))||++count>ArchivePolicy.MAX_ENTRIES||e.size>ExtendedConvert.LIMIT-expanded)
                        throw new IOException("压缩包有重复、过多或过大条目");
                    // RAR5 verifies every entry, folders included; a folder must be read to its end before the next entry.
                    if(e.directory){finishDirectory(reader,e);target.directory(name);continue;}
                    long length=0;
                    try(OutputStream out=target.file(name)){
                        for(int n;(n=reader.read(buffer,0,buffer.length))!=-1;){
                            ExtendedConvert.check(cancel);
                            if(n<=0||n>ExtendedConvert.LIMIT-expanded||e.size>=0&&n>e.size-length)throw new IOException("条目大小异常");
                            length+=n;expanded+=n;out.write(buffer,0,n);
                            if(expanded>16*1024*1024L&&expanded/Math.max(1,archive.length())>1000)throw new IOException("压缩比异常，已阻止解压");
                        }
                    }
                    if(e.size>=0&&e.size!=length)throw new IOException("条目不完整："+name);
                    progress.update(count,-1,"解压 "+name);
                }
            }
        }
        if(count==0)throw new IOException("压缩包是空的");
        progress.update(1,1,"解压完成，共 "+count+" 项");
        return new ConvertPolicy.Report(inputBytes,expanded,count);
    }
    /** GZ/BZ2/XZ/ZST/LZ4 hold one stream: a TAR inside is unpacked, anything else is saved under its own name. */
    private static ConvertPolicy.Report extractStream(Context app,File archive,long inputBytes,ArchiveFormat format,String sourceName,Target target,
                                     AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        File staged=File.createTempFile("modify-unpack-",".bin",archive.getAbsoluteFile().getParentFile());
        try{
            try(RemoteArchiveDecoder decoder=new RemoteArchiveDecoder(app,new ArchiveReader.Progress(){
                public boolean cancelled(){return cancel.get();}
                public void update(long done,long total,String stage){}
            });ArchiveDecoder.Reader reader=decoder.open(archive,format);OutputStream out=ExtendedConvert.boundedOutput(staged)){
                if(reader.next()==null)throw new IOException("压缩包是空的");
                byte[] buffer=new byte[65536];long length=0;
                for(int n;(n=reader.read(buffer,0,buffer.length))!=-1;){
                    ExtendedConvert.check(cancel);
                    if(n<=0||n>ExtendedConvert.LIMIT-length)throw new IOException("条目大小异常");
                    length+=n;out.write(buffer,0,n);
                    if(length>16*1024*1024L&&length/Math.max(1,archive.length())>1000)throw new IOException("压缩比异常，已阻止解压");
                }
                if(reader.next()!=null)throw new IOException("压缩流包含异常数据");
            }
            if(ArchiveFormat.detect(staged)==ArchiveFormat.TAR)return extractReport(app,staged,inputBytes,sourceName,target,cancel,progress);
            String name=ArchivePolicy.safeName(streamName(sourceName));
            long written;
            try(InputStream in=new FileInputStream(staged);OutputStream out=target.file(name)){
                written=ExtendedConvert.copy(in,out,cancel,ExtendedConvert.LIMIT,null);
            }
            progress.update(1,1,"解压完成，共 1 项");
            return new ConvertPolicy.Report(inputBytes,written,1);
        }finally{staged.delete();}
    }
    /** "photo.jpg.gz" → "photo.jpg", "backup.tgz" → "backup.tar". */
    static String streamName(String source){
        String name=source==null?"":source.replace('/','_').replace('\\','_').replace(':','_').replace('\n','_').replace('\r','_');
        String lower=name.toLowerCase(Locale.ROOT),base=name;
        boolean matched=false;
        for(String suffix:new String[]{".tgz",".tbz2",".txz",".tzst"})
            if(!matched&&lower.endsWith(suffix)){base=name.substring(0,name.length()-suffix.length())+".tar";matched=true;}
        for(String suffix:new String[]{".gz",".bz2",".xz",".zst",".lz4"})
            if(!matched&&lower.endsWith(suffix)){base=name.substring(0,name.length()-suffix.length());matched=true;}
        return base.isEmpty()||base.equals(".")||base.equals("..")||base.equals(".tar")?"解压结果":base;
    }
    private static void finishDirectory(ArchiveDecoder.Reader reader,ArchiveDecoder.Entry e)throws IOException{
        if(e.size>0||reader.read(new byte[1],0,1)!=-1)throw new IOException("压缩包目录包含异常数据");
    }
    /** Plain directory target (tests). */
    static final class FileTarget implements Target {
        private final File root;
        FileTarget(File root){this.root=root;}
        private File at(String path)throws IOException{
            File f=new File(root,path);
            if(!f.getCanonicalPath().startsWith(root.getCanonicalPath()+File.separator))throw new IOException("路径越界");
            return f;
        }
        public void directory(String path)throws IOException{File d=at(path);if(!d.isDirectory()&&!d.mkdirs())throw new IOException("无法建立文件夹");}
        public OutputStream file(String path)throws IOException{
            File f=at(path);File p=f.getParentFile();
            if(p!=null&&!p.isDirectory()&&!p.mkdirs())throw new IOException("无法建立文件夹");
            if(f.exists())throw new IOException("拒绝覆盖已有文件");
            return new FileOutputStream(f);
        }
    }
    private static final class SafTarget implements Target {
        private final ContentResolver cr;private final Map<String,Uri> dirs=new HashMap<>();
        SafTarget(ContentResolver cr,Uri root){this.cr=cr;dirs.put("",root);}
        private Uri dir(String path)throws IOException{
            Uri known=dirs.get(path);if(known!=null)return known;
            int slash=path.lastIndexOf('/');
            Uri parent=dir(slash<0?"":path.substring(0,slash));
            Uri made=DocumentsContract.createDocument(cr,parent,DocumentsContract.Document.MIME_TYPE_DIR,path.substring(slash+1));
            if(made==null)throw new IOException("无法新建文件夹："+path);
            dirs.put(path,made);return made;
        }
        public void directory(String path)throws IOException{dir(path);}
        public OutputStream file(String path)throws IOException{
            int slash=path.lastIndexOf('/');
            Uri parent=dir(slash<0?"":path.substring(0,slash));
            String name=path.substring(slash+1);
            String ext=MimeTypeMap.getFileExtensionFromUrl(name.replace(' ','_'));
            String mime=ext==null||ext.isEmpty()?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
            Uri made=DocumentsContract.createDocument(cr,parent,mime==null?"application/octet-stream":mime,name);
            if(made==null)throw new IOException("无法新建文件："+path);
            OutputStream out=cr.openOutputStream(made,"w");
            if(out==null)throw new IOException("无法写入："+path);
            return out;
        }
    }
    private ArchiveExtract(){}
}
