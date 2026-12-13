package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Independent RAR5 integrity checks. libarchive 3.8.8 does not finalize stored
 * entries' data checksums and treats an advertised CRC32 of zero as absent.
 * Index only bounded headers, then verify each returned byte at entry EOF.
 */
final class Rar5Integrity {
    private static final int MAX_HEADER = 2 * 1024 * 1024;
    private static final class Item {
        final long size, checksum;
        final boolean directory;
        Item(long size, long checksum, boolean directory) {
            this.size = size; this.checksum = checksum; this.directory = directory;
        }
    }
    private final Map<String, Item> entries = new LinkedHashMap<>();
    private final CRC32 checksum = new CRC32();
    private Item current;
    private long count;

    static Rar5Integrity read(File file) throws IOException {
        Rar5Integrity index = new Rar5Integrity();
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long length = input.length();
            if (length < 16 || length > ArchivePolicy.MAX_SOURCE) throw invalid("来源大小无效");
            int[] magic = {'R','a','r','!',26,7,1,0};
            for (int value : magic) if (input.readUnsignedByte() != value) throw invalid("签名无效");
            long metadata = 0, names = 0, expanded = 0;
            int headers = 0; boolean main = false, end = false;
            while (input.getFilePointer() < length) {
                if (++headers > ArchivePolicy.MAX_ENTRIES) throw invalid("条目过多");
                long expected = unsigned32(input);
                CRC32 headerCrc = new CRC32(); int prefix = 0; long size = 0;
                for (int shift = 0; ; shift += 7) {
                    if (shift >= 63) throw invalid("文件头长度溢出");
                    int value = input.readUnsignedByte(); headerCrc.update(value); prefix++;
                    size |= (long)(value & 127) << shift;
                    if ((value & 128) == 0) break;
                }
                if (size < 2 || size > MAX_HEADER || size > length - input.getFilePointer()) throw invalid("文件头长度无效");
                metadata += 4 + prefix + size;
                if (metadata > ZipSafety.MAX_CENTRAL_BYTES) throw invalid("目录元数据超过 16 MiB");
                byte[] bytes = new byte[(int)size]; input.readFully(bytes); headerCrc.update(bytes);
                if (headerCrc.getValue() != expected) throw invalid("文件头 CRC 校验失败");
                Cursor header = new Cursor(bytes, 0, bytes.length);
                long type = header.variable(), flags = header.variable();
                if ((flags & 0x18) != 0) throw invalid("不支持分卷或拆分条目");
                long extra = (flags & 1) == 0 ? 0 : header.variable();
                long data = (flags & 2) == 0 ? 0 : header.variable();
                if (extra > header.remaining() || data > length - input.getFilePointer()) throw invalid("文件头或数据越界");
                int extraStart = bytes.length - (int)extra;
                header.limit = extraStart;
                if (!main && type != 1) throw invalid("缺少主文件头");
                if (type == 1) {
                    if (main || data != 0) throw invalid("重复或无效主文件头");
                    main = true;
                    if ((header.variable() & 3) != 0) throw invalid("不支持分卷 RAR");
                } else if (type == 2) {
                    long fileFlags = header.variable(), unpacked = header.variable();
                    header.variable(); // File attributes, independently checked by the native entry guard.
                    if ((fileFlags & 8) != 0 || unpacked > ArchivePolicy.MAX_SOURCE) throw invalid("未知或过大的解压大小");
                    if ((fileFlags & 2) != 0) header.skip(4); // mtime.
                    long crc = (fileFlags & 4) != 0 ? header.unsigned32() : -1;
                    long compression = header.variable();
                    long host = header.variable(), nameLength = header.variable();
                    if (host > 1 || nameLength < 1 || nameLength > 4096 || nameLength > header.remaining()) throw invalid("文件名或主机类型无效");
                    names += nameLength;
                    if (names > ZipSafety.MAX_NAME_BYTES) throw invalid("文件名总长度超过 1 MiB");
                    String name = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, header.position, (int)nameLength)).toString();
                    header.skip((int)nameLength);
                    if (header.remaining() != 0) throw invalid("文件头字段与扩展元数据位置不一致");
                    name = ArchivePolicy.safeName(name.replace('\\', '/'));
                    boolean directory = (fileFlags & 1) != 0;
                    int method = (int)((compression >> 7) & 7);
                    if (method > 5) throw invalid("不支持该压缩算法");
                    boolean blake = extras(bytes, extraStart);
                    if (directory && (unpacked != 0 || data != 0)) throw invalid("目录包含异常数据");
                    if (!directory && unpacked > 0 && crc < 0 && (method == 0 || !blake))
                        throw invalid("该条目缺少可验证的 CRC32；暂不支持无 CRC32 的存储模式或未知校验算法");
                    if (unpacked > ArchivePolicy.MAX_EXPANDED - expanded) throw invalid("总解压大小超过安全上限");
                    expanded += unpacked;
                    if (index.entries.put(name, new Item(unpacked, crc, directory)) != null) throw invalid("重复文件路径");
                } else if (type == 4) {
                    throw invalid("压缩包已加密，目前不支持密码解压");
                } else if (type == 5) {
                    if (data != 0 || (header.variable() & 1) != 0) throw invalid("分卷或无效结束记录");
                    end = true;
                } else if (type != 3 && (flags & 4) == 0) {
                    throw invalid("不支持的文件头类型");
                }
                input.seek(input.getFilePointer() + data);
                if (end) {
                    if (input.getFilePointer() != length) throw invalid("结束记录后包含额外数据");
                    break;
                }
            }
            if (!main || !end) throw invalid("压缩包未完整结束");
        }
        return index;
    }
    private static boolean extras(byte[] bytes, int start) throws IOException {
        Cursor cursor = new Cursor(bytes, start, bytes.length); boolean blake = false;
        while (cursor.remaining() > 0) {
            long length = cursor.variable();
            if (length < 1 || length > cursor.remaining()) throw invalid("扩展元数据长度无效");
            int end = cursor.position + (int)length;
            Cursor record = new Cursor(bytes, cursor.position, end);
            long type = record.variable();
            if (type == 1) throw invalid("压缩包条目已加密");
            if (type == 5) throw invalid("压缩包含链接或特殊文件，已拒绝");
            if (type == 2) {
                if (record.variable() != 0 || record.remaining() != 32) throw invalid("不支持该文件校验算法");
                blake = true;
            }
            cursor.position = end;
        }
        return blake;
    }
    void begin(String name, long size, boolean directory) throws IOException {
        beforeNext();
        Item item = entries.remove(ArchivePolicy.safeName(name));
        // Folders carry no data (checked when the headers were read); the decoder may leave their size unset.
        if (item == null || item.directory != directory || (directory ? size > 0 : item.size != size)) throw invalid("解码结果与文件头不一致");
        current = item; count = 0; checksum.reset();
    }
    void update(byte[] bytes, int offset, int length) throws IOException {
        if (current == null || length > current.size - count) throw invalid("解码数据超出声明大小");
        checksum.update(bytes, offset, length); count += length;
    }
    void finishEntry() throws IOException {
        if (current == null) return;
        if (count != current.size) throw invalid("条目数据不完整");
        if (current.checksum >= 0 && checksum.getValue() != current.checksum) throw invalid("文件 CRC 校验失败，压缩包可能损坏");
        current = null;
    }
    void beforeNext() throws IOException { if (current != null) throw invalid("上一条目尚未完整读取及校验"); }
    void finishArchive() throws IOException {
        beforeNext();
        if (!entries.isEmpty()) throw invalid("部分条目未解码或校验");
    }
    private static long unsigned32(RandomAccessFile input) throws IOException {
        long value = 0; for (int i = 0; i < 4; i++) value |= (long)input.readUnsignedByte() << (i * 8); return value;
    }
    private static final class Cursor {
        final byte[] bytes; int position, limit;
        Cursor(byte[] bytes, int position, int limit) { this.bytes = bytes; this.position = position; this.limit = limit; }
        int remaining() { return limit - position; }
        int next() throws IOException { if (position >= limit) throw invalid("文件头截断"); return bytes[position++] & 255; }
        void skip(int count) throws IOException { if (count < 0 || count > remaining()) throw invalid("文件头截断"); position += count; }
        long unsigned32() throws IOException { long value = 0; for (int i = 0; i < 4; i++) value |= (long)next() << (i * 8); return value; }
        long variable() throws IOException {
            long value = 0;
            for (int shift = 0; shift < 63; shift += 7) {
                int next = next(); value |= (long)(next & 127) << shift;
                if ((next & 128) == 0) return value;
            }
            throw invalid("文件头数值溢出");
        }
    }
    private static IOException invalid(String detail) { return new IOException("RAR5 完整性检查失败：" + detail); }
}
