package com.often591.modify;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Detect content, not suffixes; never execute the archive. */
enum ArchiveFormat {
    ZIP, RAR, RAR5, SEVEN_Z, TAR, GZIP, BZIP2, XZ, ZSTD, LZ4, UNKNOWN;

    boolean compressedStream() {
        return this == GZIP || this == BZIP2 || this == XZ || this == ZSTD || this == LZ4;
    }
    static ArchiveFormat detect(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) { return detect(in); }
    }
    static ArchiveFormat detect(InputStream in) throws IOException {
        byte[] prefix = new byte[512]; int count = 0;
        while (count < prefix.length) {
            int n = in.read(prefix, count, prefix.length - count);
            if (n < 0) break;
            if (n == 0) throw new IOException("无法读取文件头");
            count += n;
        }
        return detect(prefix, count);
    }
    static ArchiveFormat detect(byte[] b, int length) {
        if (match(b,length,0x50,0x4b,0x03,0x04) || match(b,length,0x50,0x4b,0x05,0x06)
                || match(b,length,0x50,0x4b,0x07,0x08)) return ZIP;
        if (match(b,length,0x52,0x61,0x72,0x21,0x1a,0x07,0x01,0x00)) return RAR5;
        if (match(b,length,0x52,0x61,0x72,0x21,0x1a,0x07,0x00)) return RAR;
        if (match(b,length,0x37,0x7a,0xbc,0xaf,0x27,0x1c)) return SEVEN_Z;
        if (match(b,length,0x1f,0x8b,0x08)) return GZIP;
        if (match(b,length,0x42,0x5a,0x68) && length >= 4 && b[3] >= '1' && b[3] <= '9') return BZIP2;
        if (match(b,length,0xfd,0x37,0x7a,0x58,0x5a,0x00)) return XZ;
        if (match(b,length,0x28,0xb5,0x2f,0xfd)) return ZSTD;
        if (match(b,length,0x04,0x22,0x4d,0x18)) return LZ4;
        if (tarHeader(b,length)) return TAR;
        return UNKNOWN;
    }
    private static boolean match(byte[] b, int count, int... magic) {
        if (count < magic.length) return false;
        for (int i=0;i<magic.length;i++) if ((b[i]&255)!=magic[i]) return false;
        return true;
    }
    private static boolean tarHeader(byte[] b,int length) {
        if (length < 512 || b[0] == 0) return false;
        long recorded=0; boolean digit=false, ended=false;
        for(int i=148;i<156;i++) {
            int x=b[i]&255;
            if (x==' ' || x==0) { if(digit) ended=true; continue; }
            if (ended || x<'0'||x>'7') return false;
            digit=true; recorded=recorded*8+x-'0';
        }
        if (!digit) return false;
        long actual=0; for(int i=0;i<512;i++) actual+=i>=148&&i<156?32:(b[i]&255);
        return actual==recorded;
    }
}
