package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

final class CapturePolicy {
    static final long MAX_RECORDING_BYTES = 1024L * 1024 * 1024;
    private CapturePolicy() {}
    static boolean token(String value) { return value != null && value.matches("[0-9a-f]{32}"); }
    static boolean seconds(int value) { return value >= 1 && value <= 180; }
    static boolean coordinate(int value,int limit) { return limit > 0 && limit <= 32768 && value >= 0 && value < limit; }
    static boolean swipeDuration(int value) { return value >= 50 && value <= 10000; }

    /** A terminated encoder can leave ftyp/mdat but no moov; never call that a saved video. */
    static boolean finalizedMp4(File file) throws IOException {
        long length = file.length();
        if (length < 24 || length > MAX_RECORDING_BYTES) return false;
        boolean ftyp = false, moov = false, mdat = false;
        try (RandomAccessFile input = new RandomAccessFile(file,"r")) {
            long offset = 0; int boxes = 0;
            while (offset < length) {
                if (++boxes > 100000 || length - offset < 8) return false;
                input.seek(offset);
                long size = input.readInt() & 0xffffffffL;
                int type = input.readInt(); int header = 8;
                if (size == 1) { if (length-offset < 16) return false; size = input.readLong(); header = 16; }
                else if (size == 0) size = length-offset;
                if (size < header || size > length-offset) return false;
                if (type == 0x66747970) ftyp = true;
                if (type == 0x6d6f6f76 && size > header) moov = true;
                if (type == 0x6d646174 && size > header) mdat = true;
                offset += size;
            }
        }
        return ftyp && moov && mdat;
    }
}
