package com.often591.modify;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.Closeable;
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

    /** Native O_DIRECTORY/CLOEXEC ownership avoids API 26-28 ParcelFileDescriptor.dup flag loss. */
    static ParcelFileDescriptor openDirectory(String path, boolean trustedRoot) throws Exception {
        if (trustedRoot) {
            if (!STORAGE.equals(path)) throw new IOException("不支持的共享存储根目录");
            return NativeFiles.openStorageRoot();
        }
        return NativeFiles.openDirectoryChild(path);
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
        if ("recycleScan".equals(operation)) return recycleScan();
        synchronized (MUTATION_LOCK) {
            // False until something on disk may have been modified; a failure before that is
            // reported as "-2" so the journal does not keep an undo for a change that never happened.
            boolean[] changed = {false};
            try {
                if (!FilePolicy.allowed(source, false)) throw new IOException("不能修改目录根或越界路径");
                switch (operation) {
                    case "measure": return measure(source);
                    case "freeName": return freeName(source);
                    case "purge": changed[0] = true; return purge(source);
                    case "recycle":
                        if (!FilePolicy.validRecycle(source, destination)) throw new IOException("回收桶目标无效");
                        return recycle(source, destination, changed);
                    case "restore":
                        if (!FilePolicy.validRestore(source, destination)) throw new IOException("还原目标必须在原应用目录内，且不能在回收桶中");
                        return restore(source, destination, changed);
                    default: break;
                }
                if (!"copy".equals(operation) && !"rename".equals(operation) && !"delete".equals(operation))
                    throw new IOException("不支持的文件操作");
                if (FilePolicy.inRecycle(source) || FilePolicy.inRecycle(destination))
                    throw new IOException("回收桶中的项目只能在“回收桶”页面还原或永久删除");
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
                        changed[0] = true;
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
                            move(parent, name, target, targetName, original, changed);
                            StructStat after = checkedStat(target, targetName);
                            if (!same(original, after)) throw new IOException("重命名后的文件身份不一致，请检查目录");
                            return "0\n重命名完成";
                        }
                        inspect(parent, name, 0, budget);
                        budget = new Budget();
                        changed[0] = true;
                        copy(parent, name, target, targetName, 0, budget);
                        return "0\n复制完成（" + budget.bytes + " 字节）；原文件保留，副本不自动删除";
                    }
                }
            } catch (Exception e) {
                String partial = changed[0] ? "\n操作可能部分完成，请刷新检查。" +
                        ("copy".equals(operation) ? "目标若有不完整副本，请确认后自行删除。" : "") : "";
                return (changed[0] ? "-1\n" : "-2\n") + reason(e) + partial;
            }
        }
    }

    /** Imports only an APK-matched expansion file; never accepts arbitrary destination paths. */
    static String importObb(String target, ParcelFileDescriptor source, long size,String sha256) {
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
                if (!ObbDigest.valid(size,sha256)) throw new IOException("OBB 大小或 SHA-256 无效");
                String tail = target.substring(FilePolicy.OBB.length() + 1);
                String packageName = tail.substring(0,tail.indexOf('/'));
                String filename = FilePolicy.name(target);
                try (Directory root = open(FilePolicy.OBB)) {
                    boolean madePackage = false;
                    try { Os.mkdir(root.entry(packageName),0700); madePackage = true; }
                    catch (ErrnoException e) { if (e.errno != OsConstants.EEXIST) throw e; }
                    StructStat packageIdentity = checkedStat(root,packageName);
                    boolean complete = false;
                    try (Directory directory = root.child(packageName)) {
                        // The installed app must not observe the final OBB name until bytes are verified.
                        absent(directory,filename);
                        if (!same(packageIdentity, Os.fstat(directory.descriptor.getFileDescriptor())))
                            throw new IOException("OBB 目标目录已变化，请刷新后重试");
                        // Some emulated filesystems do not expose free space. In that case
                        // keep the existing bounded copy, sync and read-back checks.
                        long available = -1;
                        try { available = new android.os.StatFs(directory.anchor).getAvailableBytes(); }
                        catch (IllegalArgumentException | SecurityException ignored) { }
                        if (available >= 0 && available < size)
                            throw new IOException("OBB 空间不足，需要 " + size + " B，可用 " + available + " B");
                        String staged=".modify-obb-"+java.util.UUID.randomUUID()+".tmp";
                        StructStat created = null;
                        try {
                            try (ParcelFileDescriptor output = NativeFiles.createExclusive(directory.entry(staged));
                                 OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                                activeOutput.set(out);
                                created = Os.fstat(output.getFileDescriptor());
                                ObbDigest.verify(in,out,size,sha256,timedOut::get,n->{});
                                out.flush();
                                output.getFileDescriptor().sync();
                            }
                            activeOutput.set(null);
                            StructStat verified;
                            try (ParcelFileDescriptor input=NativeFiles.openReadOnly(directory.entry(staged));
                                 InputStream readback=new ParcelFileDescriptor.AutoCloseInputStream(input)) {
                                activeOutput.set(readback);
                                if (!same(created,Os.fstat(input.getFileDescriptor()))) throw new IOException("OBB 暂存文件身份已改变");
                                ObbDigest.verify(readback,null,size,sha256,timedOut::get,n->{});
                                verified=Os.fstat(input.getFileDescriptor());
                            }
                            StructStat beforePublish=checkedStat(directory,staged);
                            if(timedOut.get()||!same(created,beforePublish)||!same(verified,beforePublish)
                                    ||beforePublish.st_size!=size||beforePublish.st_mtime!=verified.st_mtime
                                    ||beforePublish.st_ctime!=verified.st_ctime)
                                throw new IOException("OBB 暂存文件在验证后发生变化，未发布");
                            // Atomic no-replace: a concurrent new destination remains untouched.
                            if (!same(packageIdentity,checkedStat(root,packageName)))
                                throw new IOException("OBB 目标目录在校验期间发生变化，未发布");
                            NativeFiles.renameNoReplace(directory.entry(staged),directory.entry(filename));
                            // Do not delete an already published file if identity is now uncertain.
                            if (!same(packageIdentity,checkedStat(root,packageName)) ||
                                    !same(created,checkedStat(directory,filename))) throw new IOException("已执行发布，但目标身份待确认；请刷新检查");
                            complete = true;
                        } finally {
                            activeOutput.set(null);
                            if (!complete && created != null) {
                                try {
                                    if (same(created,Os.lstat(directory.entry(staged)))) Os.remove(directory.entry(staged));
                                } catch (Exception ignored) { /* Never delete a substituted inode or the final path. */ }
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
                return "0\nOBB 已读回 SHA-256 验证并原子发布 " + target;
            } catch (Exception e) {
                String detail = timedOut.get() ? "传输超过 180 秒，已关闭输入输出流" : reason(e);
                if (detail != null && detail.contains("不支持原子且不覆盖的重命名")) {
                    detail += "。请检查目标目录，确认没有同名文件后，从原始安装包手动提取 OBB 到 " + target + "，遇到覆盖提示请取消。";
                }
                return "-1\nOBB 导入失败：" + detail;
            }
            finally { watchdog.shutdownNow(); }
        }
    }

    // ---- Recycle bin ------------------------------------------------------------
    // Every move is a no-replace rename inside one package directory, so it never
    // copies data or crosses a storage/quota boundary. The bin is not a recovery
    // tool: it only holds what Modify itself moved there.

    private static long size(Directory parent, String name, int depth, Budget budget) throws Exception {
        budget.node(depth);
        StructStat stat = checkedStat(parent, name);
        if (!OsConstants.S_ISDIR(stat.st_mode)) return stat.st_size;
        long total = 0;
        try (Directory directory = parent.child(name)) {
            for (String child : children(directory)) total += size(directory, child, depth + 1, budget);
        }
        return total;
    }

    private static String measure(String path) throws Exception {
        try (Directory parent = open(FilePolicy.parent(path))) {
            String name = FilePolicy.name(path);
            StructStat stat = checkedStat(parent, name);
            Budget budget = new Budget();
            long bytes = size(parent, name, 0, budget);
            return "0\n" + new JSONObject().put("size", bytes).put("nodes", budget.nodes)
                    .put("type", OsConstants.S_ISDIR(stat.st_mode) ? "directory" : "file").toString();
        }
    }

    /** The native opener reports errno inside an IOException; Os calls throw ErrnoException. */
    private static boolean missing(Exception e) {
        if (e instanceof ErrnoException) return ((ErrnoException) e).errno == OsConstants.ENOENT;
        return e instanceof IOException && FilePolicy.notFoundMessage(e.getMessage());
    }

    /** First name in the destination directory that does not exist yet: name, name (2), name (3)… */
    private static String freeName(String desired) throws Exception {
        if (!FilePolicy.recyclable(desired)) throw new IOException("目标必须位于应用目录内");
        String directory = FilePolicy.parent(desired), name = FilePolicy.name(desired);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, extension = dot > 0 ? name.substring(dot) : "";
        try (Directory target = open(directory)) {
            for (int i = 1; i <= 99; i++) {
                String candidate = i == 1 ? name : base + " (" + i + ")" + extension;
                if (!FilePolicy.validName(candidate)) break;
                try { Os.lstat(target.entry(candidate)); }
                catch (ErrnoException e) {
                    if (e.errno == OsConstants.ENOENT)
                        return "0\n" + new JSONObject().put("path", directory + "/" + candidate);
                    throw e;
                }
            }
        } catch (Exception e) {
            if (missing(e)) throw new IOException("原目录已不存在");
            throw e;
        }
        throw new IOException("同名文件过多，请手动指定名称");
    }

    private static boolean makeDirectory(Directory parent, String name) throws Exception {
        try { Os.mkdir(parent.entry(name), 0700); return true; }
        catch (ErrnoException e) { if (e.errno != OsConstants.EEXIST) throw e; }
        if (!OsConstants.S_ISDIR(checkedStat(parent, name).st_mode)) throw new IOException("回收桶路径被普通文件占用");
        return false;
    }

    /** Atomic no-replace rename that keeps "changed" false when the source is provably still in place. */
    private static void move(Directory from, String name, Directory to, String targetName,
                             StructStat original, boolean[] changed) throws Exception {
        changed[0] = true;
        try { NativeFiles.renameNoReplace(from.entry(name), to.entry(targetName)); }
        catch (Exception e) {
            try { changed[0] = !same(original, checkedStat(from, name)); }
            catch (Exception unreadable) { /* stays uncertain */ }
            throw e;
        }
    }

    private static String recycle(String source, String item, boolean[] changed) throws Exception {
        try (Directory parent = open(FilePolicy.parent(source))) {
            String name = FilePolicy.name(source);
            StructStat original = checkedStat(parent, name);
            long bytes = size(parent, name, 0, new Budget());
            String id = FilePolicy.recycleIdOf(item);
            try (Directory pkg = open(FilePolicy.packageDir(source))) {
                makeDirectory(pkg, FilePolicy.RECYCLE);
                try (Directory bin = pkg.child(FilePolicy.RECYCLE)) {
                    boolean made = makeDirectory(bin, id);
                    boolean moved = false;
                    String slotName = FilePolicy.name(item);
                    try (Directory slot = bin.child(id)) {
                        absent(slot, slotName);
                        if (!same(original, checkedStat(parent, name))) throw new IOException("源文件已变化，请刷新");
                        move(parent, name, slot, slotName, original, changed);
                        moved = true;
                        if (!same(original, checkedStat(slot, slotName))) throw new IOException("移入回收桶后的文件身份不一致，请检查回收桶");
                    } finally {
                        if (!moved && made) try { Os.remove(bin.entry(id)); } catch (Exception ignored) { /* keep a non-empty slot */ }
                    }
                }
            }
            return "0\n" + new JSONObject().put("item", item).put("size", bytes).put("message", "已移入回收桶，可还原").toString();
        }
    }

    private static String restore(String item, String destination, boolean[] changed) throws Exception {
        String slotPath = FilePolicy.parent(item), id = FilePolicy.recycleIdOf(item);
        try (Directory slot = open(slotPath)) {
            String name = FilePolicy.name(item);
            StructStat original = checkedStat(slot, name);
            Directory target;
            try { target = open(FilePolicy.parent(destination)); }
            catch (Exception e) {
                if (missing(e)) throw new IOException("原目录已不存在");
                throw e;
            }
            try {
                String targetName = FilePolicy.name(destination);
                absent(target, targetName);
                move(slot, name, target, targetName, original, changed);
                if (!same(original, checkedStat(target, targetName))) throw new IOException("还原后的文件身份不一致，请检查目录");
            } finally { target.close(); }
        }
        try (Directory bin = open(FilePolicy.parent(slotPath))) { Os.remove(bin.entry(id)); }
        catch (Exception ignored) { /* An unexpected leftover keeps the slot visible in the bin. */ }
        return "0\n" + new JSONObject().put("item", destination).put("message", "已还原到 " + destination).toString();
    }

    private static String purge(String slotPath) throws Exception {
        if (!FilePolicy.recycleSlot(slotPath)) throw new IOException("只能永久删除回收桶中的项目");
        try (Directory bin = open(FilePolicy.parent(slotPath))) {
            String id = FilePolicy.name(slotPath);
            StructStat original = checkedStat(bin, id);
            if (!OsConstants.S_ISDIR(original.st_mode)) throw new IOException("回收桶项目结构异常");
            inspect(bin, id, 0, new Budget());
            remove(bin, id, original, 0, new Budget());
            return "0\n已永久删除；此操作不可还原";
        }
    }

    /** Read-only listing of every package's bin, bounded by the shared node and time budget. */
    static String recycleScan() {
        try {
            JSONArray items = new JSONArray(); Budget budget = new Budget(); boolean truncated = false;
            for (String root : new String[]{FilePolicy.DATA, FilePolicy.OBB}) {
                Directory opened;
                try { opened = open(root); }
                catch (Exception e) { if (missing(root)) continue; throw e; } // e.g. no Android/obb yet
                try (Directory top = opened) {
                    List<String> packages = names(top); Collections.sort(packages);
                    for (String pkg : packages) {
                        if (!FilePolicy.validName(pkg)) continue;
                        StructStat bin;
                        try { bin = Os.lstat(top.entry(pkg) + "/" + FilePolicy.RECYCLE); }
                        catch (ErrnoException e) { continue; }
                        if (!OsConstants.S_ISDIR(bin.st_mode)) continue;
                        try (Directory owner = top.child(pkg); Directory recycle = owner.child(FilePolicy.RECYCLE)) {
                            List<String> slots = names(recycle); Collections.sort(slots);
                            for (String id : slots) {
                                if (!FilePolicy.validRecycleId(id)) continue;
                                if (items.length() >= 2000) { truncated = true; break; }
                                String slotPath = root + "/" + pkg + "/" + FilePolicy.RECYCLE + "/" + id;
                                try (Directory slot = recycle.child(id)) {
                                    List<String> entries = names(slot);
                                    if (entries.isEmpty()) items.put(new JSONObject().put("slot", slotPath).put("empty", true));
                                    for (String name : entries) {
                                        JSONObject entry = new JSONObject().put("slot", slotPath).put("name", name);
                                        if (!FilePolicy.validName(name)) { items.put(entry.put("type", "unavailable")); continue; }
                                        entry.put("item", slotPath + "/" + name);
                                        try {
                                            StructStat stat = checkedStat(slot, name);
                                            entry.put("type", OsConstants.S_ISDIR(stat.st_mode) ? "directory" : "file")
                                                    .put("modified", stat.st_mtime * 1000);
                                            try { entry.put("size", size(slot, name, 0, budget)); }
                                            catch (IOException tooLarge) { entry.put("size", -1); }
                                        } catch (Exception e) { entry.put("type", "unavailable").put("reason", reason(e)); }
                                        items.put(entry);
                                    }
                                } catch (Exception e) {
                                    items.put(new JSONObject().put("slot", slotPath).put("type", "unavailable").put("reason", reason(e)));
                                }
                            }
                        } catch (Exception e) { /* An unreadable package directory is skipped, not fatal. */ }
                        if (truncated) break;
                    }
                }
                if (truncated) break;
            }
            return "0\n" + new JSONObject().put("items", items).put("truncated", truncated).toString();
        } catch (Exception e) { return "-1\n" + reason(e); }
    }

    private static boolean missing(String path) {
        try { Os.lstat(path); return false; }
        catch (ErrnoException e) { return e.errno == OsConstants.ENOENT; }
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
        try (ParcelFileDescriptor input = NativeFiles.openReadOnly(source.entry(name));
             InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(input)) {
            if (!same(original, Os.fstat(input.getFileDescriptor()))) throw new IOException("源文件已变化，请刷新");
            try (ParcelFileDescriptor output = NativeFiles.createExclusive(target.entry(targetName));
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
            if (errno == OsConstants.EXDEV) return "系统不允许在这两个目录之间直接移动（跨存储或配额限制），文件保持原位";
            if (errno == OsConstants.ENOTEMPTY) return "目录不为空，已停止";
        }
        String message = error.getMessage();
        return message == null ? error.getClass().getSimpleName() : message;
    }
}
