package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Bounds ZIP metadata before ZipFile can allocate its central-directory tables.
 * Reads at most the 64 KiB EOCD tail and fixed-size headers; never maps the ZIP.
 * Supports single-disk ZIP64, including offsets above 4 GiB.
 * Format reference: PKWARE APPNOTE 4.3 and 4.5.3, https://pkware.cachefly.net/webdocs/casestudies/APPNOTE.TXT
 */
final class ZipSafety {
    static final long MAX_CENTRAL_BYTES = 16L * 1024 * 1024;
    static final long MAX_NAME_BYTES = 1024L * 1024;
    static final long MAX_ENTRIES = 10000;
    private static final long UINT32_MAX = 0xffffffffL;
    private ZipSafety() {}

    static void check(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long length = in.length();
            if (length < 22) throw invalid("文件没有 ZIP 结束记录");
            int tailSize = (int)Math.min(length, 22L + 65535);
            byte[] tail = new byte[tailSize]; long tailStart = length - tailSize;
            in.seek(tailStart); in.readFully(tail);
            int endIndex = -1;
            for (int i = tail.length - 22; i >= 0; i--) {
                if (u32(tail, i) == 0x06054b50L && i + 22L + u16(tail, i + 20) == tail.length) {
                    endIndex = i; break;
                }
            }
            if (endIndex < 0) throw invalid("ZIP 结束记录损坏或包含不支持的尾随数据");
            long endOffset = tailStart + endIndex;
            int disk = u16(tail, endIndex + 4), centralDisk = u16(tail, endIndex + 6);
            long entriesDisk = u16(tail, endIndex + 8), entries = u16(tail, endIndex + 10);
            long centralSize = u32(tail, endIndex + 12), centralOffset = u32(tail, endIndex + 16);
            boolean required64 = disk == 65535 || centralDisk == 65535 || entriesDisk == 65535 || entries == 65535
                    || centralSize == UINT32_MAX || centralOffset == UINT32_MAX;
            boolean locator = false;
            if (endOffset >= 20) { in.seek(endOffset - 20); locator = u32(in) == 0x07064b50L; }
            long metadataEnd = endOffset;
            if (required64 || locator) {
                if (!locator) throw invalid("ZIP64 定位记录缺失");
                in.seek(endOffset - 16);
                long zip64Disk = u32(in), zip64Offset = u64(in), disks = u32(in);
                if (zip64Disk != 0 || disks != 1) throw invalid("不支持分卷 ZIP");
                if (zip64Offset > endOffset - 20 - 56 || zip64Offset < 0) throw invalid("ZIP64 结束记录越界");
                in.seek(zip64Offset);
                if (u32(in) != 0x06064b50L) throw invalid("ZIP64 结束记录签名无效");
                long recordSize = u64(in);
                if (recordSize < 44 || recordSize > MAX_CENTRAL_BYTES || recordSize != endOffset - 20 - zip64Offset - 12)
                    throw invalid("ZIP64 结束记录长度无效");
                in.skipBytes(4); // Versions.
                long disk64 = u32(in), centralDisk64 = u32(in), entriesDisk64 = u64(in), entries64 = u64(in);
                long size64 = u64(in), offset64 = u64(in);
                if (disk64 != 0 || centralDisk64 != 0 || entriesDisk64 != entries64)
                    throw invalid("不支持分卷 ZIP64");
                if ((disk != 65535 && disk != disk64) || (centralDisk != 65535 && centralDisk != centralDisk64)
                        || (entriesDisk != 65535 && entriesDisk != entriesDisk64) || (entries != 65535 && entries != entries64)
                        || (centralSize != UINT32_MAX && centralSize != size64) || (centralOffset != UINT32_MAX && centralOffset != offset64))
                    throw invalid("ZIP 与 ZIP64 目录信息不一致");
                entries = entries64; centralSize = size64; centralOffset = offset64; metadataEnd = zip64Offset;
            } else if (disk != 0 || centralDisk != 0 || entriesDisk != entries) throw invalid("不支持分卷 ZIP");
            if (entries > MAX_ENTRIES) throw invalid("ZIP 条目超过 10000 个");
            if (centralSize > MAX_CENTRAL_BYTES) throw invalid("ZIP 目录元数据超过 16 MiB");
            if (centralOffset > metadataEnd || centralSize != metadataEnd - centralOffset
                    || centralSize < entries * 46L) throw invalid("ZIP 目录范围或长度无效");
            long limit = centralOffset + centralSize, cursor = centralOffset, names = 0;
            byte[] header = new byte[46];
            for (long index = 0; index < entries; index++) {
                if (cursor > limit - header.length) throw invalid("ZIP 目录条目截断");
                in.seek(cursor); in.readFully(header);
                if (u32(header, 0) != 0x02014b50L) throw invalid("ZIP 目录条目签名无效");
                int nameLength = u16(header, 28), extraLength = u16(header, 30), commentLength = u16(header, 32);
                long next = cursor + 46L + nameLength + extraLength + commentLength;
                if (nameLength == 0 || nameLength > 4096 || next > limit) throw invalid("ZIP 文件名或条目范围无效");
                names += nameLength;
                if (names > MAX_NAME_BYTES) throw invalid("ZIP 文件名总长度超过 1 MiB");
                long compressed = u32(header, 20), uncompressed = u32(header, 24), local = u32(header, 42);
                long entryDisk = u16(header, 34);
                boolean needSize = uncompressed == UINT32_MAX, needCompressed = compressed == UINT32_MAX;
                boolean needLocal = local == UINT32_MAX, needDisk = entryDisk == 65535;
                boolean found64 = false;
                byte[] extraBytes = new byte[extraLength];
                in.seek(cursor + 46L + nameLength); in.readFully(extraBytes);
                for (int extra = 0; extra < extraLength;) {
                    if (extra > extraLength - 4) throw invalid("ZIP 扩展字段截断");
                    int id = u16(extraBytes, extra), size = u16(extraBytes, extra + 2), fieldEnd = extra + 4 + size;
                    if (fieldEnd > extraLength) throw invalid("ZIP 扩展字段长度无效");
                    if (id == 1) {
                        if (found64) throw invalid("重复 ZIP64 扩展字段");
                        found64 = true;
                        int needed = (needSize ? 8 : 0) + (needCompressed ? 8 : 0) + (needLocal ? 8 : 0) + (needDisk ? 4 : 0);
                        if (size < needed) throw invalid("ZIP64 条目缺少必要数值");
                        int value = extra + 4;
                        if (needSize) { uncompressed = u64(extraBytes, value); value += 8; }
                        if (needCompressed) { compressed = u64(extraBytes, value); value += 8; }
                        if (needLocal) { local = u64(extraBytes, value); value += 8; }
                        if (needDisk) entryDisk = u32(extraBytes, value);
                    }
                    extra = fieldEnd;
                }
                if ((needSize || needCompressed || needLocal || needDisk) && !found64)
                    throw invalid("ZIP64 条目扩展字段缺失");
                if (entryDisk != 0) throw invalid("不支持分卷 ZIP 条目");
                if (local > centralOffset - 30) throw invalid("ZIP 本地条目偏移越界");
                in.seek(local); byte[] localHeader = new byte[30]; in.readFully(localHeader);
                if (u32(localHeader, 0) != 0x04034b50L) throw invalid("ZIP 本地条目签名无效");
                long data = local + 30L + u16(localHeader, 26) + u16(localHeader, 28);
                if (data > centralOffset || compressed > centralOffset - data) throw invalid("ZIP 文件内容范围越界");
                cursor = next;
            }
            // The optional central-directory digital signature has its own bounded record.
            if (cursor != limit) {
                if (cursor > limit - 6) throw invalid("ZIP 目录包含无法识别的尾部");
                in.seek(cursor);
                if (u32(in) != 0x05054b50L || cursor + 6L + u16(in) != limit)
                    throw invalid("ZIP 目录包含多余或未声明的条目");
            }
        } catch (java.io.EOFException e) { throw invalid("ZIP 元数据提前结束"); }
    }

    private static IOException invalid(String reason) { return new IOException(reason); }
    private static int u16(byte[] bytes, int offset) { return (bytes[offset] & 255) | ((bytes[offset+1] & 255) << 8); }
    private static long u32(byte[] bytes, int offset) {
        return (bytes[offset] & 255L) | ((bytes[offset+1] & 255L) << 8) | ((bytes[offset+2] & 255L) << 16) | ((bytes[offset+3] & 255L) << 24);
    }
    private static long u64(byte[] bytes, int offset) throws IOException {
        long value = u32(bytes, offset) | (u32(bytes, offset + 4) << 32);
        if (value < 0) throw invalid("ZIP64 数值超过支持范围");
        return value;
    }
    private static int u16(RandomAccessFile in) throws IOException { return Short.reverseBytes(in.readShort()) & 0xffff; }
    private static long u32(RandomAccessFile in) throws IOException { return Integer.reverseBytes(in.readInt()) & UINT32_MAX; }
    private static long u64(RandomAccessFile in) throws IOException {
        long value = Long.reverseBytes(in.readLong());
        if (value < 0) throw invalid("ZIP64 数值超过支持范围");
        return value;
    }
}
