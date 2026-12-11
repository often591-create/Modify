package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Ordinary app file access + SAF. It exports APK bytes only, never private app data. */
final class AppExporter {
    interface Progress { void update(long copied, long total, String part); }
    static final class Snapshot {
        final String pkg;
        final long version, total;
        final String[] paths;
        final long[] lengths;
        Snapshot(String pkg, long version, String[] paths, long[] lengths, long total) {
            this.pkg = pkg; this.version = version; this.paths = paths; this.lengths = lengths; this.total = total;
        }
        boolean split() { return paths.length > 1; }
        String filename() { return pkg + "-" + version + (split() ? ".zip" : ".apk"); }
    }
    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
    static Snapshot inspect(Context context, String pkg) throws Exception {
        if (!Guard.validPackage(pkg)) throw new IOException("无效应用包名");
        PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
        ApplicationInfo app = info.applicationInfo;
        if (app == null || !AppOperations.installed(app) || app.sourceDir == null)
            throw new IOException("应用未安装或 APK 路径不可用");
        List<String> list = new ArrayList<>(); list.add(app.sourceDir);
        if (app.splitSourceDirs != null) list.addAll(Arrays.asList(app.splitSourceDirs));
        if (list.size() > 1024) throw new IOException("应用分包数量过多，无法安全导出");
        String[] paths = list.toArray(new String[0]);
        long[] lengths = new long[paths.length]; long total = 0;
        for (int i = 0; i < paths.length; i++) {
            if (paths[i] == null) throw new IOException("APK 路径缺失");
            File file = new File(paths[i]);
            if (!file.isFile() || !file.canRead() || file.length() <= 0)
                throw new IOException("系统不允许读取 APK 文件：" + file.getName());
            lengths[i] = file.length();
            total = Math.addExact(total, lengths[i]);
        }
        return new Snapshot(pkg, version(info), paths, lengths, total);
    }
    static void write(Context context, Snapshot snapshot, Uri destination, AtomicBoolean cancelled, Progress progress) throws Exception {
        if (destination == null || !"content".equals(destination.getScheme()))
            throw new IOException("请选择系统文件选择器提供的保存位置");
        Snapshot before = inspect(context, snapshot.pkg);
        if (before.version != snapshot.version || !Arrays.equals(before.paths, snapshot.paths)
                || !Arrays.equals(before.lengths, snapshot.lengths))
            throw new IOException("应用在导出前已更新，请重新选择");
        try (OutputStream raw = context.getContentResolver().openOutputStream(destination, "wt")) {
            if (raw == null) throw new IOException("无法打开保存位置");
            if (snapshot.split()) {
                try (ZipOutputStream zip = new ZipOutputStream(raw)) {
                    zip.setLevel(Deflater.NO_COMPRESSION);
                    long copied = 0;
                    for (int i = 0; i < snapshot.paths.length; i++) {
                        String name = i == 0 ? "base.apk" : String.format(java.util.Locale.ROOT, "split_%03d.apk", i);
                        zip.putNextEntry(new ZipEntry(name));
                        copied = copy(snapshot, i, zip, copied, cancelled, progress, name);
                        zip.closeEntry();
                    }
                    zip.finish();
                }
            } else copy(snapshot, 0, raw, 0, cancelled, progress, "base.apk");
        }
        Snapshot after = inspect(context, snapshot.pkg);
        if (after.version != snapshot.version || !Arrays.equals(after.paths, snapshot.paths)
                || !Arrays.equals(after.lengths, snapshot.lengths))
            throw new IOException("导出期间应用发生更新，此文件可能不完整，请重新导出");
    }
    private static long copy(Snapshot snapshot, int index, OutputStream out, long copied,
                             AtomicBoolean cancelled, Progress progress, String part) throws IOException {
        byte[] buffer = new byte[65536];
        long left = snapshot.lengths[index], lastUpdate = 0;
        try (InputStream in = new FileInputStream(snapshot.paths[index])) {
            while (left > 0) {
                if (cancelled.get() || Thread.currentThread().isInterrupted()) throw new IOException("已取消导出；保存位置可能保留未完成文件");
                int n = in.read(buffer, 0, (int)Math.min(left, buffer.length));
                if (n < 0) throw new IOException("APK 内容提前结束，文件可能正在更新");
                if (n == 0) continue;
                out.write(buffer, 0, n); copied += n; left -= n;
                long now = android.os.SystemClock.elapsedRealtime();
                if (now - lastUpdate >= 150 || left == 0) {
                    progress.update(copied, snapshot.total, part); lastUpdate = now;
                }
            }
            if (in.read() != -1) throw new IOException("APK 大小发生变化，请重新导出");
        }
        return copied;
    }
}
