package com.often591.modify;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded, read-only log marker summary. No raw report text is returned or persisted. */
final class BugReportPolicy {
    static final int MAX_BYTES = 32 * 1024 * 1024;
    static final int MAX_LINE = 8192;
    private static final Pattern MARKER = Pattern.compile(
            "^\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+(?:\\S+\\s+)?\\d+\\s+\\d+\\s+[VDIWEFA]\\s+(am_anr|am_crash|am_low_memory|am_kill|AndroidRuntime)\\s*:\\s*(.*)$");
    private BugReportPolicy() {}
    static final class Summary {
        int anr, crash, lowMemory, kill, fatal, lines, skipped, bytes;
        boolean truncated;
    }
    static Summary analyze(InputStream input) throws IOException { return analyze(input, MAX_BYTES); }
    static Summary analyze(InputStream input, int limit) throws IOException {
        if (limit <= 0 || limit > MAX_BYTES) throw new IllegalArgumentException("Invalid byte limit");
        Summary result = new Summary();
        byte[] chunk = new byte[8192], line = new byte[MAX_LINE];
        int used = 0;
        boolean overlong = false;
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int remaining = limit - result.bytes;
            if (remaining == 0) {
                result.truncated = input.read() != -1;
                break;
            }
            int n = input.read(chunk, 0, Math.min(chunk.length, remaining));
            if (n == -1) break;
            if (n == 0) throw new IOException("Empty read");
            result.bytes += n;
            for (int i = 0; i < n; i++) {
                byte b = chunk[i];
                if (b == 0) throw new IOException("Unsupported binary report");
                if (b == '\n') {
                    accept(result, line, used, overlong);
                    used = 0;
                    overlong = false;
                } else if (!overlong) {
                    if (used == line.length) overlong = true;
                    else line[used++] = b;
                }
            }
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        if (used > 0 || overlong) accept(result, line, used, overlong || result.truncated);
        return result;
    }
    private static void accept(Summary result, byte[] line, int used, boolean skip) {
        result.lines++;
        if (skip) { result.skipped++; return; }
        if (used > 0 && line[used - 1] == '\r') used--;
        // Cheap filter before constructing a temporary String for a possible logcat line.
        if (used < 6 || line[2] != '-' || line[5] != ' ') return;
        Matcher m = MARKER.matcher(new String(line, 0, used, StandardCharsets.UTF_8));
        if (!m.matches()) return;
        switch (m.group(1)) {
            case "am_anr": result.anr++; break;
            case "am_crash": result.crash++; break;
            case "am_low_memory": result.lowMemory++; break;
            case "am_kill": result.kill++; break;
            case "AndroidRuntime": if (m.group(2).startsWith("FATAL EXCEPTION:")) result.fatal++; break;
            default: break;
        }
    }
}
