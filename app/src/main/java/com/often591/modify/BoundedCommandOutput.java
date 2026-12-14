package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Byte-bounded command output; only the fixed, read-only monitor log query keeps its tail. */
final class BoundedCommandOutput {
    static final String HEAD_MARKER = "[输出已截断]";
    static final String TAIL_MARKER = "[日志已截断，仅保留最新部分]";
    private static final String[] MONITOR_LOG = {"logcat", "-d", "-t", "300", "-v", "threadtime"};
    private final byte[] bytes;
    private final ByteArrayOutputStream head;
    private final int limit;
    private final boolean tail;
    private int start, size;
    private boolean truncated;

    BoundedCommandOutput(int limit, String[] command) {
        if (limit <= 0) throw new IllegalArgumentException("Output limit must be positive");
        this.limit = limit;
        tail = Arrays.equals(command, MONITOR_LOG);
        // Keep tiny cat/ls/pm results cheap; only the log tail needs a full fixed-size ring.
        bytes = tail ? new byte[limit] : null;
        head = tail ? null : new ByteArrayOutputStream(Math.min(limit, 32));
    }

    /** Reject known truncation markers before interpreting state or mutation results. */
    static boolean isComplete(String output) {
        return output != null && !output.contains(HEAD_MARKER) && !output.contains(TAIL_MARKER);
    }

    void append(byte[] input, int offset, int count) {
        if (input == null) throw new NullPointerException("input");
        if (offset < 0 || count < 0 || offset > input.length - count)
            throw new IndexOutOfBoundsException("Invalid output chunk");
        if (count == 0) return;
        if (!tail) {
            int keep = Math.min(count, limit - head.size());
            head.write(input, offset, keep);
            if (keep < count) truncated = true;
            return;
        }
        if (count >= bytes.length) {
            if (count > bytes.length || size > 0) truncated = true;
            System.arraycopy(input, offset + count - bytes.length, bytes, 0, bytes.length);
            start = 0; size = bytes.length;
            return;
        }
        int end = (start + size) % bytes.length;
        int first = Math.min(count, bytes.length - end);
        System.arraycopy(input, offset, bytes, end, first);
        System.arraycopy(input, offset + first, bytes, 0, count - first);
        int overflow = Math.max(0, count - (bytes.length - size));
        if (overflow > 0) {
            start = (start + overflow) % bytes.length;
            truncated = true;
        }
        size = Math.min(bytes.length, size + count);
    }

    String text() {
        if (!tail) return new String(head.toByteArray(), StandardCharsets.UTF_8)
                + (truncated ? "\n" + HEAD_MARKER : "");
        byte[] ordered = new byte[size];
        int first = Math.min(size, bytes.length - start);
        System.arraycopy(bytes, start, ordered, 0, first);
        System.arraycopy(bytes, 0, ordered, first, size - first);
        int offset = 0;
        // A byte ring can begin midway through a UTF-8 character. Skip only the cut prefix;
        // malformed source bytes and head-mode decoding retain the previous behavior.
        if (truncated)
            while (offset < ordered.length && (ordered[offset] & 0xc0) == 0x80) offset++;
        String value = new String(ordered, offset, ordered.length - offset, StandardCharsets.UTF_8);
        return value + (truncated ? "\n" + TAIL_MARKER : "");
    }
}
