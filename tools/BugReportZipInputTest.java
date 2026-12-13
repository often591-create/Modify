package com.often591.modify;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class BugReportZipInputTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static byte[] zip(String[] names, byte[][] data) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (int i = 0; i < names.length; i++) {
                out.putNextEntry(new ZipEntry(names[i]));
                out.write(data[i]);
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
    private static void reads(byte[] source, String expected) throws IOException {
        try (InputStream in = BugReportZipInput.open(new ByteArrayInputStream(source))) {
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) result.write(b);
            check(expected.equals(new String(result.toByteArray(), StandardCharsets.UTF_8)));
        }
    }
    private static void rejects(byte[] source) throws IOException {
        try (InputStream in = BugReportZipInput.open(new ByteArrayInputStream(source))) {
            throw new AssertionError("Unexpected report");
        } catch (IOException expected) {}
    }
    public static void main(String[] args) throws Exception {
        byte[] report = "report".getBytes(StandardCharsets.UTF_8);
        byte[] decoy = "decoy".getBytes(StandardCharsets.UTF_8);
        reads(report, "report");
        reads(new byte[]{'P', 'K'}, "PK");
        reads(zip(new String[]{"../bugreport-fake.txt", "FS/bugreport-fake.txt", "bugreport-real.txt"},
                new byte[][]{decoy, decoy, report}), "report");
        rejects(zip(new String[]{"other.txt"}, new byte[][]{decoy}));
        rejects(zip(new String[0], new byte[0][]));
        rejects(zip(new String[]{"junk", "bugreport-real.txt"}, new byte[][]{new byte[8 * 1024 * 1024 + 1], report}));
        String[] names = new String[129]; byte[][] data = new byte[129][];
        for (int i = 0; i < 128; i++) { names[i] = "other-" + i; data[i] = new byte[0]; }
        names[128] = "bugreport-real.txt"; data[128] = report;
        rejects(zip(names, data));
        Thread.currentThread().interrupt();
        try { rejects(report); } finally { Thread.interrupted(); }
        System.out.println("BugReportZipInputTest passed");
    }
}
