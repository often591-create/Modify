package com.often591.modify;

import java.io.Closeable;
import java.io.IOException;

/** Byte pipe to an adbd (USB bulk endpoints or a TCP socket). Calls block; use a worker thread. */
interface AdbTransport extends Closeable {
    /** Reads up to len bytes; returns the count (>0) or throws on timeout/close. */
    int read(byte[] buffer, int offset, int length, int timeoutMs) throws IOException;
    void write(byte[] buffer, int offset, int length, int timeoutMs) throws IOException;
    @Override void close();
}
