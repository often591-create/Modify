package com.often591.modify;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;

/**
 * Runs inside the Shizuku UserService. A detached shell, not an Activity or a
 * UserService timer, owns the whole preview and its rollback. No caller-provided
 * text is interpolated into shell code. Only validated values become argv.
 */
final class DisplayWatchdog {
    private static final File ROOT = new File("/data/local/tmp/modify-display-v1");
    private static final String BIN = "/system/bin/";
    private DisplayWatchdog() {}

    static synchronized String preview(String token, String kind, String value, String restoreValue) {
        if (!TuningValues.token(token) || !TuningValues.displayValue(kind, value)
                || !TuningValues.displayValue(kind, restoreValue)) return "-1\n无效的屏幕预览参数";
        File dir = null;
        boolean launched = false;
        boolean locked = false;
        boolean goIssued = false;
        try {
            for (String tool : new String[]{"sh", "setsid", "timeout", "wm", "am", "sleep", "mkdir", "mv", "grep"})
                if (!new File(BIN + tool).canExecute())
                    throw new IOException("系统缺少 " + tool + "，不能保证自动还原，已禁止修改");
            privateDirectory(ROOT, false);
            File active = new File(ROOT, "active");
            if (active.exists()) {
                checkDirectory(active);
                String previous = read(new File(active, "owner"), 64).trim();
                if (!TuningValues.token(previous)) throw new IOException("上次预览保护锁异常，已禁止继续修改");
                String s = stateFile(directory(previous));
                if ("kept".equals(s) || "restored".equals(s)) {
                    // Only the owning guard removes its lock. Never unlink a lock
                    // that a finishing guard could still be releasing concurrently.
                    for (int n = 0; n < 20 && active.exists(); n++) Thread.sleep(25);
                }
                if (active.exists()) throw new IOException("另一次屏幕预览仍在进行或还原未确认，请稍后检查");
            }
            privateDirectory(active, true);
            locked = true;
            writeNew(new File(active, "owner"), token);
            dir = directory(token);
            privateDirectory(dir, true);
            writeNew(new File(dir, "meta"), kind + "\n" + value + "\n" + restoreValue + "\n");
            writeNew(new File(dir, "state"), "preparing\n");
            writeNew(new File(dir, "guard.sh"), script());
            // setsid detaches the session; all standard descriptors are redirected.
            // The guard traps HUP before changing anything. It has no Binder dependency.
            new ProcessBuilder(BIN + "setsid", BIN + "sh", new File(dir, "guard.sh").getAbsolutePath(),
                    dir.getAbsolutePath(), kind, value, restoreValue, BIN + "wm", BIN + "timeout", "10000", "/system/bin:/system/xbin", BIN + "am")
                    .directory(dir).redirectInput(new File("/dev/null"))
                    .redirectErrorStream(true).redirectOutput(new File(dir, "guard.log")).start();
            launched = true;
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (System.nanoTime() < until) {
                String s = stateFile(dir);
                if ("armed".equals(s) && !goIssued) {
                    goIssued = true;
                    request(dir, "go.request");
                }
                if ("waiting".equals(s) || "kept".equals(s)) return status(token);
                if ("restored".equals(s) || "failed".equals(s)) return "-1\n" + statusBody(dir);
                Thread.sleep(40);
            }
            // Never keep a preview whose initial result is uncertain.
            request(dir, "revert.request");
            if (!goIssued) {
                replaceState(dir, "restored");
                release(token);
                return "-1\n独立还原保护未能就绪，未发送修改许可，已禁止修改";
            }
            return "-1\n预览启动结果未确认；独立保护程序将还原，请等待后刷新";
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            if (launched && dir != null) {
                try { request(dir, "revert.request"); } catch (Exception ignored) {}
            } else if (locked) {
                // No process was started and therefore no display command could have run.
                try {
                    if (dir != null && dir.isDirectory()) replaceState(dir, "restored");
                    release(token);
                } catch (Exception ignored) { /* Preserve the lock on uncertainty. */ }
            }
            return "-1\n屏幕预览未完成：" + e.getMessage();
        }
    }

    static synchronized String decide(String token, boolean keep) {
        try {
            File dir = checkedDirectory(token);
            String state = stateFile(dir);
            if (keep && "kept".equals(state) || !keep && "restored".equals(state)) return "0\n" + statusBody(dir);
            if (!keep && "failed".equals(state)) {
                retryRollback(token, dir);
            } else {
                if (!"waiting".equals(state) && !(!keep && ("applying".equals(state) || "armed".equals(state) || "preparing".equals(state))))
                    return "-1\n" + statusBody(dir);
                request(dir, keep ? "keep.request" : "revert.request");
            }
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
            do {
                state = stateFile(dir);
                if ("kept".equals(state) || "restored".equals(state) || "failed".equals(state)) {
                    boolean accepted = keep ? "kept".equals(state) : "restored".equals(state);
                    return (accepted ? "0\n" : "-1\n") + statusBody(dir);
                }
                Thread.sleep(40);
            } while (System.nanoTime() < until);
            return "-1\n" + statusBody(dir);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return "-1\n无法确认屏幕预览结果：" + e.getMessage();
        }
    }

    private static void retryRollback(String token, File dir) throws IOException {
        File active = new File(ROOT, "active");
        checkDirectory(active);
        if (!token.equals(read(new File(active, "owner"), 64).trim()))
            throw new IOException("屏幕保护锁已变化，拒绝还原");
        String[] meta = read(new File(dir, "meta"), 256).trim().split("\\n");
        if (meta.length != 3 || !TuningValues.displayValue(meta[0], meta[1])
                || !TuningValues.displayValue(meta[0], meta[2]))
            throw new IOException("原始屏幕设置记录无效");
        // A failed guard has exited, but its lock remains. This is an explicit
        // retry of the existing journal's undo, never a new preview.
        File script = new File(dir, "guard.sh");
        if (!Files.isRegularFile(script.toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("还原保护脚本缺失");
        replaceState(dir, "restoring");
        try {
            new ProcessBuilder(BIN + "setsid", BIN + "sh", script.getAbsolutePath(), dir.getAbsolutePath(),
                    meta[0], meta[1], meta[2], BIN + "wm", BIN + "timeout", "10000", "/system/bin:/system/xbin", BIN + "am", "restore")
                    .directory(dir).redirectInput(new File("/dev/null"))
                    .redirectErrorStream(true).redirectOutput(new File(dir, "retry.log")).start();
        } catch (IOException e) {
            replaceState(dir, "failed");
            throw e;
        }
    }

    static synchronized String status(String token) {
        try { return "0\n" + statusBody(checkedDirectory(token)); }
        catch (Exception e) { return "-1\nunknown\n0\n" + e.getMessage(); }
    }

    private static String statusBody(File dir) throws IOException {
        String s = stateFile(dir);
        String deadline = new File(dir, "deadline").isFile() ? read(new File(dir, "deadline"), 64).trim() : "0";
        if (!deadline.matches("[0-9]{1,16}")) deadline = "0";
        String detail = new File(dir, "detail").isFile() ? read(new File(dir, "detail"), 2048).trim() : "";
        return s + "\n" + deadline + "\n" + detail;
    }

    private static File directory(String token) throws IOException {
        if (!TuningValues.token(token)) throw new IOException("无效的预览标识");
        return new File(ROOT, token);
    }
    private static File checkedDirectory(String token) throws IOException {
        checkDirectory(ROOT);
        File dir = directory(token);
        checkDirectory(dir);
        return dir;
    }
    private static void privateDirectory(File dir, boolean requireNew) throws IOException {
        if (!dir.exists() || requireNew)
            Files.createDirectory(dir.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        checkDirectory(dir);
    }
    private static void checkDirectory(File dir) throws IOException {
        if (!Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)
                || !dir.getCanonicalFile().equals(dir.getAbsoluteFile())) throw new IOException("保护目录无效");
    }
    private static void writeNew(File file, String value) throws IOException {
        try (java.io.OutputStream out = Files.newOutputStream(file.toPath(), StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            out.write(value.getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream out = new FileOutputStream(file, true)) { out.getFD().sync(); }
    }
    private static void request(File dir, String name) throws IOException {
        File f = new File(dir, name);
        if (Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException("确认文件无效");
            return;
        }
        writeNew(f, "1\n");
    }
    private static String stateFile(File dir) throws IOException {
        return TuningValues.state(read(new File(dir, "state"), 64).trim());
    }
    private static String read(File f, int max) throws IOException {
        if (!Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS) || f.length() > max)
            throw new IOException("保护文件缺失或过大");
        byte[] bytes = new byte[max];
        int n = 0;
        try (java.io.InputStream in = Files.newInputStream(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            int count;
            while (n < max && (count = in.read(bytes, n, max - n)) > 0) n += count;
            if (in.read() != -1) throw new IOException("保护文件过大");
        }
        return new String(bytes, 0, n, StandardCharsets.UTF_8);
    }
    private static void replaceState(File dir, String state) throws IOException {
        File next = new File(dir, "state.java");
        writeNew(next, state + "\n");
        Files.move(next.toPath(), new File(dir, "state").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
    private static void release(String token) throws IOException {
        File active = new File(ROOT, "active"), owner = new File(active, "owner");
        if (active.isDirectory() && token.equals(read(owner, 64).trim())) {
            Files.delete(owner.toPath());
            Files.delete(active.toPath());
        }
    }

    /** Parameters are passed as argv. Tests exercise this exact script with a fake wm. */
    static String script() {
        return String.join("\n",
            "#!/system/bin/sh",
            "trap '' HUP",
            "umask 077",
            "d=$1; kind=$2; value=$3; restore=$4; wm=$5; timeout=$6; duration=$7; PATH=$8; am=$9; export PATH",
            "state() { printf '%s\\n' \"$1\" > \"$d/state.next\" && mv -f \"$d/state.next\" \"$d/state\"; }",
            "detail() { printf '%s\\n' \"$1\" > \"$d/detail\"; }",
            "now_ms() {",
            "  read -r up unused < /proc/uptime || return 1",
            "  case \"$up\" in ''|*[!0-9.]*) return 1;; esac",
            "  whole=${up%.*}; fraction=${up#*.}; fraction=$(printf '%.3s' \"${fraction}000\")",
            "  NOW=$((whole * 1000 + 1${fraction} - 1000))",
            "}",
            "release() {",
            "  owner=\"${d%/*}/active/owner\"",
            "  if [ -f \"$owner\" ] && [ \"$(cat \"$owner\")\" = \"${d##*/}\" ]; then",
            "    rm -f \"$owner\"; rmdir \"${d%/*}/active\" 2>/dev/null",
            "  fi",
            "  rm -f \"$d/keep.request\" \"$d/revert.request\" \"$d/go.request\" \"$d/readback\" \"$d/guard.sh\"",
            "}",
            "check_value() {",
            "  \"$timeout\" -s KILL 2 \"$wm\" \"$kind\" > \"$d/readback\" 2>&1 || return 1",
            "  grep -i -E 'error|exception|denied|failure' \"$d/readback\" >/dev/null && return 1",
            "  if [ \"$kind\" = size ]; then pattern='[1-9][0-9]*x[1-9][0-9]*'; else pattern='[1-9][0-9]*'; fi",
            "  [ \"$(grep -c -E \"^Physical $kind: $pattern$\" \"$d/readback\")\" = 1 ] || return 1",
            "  count=$(grep -c \"^Override $kind:\" \"$d/readback\")",
            "  if [ \"$1\" = reset ]; then [ \"$count\" = 0 ]; else",
            "    if [ \"$count\" = 1 ]; then grep -F -x \"Override $kind: $1\" \"$d/readback\" >/dev/null; else",
            "      [ \"$count\" = 0 ] && grep -F -x \"Physical $kind: $1\" \"$d/readback\" >/dev/null",
            "    fi",
            "  fi",
            "}",
            "primary_user() { [ \"$(\"$timeout\" -s KILL 2 \"$am\" get-current-user 2>/dev/null)\" = 0 ]; }",
            "rollback() {",
            "  state restoring || :",
            "  if ! primary_user; then detail '前台用户已切换，已阻止修改其他用户；回到主用户后请在记录中还原'; state failed; exit 0; fi",
            "  if \"$timeout\" -s KILL 3 \"$wm\" \"$kind\" \"$restore\" > \"$d/restore.log\" 2>&1 && check_value \"$restore\"; then",
            "    detail '已恢复修改前的覆盖值'; state restored && release",
            "  else",
            "    detail '系统拒绝或未确认自动还原；请检查显示设置后重试还原'; state failed",
            "  fi",
            "  exit 0",
            "}",
            "if [ \"${10}\" = restore ]; then rollback; fi",
            "# Refuse to apply unless the original value is still exactly the journalled value.",
            "if ! primary_user; then detail '当前不是主用户，未执行修改'; state restored && release; exit 0; fi",
            "if ! check_value \"$restore\"; then detail '原显示设置已变化，未执行修改'; state restored && release; exit 0; fi",
            "now_ms || { detail '无法读取单调时间，未修改'; state restored && release; exit 0; }",
            "armed_until=$((NOW + 2000)); state armed || exit 1",
            "while [ ! -f \"$d/go.request\" ]; do",
            "  now_ms || { state restored && release; exit 0; }",
            "  if [ -f \"$d/revert.request\" ] || [ \"$NOW\" -ge \"$armed_until\" ]; then detail '未取得修改许可，未修改'; state restored && release; exit 0; fi",
            "  sleep 0.05 || { state restored && release; exit 0; }",
            "done",
            "if [ -f \"$d/revert.request\" ]; then detail '预览已取消，未修改'; state restored && release; exit 0; fi",
            "now_ms || { state restored && release; exit 0; }",
            "deadline=$((NOW + duration))",
            "printf '%s\\n' \"$deadline\" > \"$d/deadline\" || exit 1",
            "state applying || exit 1",
            "# The deadline is armed before this first mutation; each wm command is bounded.",
            "if ! \"$timeout\" -s KILL 3 \"$wm\" \"$kind\" \"$value\" > \"$d/apply.log\" 2>&1; then detail '系统拒绝显示修改'; rollback; fi",
            "if ! check_value \"$value\"; then detail '修改未通过回读验证'; rollback; fi",
            "state waiting || rollback",
            "while :; do",
            "  now_ms || rollback",
            "  if [ \"$NOW\" -ge \"$deadline\" ] || [ -f \"$d/revert.request\" ]; then rollback; fi",
            "  if [ -f \"$d/keep.request\" ]; then",
            "    # A single detached process owns the decision; a late request cannot cancel rollback.",
            "    now_ms && [ \"$NOW\" -lt \"$deadline\" ] || rollback",
            "    detail '用户在期限内确认保留'; if state kept; then release; else rollback; fi; exit 0",
            "  fi",
            "  sleep 0.05 || rollback",
            "done", "");
    }
}
