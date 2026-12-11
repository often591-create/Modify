package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import me.zhanghai.android.libarchive.Archive;
import me.zhanghai.android.libarchive.ArchiveEntry;

/** Only selected built-in formats and filters. Never extract links or run external commands. */
final class NativeArchiveDecoder implements ArchiveDecoder {
    @Override public Reader open(File file, ArchiveFormat format) throws IOException {
        ArchivePreflight.check(file, format);
        try { return new Session(file,format); }
        catch (LinkageError e) { throw new IOException("扩展解压模块无法在此设备加载",e); }
    }
    private static final class Session implements Reader {
        private long handle;
        private final Rar5Integrity integrity;
        private boolean directory;
        private final ByteBuffer buffer=ByteBuffer.allocateDirect(65536);
        Session(File file, ArchiveFormat format) throws IOException {
            integrity = format == ArchiveFormat.RAR5 ? Rar5Integrity.read(file) : null;
            handle=Archive.readNew();
            if(handle==0) throw new IOException("无法建立解压会话");
            try {
                Archive.setCharset(handle,"UTF-8".getBytes(StandardCharsets.UTF_8));
                Archive.readSupportFilterNone(handle);
                // Enable only the detected filter; compressed content is decoded to a
                // single raw payload so its inner format re-enters ArchiveReader's depth
                // and size checks rather than being recursively opened by this adapter.
                switch(format) {
                    case GZIP: Archive.readSupportFilterGzip(handle); break;
                    case BZIP2: Archive.readSupportFilterBzip2(handle); break;
                    case XZ: Archive.readSupportFilterXz(handle); break;
                    case ZSTD: Archive.readSupportFilterZstd(handle); break;
                    case LZ4: Archive.readSupportFilterLz4(handle); break;
                    default: break;
                }
                if(format.compressedStream()) {
                    Archive.readSupportFormatRaw(handle);
                } else switch(format) {
                    case TAR: Archive.readSupportFormatTar(handle); break;
                    case RAR: Archive.readSupportFormatRar(handle); break;
                    case RAR5: Archive.readSupportFormatRar5(handle); break;
                    case SEVEN_Z: Archive.readSupportFormat7zip(handle); break;
                    default: throw new IOException("不支持该扩展压缩格式");
                }
                Archive.readOpenFileName(handle,file.getAbsolutePath().getBytes(StandardCharsets.UTF_8),65536);
            } catch (IOException | RuntimeException | LinkageError e) {
                try { close(); } catch(IOException | RuntimeException | LinkageError suppressed) { e.addSuppressed(suppressed); }
                throw e;
            }
        }
        @Override public Entry next() throws IOException {
            if(integrity!=null) integrity.beforeNext();
            long entry=Archive.readNextHeader(handle);
            if(entry==0) {
                if(integrity!=null) integrity.finishArchive();
                return null;
            }
            if(ArchiveEntry.isEncrypted(entry)) throw new IOException("压缩包已加密，目前不支持密码解压");
            int type=ArchiveEntry.filetype(entry);
            boolean raw=(Archive.format(handle)&Archive.FORMAT_BASE_MASK)==Archive.FORMAT_RAW;
            if(ArchiveEntry.hardlink(entry)!=null || ArchiveEntry.symlink(entry)!=null
                    || (type!=ArchiveEntry.AE_IFREG && type!=ArchiveEntry.AE_IFDIR))
                throw new IOException("压缩包含链接或特殊文件，已拒绝");
            String name;
            if(raw) name="payload";
            else {
                byte[] bytes=ArchiveEntry.pathname(entry);
                if(bytes==null || bytes.length>4096) throw new IOException("压缩包文件名无效");
                name=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                name=name.replace('\\','/');
                if((Archive.format(handle)&Archive.FORMAT_BASE_MASK)==Archive.FORMAT_TAR) {
                    while(name.startsWith("./")) name=name.substring(2);
                    if(type==ArchiveEntry.AE_IFDIR && (name.equals(".") || name.isEmpty())) name=".";
                }
            }
            if(Archive.filterCount(handle)>2) throw new IOException("压缩过滤器嵌套超过安全上限");
            long size=ArchiveEntry.sizeIsSet(entry)?ArchiveEntry.size(entry):-1;
            directory=type==ArchiveEntry.AE_IFDIR;
            if(integrity!=null) integrity.begin(name,size,directory);
            return new Entry(name,size,directory,raw);
        }
        @Override public int read(byte[] out,int offset,int length) throws IOException {
            if(length==0) return 0;
            if(directory && integrity!=null) {
                integrity.finishEntry();
                return -1;
            }
            buffer.clear();buffer.limit(Math.min(length,buffer.capacity()));
            Archive.readData(handle,buffer);
            int count=buffer.position();
            if(count==0) {
                if(integrity!=null) integrity.finishEntry();
                return -1;
            }
            buffer.flip();buffer.get(out,offset,count);
            if(integrity!=null) integrity.update(out,offset,count);
            return count;
        }
        @Override public void close() throws IOException {
            long value=handle;handle=0;if(value!=0)Archive.free(value);
        }
    }
}
