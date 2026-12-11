package com.often591.modify;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.provider.Settings;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Installer cache leases. Every entry point runs on the same Shell IO queue as ChangeLog. */
final class InstallerCache {
    private InstallerCache() {}
    private static final String DIRECTORY = "[a-f0-9]{32}";
    private static final String ID = "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}";
    private static final class Lease {
        final JSONObject record;
        final String id, path, directory;
        final boolean open;
        final int boot;
        Lease(JSONObject record, String id, String path, boolean open, int boot) {
            this.record = record; this.id = id; this.path = path; this.open = open; this.boot = boot;
            directory = path.substring(1, path.indexOf('/', 1));
        }
    }
    private static final class Journal {
        final List<Lease> leases = new ArrayList<>();
        boolean legacyPending;
    }
    static int bootCount(Context context) {
        try {
            int count = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            return count < 0 ? -1 : count;
        } catch (RuntimeException e) { return -1; }
    }
    static void addLease(Context context, JSONObject record, File apk) throws IOException, JSONException {
        backgroundOnly();
        String path = ApkSharePath.relative(context.getCacheDir(), apk);
        record.put("sourcePath", path).put("externalOpen", true).put("bootCount", bootCount(context));
        lease(context, record);
    }
    /** A legacy external request has no file identity; it can be closed but never guessed. */
    static void closeLease(Context context, JSONObject record) throws IOException, JSONException {
        backgroundOnly();
        if (lease(context, record) != null) record.put("externalOpen", false);
    }
    /** Call on Shell.background; pass the live, thread-safe reader collection, including cancelled readers until closed. */
    static void cleanupOrphans(Context context, File currentDirectory,
                               Collection<File> liveReaderDirectories) throws IOException {
        backgroundOnly();
        JSONArray records = records(context);
        Journal journal = inspect(context, records);
        int currentBoot = bootCount(context);
        Set<String> leased = new HashSet<>();
        boolean changed = false;
        for (Lease lease : journal.leases) {
            if (!lease.open) continue;
            if (lease.boot >= 0 && currentBoot >= 0 && lease.boot != currentBoot) {
                try {
                    lease.record.put("externalOpen", false).put("state", "uncertain")
                            .put("result", "设备已重启，系统安装读取授权已结束；安装结果请在应用列表核对");
                } catch (JSONException e) { throw new IOException("无法结束旧安装缓存租约", e); }
                changed = true;
            } else leased.add(lease.directory);
        }
        if (changed) persist(context, records);
        if (journal.legacyPending) return;
        File root = root(context);
        if (!Files.exists(root.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        checkRoot(root);
        Set<String> protectedDirectories = protectedDirectories(root, currentDirectory, liveReaderDirectories);
        List<File> candidates = new ArrayList<>();
        try (DirectoryStream<Path> children = Files.newDirectoryStream(root.toPath())) {
            for (Path child : children) {
                String name = child.getFileName().toString();
                if (name.matches(DIRECTORY) && !leased.contains(name) && !protectedDirectories.contains(name)) {
                    if (candidates.size() >= 10000) throw new IOException("安装缓存目录过多，已停止自动清理");
                    candidates.add(child.toFile());
                }
            }
        }
        for (File candidate : candidates) {
            // Recheck the live collection: a reader can start, be cancelled, and
            // cease being current while a different orphan is being deleted.
            if (!isCurrent(candidate) && !protectedDirectories(root, currentDirectory, liveReaderDirectories)
                    .contains(candidate.getName())) remove(root, candidate);
        }
    }
    /** The caller must have committed externalOpen=false before calling this method. */
    static void releaseClosedLease(Context context, JSONObject record, JSONArray records) throws IOException {
        backgroundOnly();
        Journal journal = inspect(context, records);
        Lease closed = lease(context, record);
        if (closed == null) return;
        if (closed.open) throw new IOException("系统安装缓存租约尚未结束，已保留文件");
        Uri uri = new Uri.Builder().scheme("content").authority(ApkShareProvider.authority(context))
                .encodedPath(closed.path).build();
        try { context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (RuntimeException e) { throw new IOException("无法撤销此安装文件的读取授权，已保留缓存", e); }
        if (journal.legacyPending) return;
        for (Lease other : journal.leases) if (other.open && other.directory.equals(closed.directory)) return;
        File root = root(context), directory = new File(root, closed.directory);
        InstallWork active = InstallWork.current();
        if (active != null && sameDirectory(active.directory, directory)
                && !closed.id.equals(active.externalId)) return;
        if (!Files.exists(root.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        checkRoot(root); remove(root, directory);
    }
    private static JSONArray records(Context context) throws IOException {
        try { return ChangeLog.all(context); }
        catch (RuntimeException e) { throw new IOException("改动记录无法读取，已保留安装缓存", e); }
    }
    private static void persist(Context context, JSONArray records) throws IOException {
        try {
            if (!context.getSharedPreferences("changes", Context.MODE_PRIVATE).edit()
                    .putString("list", records.toString()).commit()) throw new IOException("安装缓存租约写入失败，已保留文件");
        } catch (RuntimeException e) { throw new IOException("安装缓存租约写入失败，已保留文件", e); }
    }
    private static Journal inspect(Context context, JSONArray records) throws IOException {
        Journal result = new Journal(); Set<String> ids = new HashSet<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject item = records.optJSONObject(i);
            if (item == null) throw new IOException("改动记录格式损坏，已保留安装缓存");
            Object external = item.opt("external");
            if (external == null) {
                if (item.has("sourcePath") || item.has("externalOpen") || item.has("bootCount"))
                    throw new IOException("安装租约缺少类型，已保留缓存");
                continue;
            }
            if (!(external instanceof Boolean)) throw new IOException("安装记录类型损坏，已保留缓存");
            if (!((Boolean) external)) {
                if (item.has("sourcePath") || item.has("externalOpen") || item.has("bootCount"))
                    throw new IOException("非安装记录含有缓存租约，已保留文件");
                continue;
            }
            String id = item.optString("id", "");
            if (!id.matches(ID) || !ids.add(id)) throw new IOException("安装记录编号损坏或重复，已保留缓存");
            Lease lease = lease(context, item);
            if (lease == null) {
                if ("pending".equals(item.optString("state"))) result.legacyPending = true;
            } else result.leases.add(lease);
        }
        return result;
    }
    private static Lease lease(Context context, JSONObject item) throws IOException {
        if (!Boolean.TRUE.equals(item.opt("external")) || !item.optString("id", "").matches(ID))
            throw new IOException("无效的系统安装记录");
        Object state = item.opt("state");
        if (!(state instanceof String) || !("pending".equals(state) || "applied".equals(state)
                || "cancelled".equals(state) || "uncertain".equals(state)))
            throw new IOException("系统安装记录状态损坏，已保留缓存");
        if (!item.has("sourcePath") && !item.has("externalOpen") && !item.has("bootCount")) return null;
        Object path = item.opt("sourcePath"), open = item.opt("externalOpen"), boot = item.opt("bootCount");
        if (!(path instanceof String) || !(open instanceof Boolean)
                || (!(boot instanceof Integer) && !(boot instanceof Long)))
            throw new IOException("系统安装缓存租约损坏，已保留文件");
        long count = ((Number) boot).longValue();
        if (count < -1 || count > Integer.MAX_VALUE) throw new IOException("安装缓存启动编号无效");
        ApkSharePath.resolve(context.getCacheDir(), (String) path);
        return new Lease(item, item.optString("id"), (String) path, (Boolean) open, (int) count);
    }
    private static File root(Context context) throws IOException {
        return new File(context.getCacheDir().getCanonicalFile(), "installer");
    }
    private static void checkRoot(File root) throws IOException {
        if (!root.equals(root.getCanonicalFile()) || !Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("安装缓存根目录无效，已停止清理");
    }
    private static Set<String> protectedDirectories(File root, File current, Collection<File> readers) throws IOException {
        Set<String> protectedNames = new HashSet<>();
        protect(root, current, protectedNames);
        for (File reader : readers == null ? Collections.<File>emptyList() : readers) protect(root, reader, protectedNames);
        InstallWork active = InstallWork.current();
        if (active != null) protect(root, active.directory, protectedNames);
        return protectedNames;
    }
    private static void protect(File root, File directory, Set<String> names) throws IOException {
        if (directory != null && directory.getParentFile() != null && directory.getName().matches(DIRECTORY)
                && root.equals(directory.getParentFile().getCanonicalFile())) names.add(directory.getName());
    }
    private static boolean isCurrent(File directory) throws IOException {
        InstallWork active = InstallWork.current();
        return active != null && sameDirectory(active.directory, directory);
    }
    private static boolean sameDirectory(File first, File second) throws IOException {
        return first.getName().equals(second.getName()) && first.getParentFile() != null && second.getParentFile() != null
                && first.getParentFile().getCanonicalFile().equals(second.getParentFile().getCanonicalFile());
    }
    private static void remove(File root, File directory) throws IOException {
        checkRoot(root);
        if (!root.equals(directory.getParentFile()) || !directory.getName().matches(DIRECTORY))
            throw new IOException("拒绝清理安装目录以外的文件");
        Path start = directory.toPath();
        if (!Files.exists(start, LinkOption.NOFOLLOW_LINKS)) return;
        // No FOLLOW_LINKS: a symlink is unlinked as a leaf; its target is never visited.
        Files.walkFileTree(start, Collections.emptySet(), 32, new SimpleFileVisitor<Path>() {
            private int entries;
            private void check(Path path) throws IOException {
                if (++entries > 100000 || !path.startsWith(start)) throw new IOException("安装缓存结构异常，已停止清理");
            }
            @Override public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) throws IOException {
                check(path); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                check(path); Files.deleteIfExists(path); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException {
                if (error != null) throw error;
                Files.deleteIfExists(path); return FileVisitResult.CONTINUE;
            }
        });
    }
    private static void backgroundOnly() {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IllegalStateException("安装缓存清理必须在后台队列执行");
    }
}
