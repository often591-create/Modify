package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** 由 Shizuku 以 shell 身份启动。返回值第一行是退出码，后面是输出。 */
public class ShellService extends IShellService.Stub {
    private static final int LIMIT = 200_000; // Binder 传输有大小上限

    @Override public void destroy() { System.exit(0); }

    @Override public String run(String[] cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) {
                    if (out.size() < LIMIT) out.write(buf, 0, Math.min(n, LIMIT - out.size()));
                }
            }
            return p.waitFor() + "\n" + out.toString("UTF-8");
        } catch (Exception e) {
            return "-1\n" + e;
        }
    }
}
