package com.often591.modify;

import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 由 Shizuku 以 shell 身份启动。返回值第一行是退出码，后面是输出。 */
public class ShellService extends IShellService.Stub {
    private static final int LIMIT = 200_000; // Binder 传输有大小上限

    @Override public void destroy() { System.exit(0); }

    @Override public String run(String[] cmd) {
        try {
            return result(new ProcessBuilder(cmd).redirectErrorStream(true).start());
        } catch (Exception e) {
            return "-1\n" + e;
        }
    }

    /** APK 内容直接灌给 pm，shell 身份不需要读得到原始文件。 */
    @Override public String install(ParcelFileDescriptor apk, long size) {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(apk)) {
            Process p = new ProcessBuilder("pm", "install", "-r", "-S", String.valueOf(size))
                    .redirectErrorStream(true).start();
            try (OutputStream out = p.getOutputStream()) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            return result(p);
        } catch (Exception e) {
            return "-1\n" + e;
        }
    }

    private static String result(Process p) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                if (out.size() < LIMIT) out.write(buf, 0, Math.min(n, LIMIT - out.size()));
            }
        }
        return p.waitFor() + "\n" + out.toString("UTF-8");
    }
}
