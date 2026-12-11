package com.often591.modify;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

/** Exercise actual command selection, ring wraparound, UTF-8 boundaries, and fixed retained size. */
public final class BoundedCommandOutputTest {
    private static final String[] LOG = {"logcat", "-d", "-t", "300", "-v", "threadtime"};
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static void append(BoundedCommandOutput output, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.append(bytes, 0, bytes.length);
    }
    private static String tail(String value) { return value + "\n" + BoundedCommandOutput.TAIL_MARKER; }
    private static String head(String value) { return value + "\n" + BoundedCommandOutput.HEAD_MARKER; }
    private static BoundedCommandOutput logs(int cap) { return new BoundedCommandOutput(cap, LOG); }

    public static void main(String[] args) {
        BoundedCommandOutput output = logs(8);
        check(output.text().isEmpty(), "Empty log must remain empty");
        append(output, "12345678");
        check(output.text().equals("12345678"), "Exactly capacity is not truncated");
        output.append(new byte[0], 0, 0);
        check(output.text().equals("12345678"), "Empty chunk changed truncation state");
        append(output, "9");
        check(output.text().equals(tail("23456789")), "Single-byte overrun did not preserve newest bytes");
        append(output, "abcdefghijk");
        check(output.text().equals(tail("defghijk")), "Chunk larger than capacity retained old data");
        append(output, "LMNOPQRS");
        check(output.text().equals(tail("LMNOPQRS")), "Full-size replacement chunk was not complete");

        output = logs(7);
        byte[] offsetChunk = "xx12345yy".getBytes(StandardCharsets.UTF_8);
        output.append(offsetChunk, 2, 5);
        append(output, "6789");
        check(output.text().equals(tail("3456789")), "Offset chunk or wrapping copy is wrong");
        check(output.text().equals(output.text()), "Rendering must not consume the buffer");

        for (int cap = 1; cap <= 17; cap++) {
            BoundedCommandOutput ring = logs(cap);
            StringBuilder reference = new StringBuilder();
            Random random = new Random(771L + cap);
            for (int chunk = 0; chunk < 100; chunk++) {
                byte[] bytes = new byte[random.nextInt(35)];
                for (int i = 0; i < bytes.length; i++) bytes[i] = (byte)('A' + random.nextInt(26));
                ring.append(bytes, 0, bytes.length);
                reference.append(new String(bytes, StandardCharsets.UTF_8));
                String expected = reference.length() <= cap ? reference.toString()
                        : tail(reference.substring(reference.length() - cap));
                check(ring.text().equals(expected), "Tail mismatch for capacity " + cap + " at chunk " + chunk);
            }
        }

        for (String[] command : new String[][] {
                null, {}, {"cat", "/proc/stat"}, {"logcat"},
                {"/system/bin/logcat", "-d", "-t", "300", "-v", "threadtime"},
                {"logcat", "-d", "-t", "301", "-v", "threadtime"},
                {"logcat", "-d", "-t", "300", "-v", "long"},
                {"logcat", "-d", "-t", "300", "-v", "threadtime", "*:E"},
                {"logcat", "-d", "-t", "300", "-v", null}, {"pm", "install"}}) {
            BoundedCommandOutput other = new BoundedCommandOutput(4, command);
            append(other, "abc"); append(other, "defgh");
            check(other.text().equals(head("abcd")), "Non-monitor command changed existing head behavior: " + Arrays.toString(command));
        }

        BoundedCommandOutput grownHead = new BoundedCommandOutput(20000, new String[]{"dumpsys", "batterystats", "--charged"});
        byte[] firstHead = new byte[14000]; Arrays.fill(firstHead, (byte)'h');
        byte[] secondHead = new byte[18000]; Arrays.fill(secondHead, (byte)'k');
        grownHead.append(firstHead, 0, firstHead.length);
        check(grownHead.text().equals(new String(firstHead, StandardCharsets.UTF_8)), "Head growth damaged output or marked it truncated early");
        grownHead.append(secondHead, 0, secondHead.length);
        check(grownHead.text().equals(head(new String(firstHead, StandardCharsets.UTF_8)
                + new String(secondHead, 0, 6000, StandardCharsets.UTF_8))), "Head growth did not enforce the final retained limit");

        byte[] chinese = "前中文后".getBytes(StandardCharsets.UTF_8);
        output = logs(5);
        for (byte value : chinese) output.append(new byte[]{value}, 0, 1);
        check(output.text().equals(tail("后")), "A truncated UTF-8 prefix should not turn into replacement characters");
        output = logs(5); append(output, "旧A新B");
        check(output.text().equals(tail("A新B")), "Complete multibyte tail was damaged");
        output = logs(3); append(output, "旧A新B");
        check(output.text().equals(tail("B")), "Partial leading character was not skipped");
        BoundedCommandOutput oldHead = new BoundedCommandOutput(2, new String[]{"cat"});
        append(oldHead, "中");
        check(oldHead.text().equals(head(new String("中".getBytes(StandardCharsets.UTF_8), 0, 2, StandardCharsets.UTF_8))),
                "Head UTF-8 handling must match the existing reader");

        output = logs(200000);
        byte[] repeated = new byte[8192]; Arrays.fill(repeated, (byte)'x');
        for (int i = 0; i < 256; i++) output.append(repeated, 0, repeated.length);
        append(output, "\nLATEST_LINE\n");
        String result = output.text();
        check(result.length() == 200000 + 1 + BoundedCommandOutput.TAIL_MARKER.length(), "Retained output exceeded its byte capacity");
        check(result.endsWith("\nLATEST_LINE\n\n" + BoundedCommandOutput.TAIL_MARKER), "Newest log line was lost after multi-megabyte input");

        boolean rejected = false;
        try { new BoundedCommandOutput(0, LOG); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "Invalid zero capacity accepted");
        rejected = false;
        try { output.append(new byte[2], 1, 2); } catch (IndexOutOfBoundsException expected) { rejected = true; }
        check(rejected, "Invalid chunk accepted");
        System.out.println("BoundedCommandOutputTest: " + checks + " bounded-output checks passed");
    }
}
