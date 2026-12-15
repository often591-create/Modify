package com.often591.modify;

import java.io.*;
import java.nio.file.Files;
import java.util.zip.*;

public final class BugReportFilesTest {
    static byte[] pack(String... names) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (String name : names) {
                out.putNextEntry(new ZipEntry(name));
                out.write(new byte[]{1, 2, 3});
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
    static void remove(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) remove(c);
        if (!f.delete()) throw new AssertionError("cleanup");
    }
    static void verify(byte[] bytes, int max, String output, String reason) throws Exception {
        File work = Files.createTempDirectory("modify-report").toFile();
        try {
            InputStream shortReads = new ByteArrayInputStream(bytes) {
                @Override public int read(byte[] b, int off, int len) {
                    return super.read(b, off, Math.min(1, len));
                }
            };
            String path = BugReportFiles.read(shortReads, work, max);
            if (reason != null || !path.endsWith(output.contains("/") ? "report.zip" : "report.txt"))
                throw new AssertionError("Expected " + reason);
            if (!java.util.Arrays.equals(Files.readAllBytes(new File(work, output).toPath()), new byte[]{1,2,3}))
                throw new AssertionError("wrong contents");
        } catch (BugReportFiles.Invalid e) {
            if (!e.getMessage().equals(reason)) throw e;
        } finally { remove(work); }
    }
    public static void main(String[] args) throws Exception {
        verify(new byte[]{1, 2, 3}, 3, "report.txt", null);
        verify(new byte[0], 3, null, "empty");
        verify(new byte[]{1, 2, 3}, 2, null, "tooLarge");
        verify(pack("other.bin", "reports/bugreport-a.txt"), 6, "report/bugreport-a.txt", null);
        verify(pack("other.bin", "reports/bugreport-a.txt"), 5, null, "tooLarge");
        verify(pack("other.bin"), 2, null, "tooLarge");
        verify(pack("FS/data/anr/log"), 3, "report/FS/data/anr/log", null);
        verify(pack("FS/data/anr/../../fake.txt", "../file.txt", "other.bin"), 9, null, "zipNoTxt");
        verify(pack("report.txt", "sub/report.txt"), 6, null, "duplicateName");
        verify(pack(), 3, null, "zipNoTxt");
        Thread.currentThread().interrupt();
        try {
            BugReportFiles.read(new ByteArrayInputStream(new byte[0]), null, 10);
            throw new AssertionError("interrupted read completed");
        } catch (InterruptedIOException expected) { } finally { Thread.interrupted(); }
        System.out.println("BugReportFilesTest passed");
    }
}
