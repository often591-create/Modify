package com.often591.modify;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.PushbackInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Selects the first root-level Android bugreport TXT without extracting files. */
final class BugReportZipInput {
    private static final int MAX_ARCHIVE_BYTES = 48 * 1024 * 1024;
    private static final int MAX_SKIPPED_BYTES = 8 * 1024 * 1024;
    private static final int MAX_ENTRIES = 128;
    private BugReportZipInput() {}

    static InputStream open(InputStream source) throws IOException {
        PushbackInputStream input = new PushbackInputStream(source, 4);
        byte[] header = new byte[4];
        int count = 0;
        while (count < header.length) {
            checkInterrupted();
            int b = input.read();
            if (b == -1) break;
            header[count++] = (byte) b;
        }
        input.unread(header, 0, count);
        if (count != 4 || header[0] != 'P' || header[1] != 'K'
                || !((header[2] == 3 && header[3] == 4)
                || (header[2] == 5 && header[3] == 6))) return input;
        ZipInputStream zip = new ZipInputStream(new ArchiveBudget(input));
        try {
            byte[] scratch = new byte[8192];
            int skipped = 0;
            for (int i = 0; i < MAX_ENTRIES; i++) {
                checkInterrupted();
                ZipEntry entry = zip.getNextEntry();
                if (entry == null) break;
                String name = entry.getName();
                if (!entry.isDirectory() && name.startsWith("bugreport-") && name.endsWith(".txt")
                        && name.indexOf('/') < 0 && name.indexOf('\\') < 0) return zip;
                // Never let getNextEntry drain a large unwanted entry without a budget.
                while (true) {
                    checkInterrupted();
                    int n = zip.read(scratch, 0, Math.min(scratch.length, MAX_SKIPPED_BYTES - skipped + 1));
                    if (n == -1) break;
                    if (n == 0 || n > MAX_SKIPPED_BYTES - skipped) throw new IOException("ZIP scan limit");
                    skipped += n;
                }
            }
            throw new IOException("No supported report within ZIP scan limit");
        } catch (IOException | RuntimeException failure) {
            try { zip.close(); } catch (IOException ignored) {}
            throw failure;
        }
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static final class ArchiveBudget extends FilterInputStream {
        private int remaining = MAX_ARCHIVE_BYTES;
        ArchiveBudget(InputStream input) { super(input); }
        @Override public int read() throws IOException {
            checkInterrupted();
            if (remaining == 0) throw new IOException("ZIP byte limit");
            int b = in.read();
            if (b != -1) remaining--;
            return b;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            checkInterrupted();
            if (len == 0) return 0;
            if (remaining == 0) throw new IOException("ZIP byte limit");
            int n = in.read(b, off, Math.min(len, remaining));
            if (n > 0) remaining -= n;
            return n;
        }
    }
}
