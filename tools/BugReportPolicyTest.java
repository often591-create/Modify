package com.often591.modify;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class BugReportPolicyTest {
    private static final String PREFIX = "12-13 06:00:00.000 1000 123 456 I ";
    private static ByteArrayInputStream stream(String s) { return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)); }
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        String sample = PREFIX + "am_anr : [private.example]\r\n"
                + "12-13 06:00:01.001 123 456 I am_crash: [private.example]\n"
                + PREFIX + "am_low_memory: 1\n" + PREFIX + "am_kill: 1\n"
                + PREFIX + "AndroidRuntime: FATAL EXCEPTION: main\n"
                + PREFIX + "other: am_anr: fake\n" + "am_anr: fake\n"
                + PREFIX + "AndroidRuntime: nonfatal";
        BugReportPolicy.Summary s = BugReportPolicy.analyze(stream(sample));
        check(s.anr == 1 && s.crash == 1 && s.lowMemory == 1 && s.kill == 1 && s.fatal == 1);
        check(s.lines == 8 && s.skipped == 0 && !s.truncated);
        String event = PREFIX + "am_anr: x";
        s = BugReportPolicy.analyze(stream(event), event.length());
        check(s.anr == 1 && !s.truncated);
        s = BugReportPolicy.analyze(stream(event + "y"), event.length());
        check(s.anr == 0 && s.skipped == 1 && s.truncated);
        s = BugReportPolicy.analyze(stream(event + "\nmore"), event.length() + 1);
        check(s.anr == 1 && s.skipped == 0 && s.truncated);
        char[] large = new char[BugReportPolicy.MAX_LINE + 1]; Arrays.fill(large, 'x');
        s = BugReportPolicy.analyze(stream(new String(large) + "\n" + event));
        check(s.skipped == 1 && s.anr == 1);
        s = BugReportPolicy.analyze(stream("")); check(s.lines == 0 && s.bytes == 0);
        try { BugReportPolicy.analyze(stream("x\u0000y")); throw new AssertionError(); } catch (IOException expected) {}
        Thread.currentThread().interrupt();
        try { BugReportPolicy.analyze(stream(event)); throw new AssertionError(); } catch (java.io.InterruptedIOException expected) {}
        finally { Thread.interrupted(); }
        System.out.println("BugReportPolicyTest passed");
    }
}
