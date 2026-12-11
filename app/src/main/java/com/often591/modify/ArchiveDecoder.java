package com.often591.modify;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;

/** Decoder boundary; all output limits and installer policy live in ArchiveReader. */
interface ArchiveDecoder {
    Reader open(File file, ArchiveFormat format) throws IOException;
    interface Reader extends Closeable {
        Entry next() throws IOException;
        int read(byte[] buffer, int offset, int length) throws IOException;
    }
    final class Entry {
        final String name;
        final long size;
        final boolean directory, raw;
        Entry(String name,long size,boolean directory,boolean raw) {
            this.name=name; this.size=size; this.directory=directory; this.raw=raw;
        }
    }
}
