package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.*;

/** A Xiaomi-style report: the real bugreport-….zip sits inside an outer ZIP next to unrelated files. */
public final class ReportBundleNestedTest {
    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(inner)) {
            z.putNextEntry(new ZipEntry("bugreport-test-2026-01-01-00-00-00.txt"));
            z.write("== dumpstate: 2026-01-01 00:00:00\nBuild: test\n".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        ByteArrayOutputStream outer = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(outer)) {
            z.putNextEntry(new ZipEntry("bugreport-PHONE-2026-01-01-00-00-00.zip"));
            z.write(inner.toByteArray());
            z.closeEntry();
            z.putNextEntry(new ZipEntry("mtdoops.md"));
            z.write("noise".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        File dir = Files.createTempDirectory("bundle").toFile();
        ReportBundle bundle = new ReportBundle(dir, 1L << 24);
        bundle.input(new ByteArrayInputStream(outer.toByteArray()), "outer.zip");
        boolean found = false;
        for (ReportBundle.Source s : bundle.sources)
            if (s.name.equals("bugreport-test-2026-01-01-00-00-00.txt") && s.bytes > 0) found = true;
        if (!found) throw new AssertionError("inner bugreport text was not read from the wrapped ZIP");
        System.out.println("ReportBundleNestedTest OK");
    }
}
