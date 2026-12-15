package com.often591.modify;

import android.content.Context;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;

/** Copies the bundled spec tables next to the output folder, where the analysis engine looks for them. */
final class LogData {
    private LogData() { }
    private static final String[] FILES = {"devices.txt", "parts.tsv", "rules.tsv", "version.txt"};

    static synchronized void prepare(Context ctx) {
        try {
            File dir = new File(ctx.getCacheDir(), "data");
            dir.mkdirs();
            int bundled = version(ctx.getAssets().open("logdata/version.txt"));
            File local = new File(dir, "version.txt");
            boolean current = local.exists() && bundled > 0;
            if (current) { try (InputStream in = new java.io.FileInputStream(local)) { current = version(in) >= bundled; } }
            for (String f : FILES) if (!new File(dir, f).exists()) current = false;
            if (current) return;
            for (String f : FILES) {
                try (InputStream in = ctx.getAssets().open("logdata/" + f); OutputStream out = new java.io.FileOutputStream(new File(dir, f))) {
                    byte[] buf = new byte[1 << 16];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
            }
        } catch (Exception ignored) {
            // The engine falls back to built-in knowledge when the tables are missing.
        }
    }

    private static int version(InputStream in) {
        try (InputStream s = in) {
            byte[] b = new byte[16];
            int n = s.read(b);
            return n <= 0 ? 0 : Integer.parseInt(new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8).trim());
        } catch (Exception e) { return 0; }
    }
}
