package com.often591.modify;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Reject unsupported RAR volumes before a completed entry in volume one can appear standalone. */
final class ArchivePreflight {
    private ArchivePreflight() {}
    static void check(File file, ArchiveFormat format) throws IOException {
        if (format != ArchiveFormat.RAR && format != ArchiveFormat.RAR5) return;
        try (InputStream input = new FileInputStream(file)) {
            int[] signature = format == ArchiveFormat.RAR
                    ? new int[]{'R','a','r','!',26,7,0} : new int[]{'R','a','r','!',26,7,1,0};
            for (int value : signature) if (byteValue(input) != value) throw invalid();
            if (format == ArchiveFormat.RAR) {
                byteValue(input); byteValue(input); // Header CRC is checked by libarchive.
                int type = byteValue(input);
                int flags = byteValue(input) | byteValue(input) << 8;
                int size = byteValue(input) | byteValue(input) << 8;
                if (type != 0x73 || size < 13) throw invalid();
                if ((flags & 0x101) != 0) throw volumes();
                if ((flags & 0x80) != 0) throw encrypted();
                for (int i = 0; i < 6; i++) byteValue(input);
            } else {
                for (int i = 0; i < 4; i++) byteValue(input); // Header CRC, checked by libarchive.
                long size = variable(input, null);
                if (size < 3 || size > 2 * 1024 * 1024) throw invalid();
                long[] remaining = {size};
                long type = variable(input, remaining);
                if (type == 4) throw encrypted();
                if (type != 1) throw invalid();
                long flags = variable(input, remaining);
                if ((flags & 1) != 0) {
                    long extra = variable(input, remaining);
                    if (extra > remaining[0]) throw invalid();
                }
                if ((flags & 2) != 0 && variable(input, remaining) != 0) throw invalid();
                long archiveFlags = variable(input, remaining);
                if ((archiveFlags & 3) != 0) throw volumes();
            }
        }
    }
    private static long variable(InputStream input, long[] remaining) throws IOException {
        long value = 0;
        for (int shift = 0; shift < 63; shift += 7) {
            if (remaining != null && remaining[0]-- <= 0) throw invalid();
            int next = byteValue(input);
            value |= (long)(next & 127) << shift;
            if ((next & 128) == 0) return value;
        }
        throw invalid();
    }
    private static int byteValue(InputStream input) throws IOException {
        int value = input.read(); if (value < 0) throw invalid(); return value;
    }
    private static IOException invalid() { return new IOException("RAR 文件头损坏或不受支持"); }
    private static IOException volumes() { return new IOException("不支持分卷 RAR，请提供完整的单卷压缩包；不会只安装其中一部分"); }
    private static IOException encrypted() { return new IOException("压缩包已加密，目前不支持密码解压"); }
}
