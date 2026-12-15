package com.often591.modify;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Single-pass import. The caller owns the input and a fresh, private working directory. */
final class BugReportFiles {
    private BugReportFiles() {}
    static final class Invalid extends IOException {
        Invalid(String reason) { super(reason); }
    }

    static String read(InputStream raw, File work, long limit) throws IOException {
        BufferedInputStream in = new BufferedInputStream(raw, 65536);
        check();
        in.mark(4);
        int a = in.read(), b = in.read(), c = in.read(), d = in.read();
        in.reset();
        byte[] buffer = new byte[65536];
        if (a != 'P' || b != 'K' || !((c == 3 && d == 4) || (c == 5 && d == 6))) {
            File text = new File(work, "report.txt");
            if (copy(in, text, buffer, limit) == 0) throw new Invalid("empty");
            return text.getPath();
        }
        File dir = new File(work, "report");
        String root = dir.getCanonicalPath() + File.separator;
        boolean extracted = false;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            while (true) {
                check();
                ZipEntry entry = zip.getNextEntry();
                if (entry == null) break;
                if (++entries > 65536) throw new Invalid("tooManyEntries");
                String n = entry.getName();
                File target = null;
                if (!entry.isDirectory() && safePath(n)) {
                    if (n.startsWith("FS/")) {
                        if (!n.endsWith(".pb") && (n.startsWith("FS/mnt/rescue/") || n.startsWith("FS/cache/recovery/")
                                || n.startsWith("FS/data/anr/") || n.startsWith("FS/data/tombstones/")))
                            target = new File(dir, n);
                    } else if (n.endsWith(".txt")) {
                        // The native reader expects the report text directly inside report/.
                        target = new File(dir, n.substring(n.lastIndexOf('/') + 1));
                    }
                }
                if (target != null && !target.getCanonicalPath().startsWith(root)) throw new Invalid("path");
                // Never let getNextEntry silently drain an unbounded skipped entry.
                long bytes = copy(zip, target, buffer, limit);
                limit -= bytes;
                if (target != null && bytes > 0) extracted = true;
            }
        }
        if (!extracted) throw new Invalid("zipNoTxt");
        return new File(work, "report.zip").getPath();
    }

    private static boolean safePath(String path) {
        if (path.length() > 4096 || path.indexOf('\\') >= 0 || path.indexOf(0) >= 0) return false;
        int depth = 0;
        for (String part : path.split("/", -1))
            if (++depth > 64 || part.isEmpty() || ".".equals(part) || "..".equals(part)) return false;
        return true;
    }

    private static long copy(InputStream in, File file, byte[] buffer, long budget) throws IOException {
        if (file != null) {
            File parent = file.getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) throw new Invalid("workdir");
            if (!file.createNewFile()) throw new Invalid("duplicateName");
        }
        long total = 0;
        try (OutputStream out = file == null ? null : new FileOutputStream(file)) {
            while (true) {
                check();
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, budget - total + 1));
                if (n == -1) return total;
                if (n == 0) throw new Invalid("emptyRead");
                if (n > budget - total) throw new Invalid("tooLarge");
                if (out != null) out.write(buffer, 0, n);
                total += n;
            }
        }
    }
    private static void check() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
}
