package com.often591.modify;

import android.os.ParcelFileDescriptor;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.Closeable;
import java.io.FileDescriptor;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.Path;
import java.nio.file.DirectoryStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Runs inside Shizuku's shell-UID service. Every user-controlled directory component is
 * opened with O_NOFOLLOW, then addressed through its still-open directory descriptor.
 * A renamed parent or symlink swap therefore cannot redirect traversal outside that handle.
 */
final class RemoteFiles {
    private static final String STORAGE = "/storage/emulated/0";
    private static final int PAGE = 200;
    private static final int MAX_NODES = 50000;
    private static final int MAX_DEPTH = 64;
    private static final long MAX_BYTES = 32L * 1024 * 1024 * 1024;
    private static final long MAX_NANOS = 180L * 1000 * 1000 * 1000;
    private static final Object MUTATION_LOCK = new Object();

    private RemoteFiles() {}

    private static final class Directory implements Closeable {
        final ParcelFileDescriptor descriptor;
        final String anchor;
        Directory(String path, boolean trustedRoot) throws Exception {
            descriptor = openDirectory(path, trustedRoot);
            anchor = "/proc/self/fd/" + descriptor.getFd();
        }
        Directory child(String name) throws Exception {
            requireName(name);
            return new Directory(anchor + "/" + name, false);
        }
        String entry(String name) throws IOException {
            requireName(name);
            return anchor + "/" + name;
        }
        @Override public void close() throws IOException { descriptor.close(); }
    }

    /** Public SDK equivalent of O_DIRECTORY; do not block if a directory is swapped for a FIFO. */
    static ParcelFileDescriptor openDirectory(String path, boolean trustedRoot) throws Exception {
        int flags = OsConstants.O_RDONLY | OsConstants.O_NONBLOCK | OsConstants.O_NOCTTY;
        if (!trustedRoot) flags |= OsConstants.O_NOFOLLOW;
        ParcelFileDescriptor descriptor = own(openDescriptor(path, flags, 0));
        boolean accepted = false;
        try {
            if (!OsConstants.S_ISDIR(Os.fstat(descriptor.getFileDescriptor()).st_mode))
                throw new IOException("路径不是目录，已停止访问");
            accepted = true;
            return descriptor;
        } finally { if (!accepted) descriptor.close(); }
    }

    private static FileDescriptor openDescriptor(String path, int flags, int mode) throws ErrnoException {
        if (Build.VERSION.SDK_INT >= 27) return Os.open(path, flags | OsConstants.O_CLOEXEC, mode);
        FileDescriptor descriptor = Os.open(path, flags, mode);
        boolean ready = false;
        try {
            Os.fcntlInt(descriptor, OsConstants.F_SETFD, OsConstants.FD_CLOEXEC);
            ready = true;
            return descriptor;
        } finally { if (!ready) Os.close(descriptor); }
    }

    private static final class Budget {
        final long start = System.nanoTime();
        long bytes;
        int nodes;
        void check() throws IOException {
            if (Thread.currentThread().isInterrupted()) throw new IOException("操作已中断，结果需检查");
            if (System.nanoTime() - start > MAX_NANOS) throw new IOException("操作超过 180 秒，请分批处理");
        }
        void node(int depth) throws IOException {
            check();
            if (depth > MAX_DEPTH || ++nodes > MAX_NODES)
                throw new IOException("目录过深或文件超过 50000 项，请分批处理");
        }
        void bytes(int count) throws IOException {
            check(); bytes += count;
            if (bytes > MAX_BYTES) throw new IOException("单次复制超过 32 GiB，请分批处理");
        }
    }

    private static void requireName(String name) throws IOException {
        if (!FilePolicy.validName(name)) throw new IOException("文件名包含不支持的字符或长度超限");
    }

    private static Directory open(String path) throws Exception {
        if (!FilePolicy.allowed(path, true)) throw new IOException("仅允许主用户 Android/data 和 Android/obb 目录");
        Directory cursor = new Directory(STORAGE, true);
        try {
            for (String part : path.substring(STORAGE.length() + 1).split("/")) {
                Directory next = cursor.child(part);
                cursor.close();
                cursor = next;
            }
            Directory result = cursor; cursor = null;
            return result;
        } finally { if (cursor != null) cursor.close(); }
    }

    static String list(String path, int offset) {
        try {
            if (offset < 0 || offset > MAX_NODES) throw new IOException("无效分页位置");
            try (Directory directory = open(path)) {
                List<String> names = names(directory);
                List<String> sorted = new ArrayList<>();
                for (String name : names) if (FilePolicy.validName(name)) sorted.add(name);
                Collections.sort(sorted);
                JSONArray entries = new JSONArray();
                int end = Math.min(sorted.size(), offset + PAGE);
                for (int i = offset; i < end; i++) {
                    String name = sorted.get(i);
                    JSONObject entry = new JSONObject().put("name", name);
                    try {
                        StructStat stat = Os.lstat(directory.entry(name));
                        String type = OsConstants.S_ISDIR(stat.st_mode) ? "directory"
                                : OsConstants.S_ISREG(stat.st_mode) ? "file"
                                : OsConstants.S_ISLNK(stat.st_mode) ? "symlink" : "special";
                        entry.put("type", type).put("size", stat.st_size).put("modified", stat.st_mtime * 1000);
                    } catch (Exception e) { entry.put("type", "unavailable").put("reason", reason(e)); }
                    entries.put(entry);
                }
                return "0\n" + new JSONObject().put("path", path).put("entries", entries)
                        .put("total", sorted.size()).put("nextOffset", end < sorted.size() ? end : -1)
                        .put("unsupportedNames", names.size() - sorted.size()).toString();
            }
        } catch (Exception e) { return "-1\n" + reason(e); }
    }

    static String operation(String operation, String source, String destination) {
        synchronized (MUTATION_LOCK) {
            boolean started = false;
            try {
                if (!FilePolicy.allowed(source, false)) throw new IOException("不能修改目录根或越界路径");
                if (!"copy".equals(operation) && !"rename".equals(operation) && !"delete".equals(operation))
                    throw new IOException("不支持的文件操作");
                if (!"delete".equals(operation)) {
                    if (!FilePolicy.allowed(destination, false) || FilePolicy.nested(source, destination))
                        throw new IOException("目标路径无效，或目标位于源目录内部");
                    if ("rename".equals(operation) && !FilePolicy.validRename(source, destination))
                        throw new IOException("重命名必须在原目录中进行");
                }
                Budget budget = new Budget();
                try (Directory parent = open(FilePolicy.parent(source))) {
                    String name = FilePolicy.name(source);
                    StructStat original = checkedStat(parent, name);
                    if ("delete".equals(operation)) {
                        // Preflight the complete subtree before the first irreversible deletion.
                        inspect(parent, name, 0, budget);
                        budget = new Budget();
                        started = true;
                        remove(parent, name, original, 0, budget);
                        return "0\n删除完成；此操作不可自动还原";
                    }
                    try (Directory target = open(FilePolicy.parent(destination))) {
                        String targetName = FilePolicy.name(destination);
                        absent(target, targetName);
                        if ("rename".equals(operation)) {
                            // Atomic no-replace rename. A separate exists check followed by
                            // Java Files.move can still overwrite a racing new destination.
                            if (!same(original, checkedStat(parent, name))) throw new IOException("源文件已变化，请刷新");
                            started = true;
                            NativeFiles.renameNoReplace(parent.entry(name),target.entry(targetName));
                            StructStat after = checkedStat(target, targetName);
                            if (!same(original, after)) throw new IOException("重命名后的文件身份不一致，请检查目录");
                            return "0\n重命名完成";
                        }
                        inspect(parent, name, 0, budget);
                        budget = new Budget();
                        started = true;
                        copy(parent, name, target, targetName, 0, budget);
                        return "0\n复制完成（" + budget.bytes + " 字节）；原文件保留，副本不自动删除";
                    }
                }
            } catch (Exception e) {
                String partial = started ? "\n操作可能部分完成，请刷新检查。" +
                        ("copy".equals(operation) ? "目标若有不完整副本，请确认后自行删除。" : "") : "";
                return "-1\n" + reason(e) + partial;
            }
        }
    }

    /** Imports only an APK-matched expansion file; never accepts arbitrary destination paths. */
    static String importObb(String target, ParcelFileDescriptor source, long size) {
        if (source == null) return "-1\nOBB 输入流无效";
        synchronized (MUTATION_LOCK) {
            AtomicReference<Closeable> activeOutput = new AtomicReference<>();
            AtomicBoolean timedOut = new AtomicBoolean();
            ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r,"modify-obb-timeout"); t.setDaemon(true); return t;
            });
            watchdog.schedule(() -> {
                timedOut.set(true);
                try { source.close(); } catch (Exception ignored) {}
                Closeable out = activeOutput.get();
                if (out != null) try { out.close(); } catch (Exception ignored) {}
            },180,TimeUnit.SECONDS);
            try (java.io.InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(source)) {
                if (!FilePolicy.validObbTarget(target)) throw new IOException("OBB 目标包名或文件名无效");
                if (size <= 0 || size > 8L * 1024 * 1024 * 1024) throw new IOException("OBB 大小必须为 1 字节到 8 GiB");
                String tail = target.substring(FilePolicy.OBB.length() + 1);
                String packageName = tail.substring(0,tail.indexOf('/'));
                String filename = FilePolicy.name(target);
                Budget budget = new Budget();
                try (Directory root = open(FilePolicy.OBB)) {
                    boolean madePackage = false;
                    try { Os.mkdir(root.entry(packageName),0700); madePackage = true; }
                    catch (ErrnoException e) { if (e.errno != OsConstants.EEXIST) throw e; }
                    StructStat packageIdentity = checkedStat(root,packageName);
                    boolean complete = false;
                    try (Directory directory = root.child(packageName)) {
                        StructStat created = null;
                        try (ParcelFileDescriptor output = own(openDescriptor(directory.entry(filename), OsConstants.O_WRONLY | OsConstants.O_CREAT
                                | OsConstants.O_EXCL | OsConstants.O_NOFOLLOW,0600));
                             OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                            activeOutput.set(out);
                            created = Os.fstat(output.getFileDescriptor());
                            byte[] buffer = new byte[65536]; long left = size;
                            while (left > 0) {
                                int count = in.read(buffer,0,(int)Math.min(buffer.length,left));
                                if (count < 0) throw new IOException("OBB 输入提前结束");
                                if (count == 0) continue;
                                budget.bytes(count); out.write(buffer,0,count); left -= count;
                            }
                            if (in.read() != -1) throw new IOException("OBB 大小与确认时不一致");
                            output.getFileDescriptor().sync();
                            if (!same(created,checkedStat(directory,filename))) throw new IOException("OBB 目标在写入时发生变化");
                            complete = true;
                        } finally {
                            activeOutput.set(null);
                            if (!complete && created != null) {
                                try {
                                    if (same(created,Os.lstat(directory.entry(filename)))) Os.remove(directory.entry(filename));
                                } catch (Exception ignored) { /* Do not remove a replaced or inaccessible inode. */ }
                            }
                        }
                    } finally {
                        if (!complete && madePackage) {
                            try {
                                if (same(packageIdentity,Os.lstat(root.entry(packageName)))) Os.remove(root.entry(packageName));
                            } catch (Exception ignored) { /* Only an empty directory owned by this import is removable. */ }
                        }
                    }
                }
                return "0\nOBB 已写入 " + target;
            } catch (Exception e) { return "-1\nOBB 导入失败：" + (timedOut.get() ? "传输超过 180 秒，已关闭输入输出流" : reason(e)); }
            finally { watchdog.shutdownNow(); }
        }
    }

    private static boolean same(StructStat a, StructStat b) {
        return a.st_dev == b.st_dev && a.st_ino == b.st_ino && a.st_mode == b.st_mode;
    }

    private static StructStat checkedStat(Directory directory, String name) throws Exception {
        StructStat stat = Os.lstat(directory.entry(name));
        if (OsConstants.S_ISLNK(stat.st_mode)) throw new IOException("拒绝跟随或修改符号链接");
        if (!OsConstants.S_ISDIR(stat.st_mode) && !OsConstants.S_ISREG(stat.st_mode))
            throw new IOException("仅支持普通文件和目录");
        return stat;
    }

    private static void absent(Directory directory, String name) throws Exception {
        try { Os.lstat(directory.entry(name)); }
        catch (ErrnoException e) {
            if (e.errno == OsConstants.ENOENT) return;
            throw e;
        }
        throw new IOException("目标已存在，禁止覆盖；请更换名称");
    }

    private static String[] children(Directory directory) throws IOException {
        String[] result = names(directory).toArray(new String[0]);
        for (String name : result) requireName(name);
        return result;
    }

    private static List<String> names(Directory directory) throws IOException {
        List<String> result = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(directory.anchor))) {
            for (Path child : stream) {
                if (result.size() >= MAX_NODES) throw new IOException("目录超过 50000 项，请分批处理");
                result.add(child.getFileName().toString());
            }
        }
        return result;
    }

    private static void inspect(Directory parent, String name, int depth, Budget budget) throws Exception {
        budget.node(depth);
        StructStat stat = checkedStat(parent, name);
        if (OsConstants.S_ISDIR(stat.st_mode)) {
            try (Directory directory = parent.child(name)) {
                for (String child : children(directory)) inspect(directory, child, depth + 1, budget);
            }
        }
    }

    private static void copy(Directory source, String name, Directory target, String targetName,
                             int depth, Budget budget) throws Exception {
        budget.node(depth);
        StructStat original = checkedStat(source, name);
        if (OsConstants.S_ISDIR(original.st_mode)) {
            Os.mkdir(target.entry(targetName), 0700);
            try (Directory input = source.child(name); Directory output = target.child(targetName)) {
                for (String child : children(input)) copy(input, child, output, child, depth + 1, budget);
            }
            return;
        }
        try (ParcelFileDescriptor input = own(openDescriptor(source.entry(name), OsConstants.O_RDONLY | OsConstants.O_NOFOLLOW,0));
             InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(input)) {
            if (!same(original, Os.fstat(input.getFileDescriptor()))) throw new IOException("源文件已变化，请刷新");
            try (ParcelFileDescriptor output = own(openDescriptor(target.entry(targetName), OsConstants.O_WRONLY | OsConstants.O_CREAT
                    | OsConstants.O_EXCL | OsConstants.O_NOFOLLOW,0600));
                 OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                byte[] buffer = new byte[65536];
                long left = original.st_size;
                while (left > 0) {
                    int count = in.read(buffer, 0, (int)Math.min(buffer.length, left));
                    if (count < 0) throw new IOException("复制过程中源文件被截短");
                    if (count == 0) continue;
                    budget.bytes(count); out.write(buffer, 0, count); left -= count;
                }
                StructStat after = Os.fstat(input.getFileDescriptor());
                if (in.read() != -1 || after.st_size != original.st_size || after.st_mtime != original.st_mtime)
                    throw new IOException("复制过程中源文件被修改，请重试");
                output.getFileDescriptor().sync();
            }
        }
    }

    /** FileInputStream(FileDescriptor) does not own raw Os.open descriptors on Android. */
    private static ParcelFileDescriptor own(FileDescriptor raw) throws IOException {
        ParcelFileDescriptor duplicate=null;
        try { duplicate=ParcelFileDescriptor.dup(raw); return duplicate; }
        finally {
            try { Os.close(raw); }
            catch (ErrnoException e) {
                if (duplicate != null) try { duplicate.close(); } catch (IOException ignored) {}
                throw new IOException("无法转移文件描述符所有权",e);
            }
        }
    }

    private static void remove(Directory parent, String name, StructStat original,
                               int depth, Budget budget) throws Exception {
        budget.node(depth);
        if (!same(original, checkedStat(parent, name))) throw new IOException("删除对象已变化，请刷新");
        if (OsConstants.S_ISDIR(original.st_mode)) {
            try (Directory directory = parent.child(name)) {
                for (String child : children(directory))
                    remove(directory, child, checkedStat(directory, child), depth + 1, budget);
            }
            if (!same(original, checkedStat(parent, name))) throw new IOException("目录已变化，停止删除");
            Os.remove(parent.entry(name));
        } else {
            if (!same(original, checkedStat(parent, name))) throw new IOException("文件已变化，停止删除");
            Os.remove(parent.entry(name));
        }
    }

    private static String reason(Exception error) {
        if (error instanceof ErrnoException) {
            int errno = ((ErrnoException)error).errno;
            if (errno == OsConstants.EACCES || errno == OsConstants.EPERM)
                return "系统拒绝访问此目录。已使用 Shizuku 的 Shell 权限，但当前系统或厂商仍有限制；无需反复授权。";
            if (errno == OsConstants.ELOOP) return "检测到符号链接，已阻止目录跳转";
            if (errno == OsConstants.ENOSPC) return "可用空间不足；请检查目标目录是否留下部分副本";
            if (errno == OsConstants.EROFS) return "目标存储为只读，无法修改";
            if (errno == OsConstants.ENOENT) return "文件或目录已不存在，请刷新";
            if (errno == OsConstants.EEXIST) return "目标已存在，禁止覆盖；请先检查现有文件";
        }
        String message = error.getMessage();
        return message == null ? error.getClass().getSimpleName() : message;
    }
}
