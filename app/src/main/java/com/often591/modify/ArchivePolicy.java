package com.often591.modify;

import java.io.IOException;
import java.util.Locale;

final class ArchivePolicy {
    static final long MAX_SOURCE = 8L * 1024 * 1024 * 1024;
    static final long MAX_EXPANDED = 16L * 1024 * 1024 * 1024;
    static final long MAX_APK = 4L * 1024 * 1024 * 1024;
    static final int MAX_ENTRIES = 10000, MAX_APKS = 256, MAX_INPUTS = 64;
    static String safeName(String name) throws IOException {
        if (name == null || name.length() == 0 || name.length() > 4096 || name.startsWith("/")
                || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0 || name.indexOf('\0') >= 0
                || name.indexOf('\n') >= 0 || name.indexOf('\r') >= 0) throw new IOException("压缩包包含不安全的文件名");
        String normalized = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        for (String part : normalized.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IOException("压缩包路径越界或重复分隔符");
        return normalized;
    }
    /** macOS adds "__MACOSX/._name" copies of file attributes; they are not real packages. */
    static boolean macMetadata(String path) {
        return path.startsWith("__MACOSX/") || path.substring(path.lastIndexOf('/') + 1).startsWith("._");
    }
    static boolean container(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".apks") || n.endsWith(".xapk") || n.endsWith(".apkm")
                || n.endsWith(".rar") || n.endsWith(".7z") || n.endsWith(".tar") || n.endsWith(".gz")
                || n.endsWith(".tgz") || n.endsWith(".bz2") || n.endsWith(".tbz2") || n.endsWith(".xz")
                || n.endsWith(".txz") || n.endsWith(".zst") || n.endsWith(".tzst") || n.endsWith(".lz4") || n.endsWith(".aab");
    }
    static String obbPackage(String name) throws IOException {
        String base = name.substring(name.lastIndexOf('/') + 1);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:main|patch)\\.[0-9]{1,12}\\.([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)\\.obb").matcher(base);
        if (!m.matches() || !UndoPolicy.packageName(m.group(1))) throw new IOException("无法安全识别 OBB 归属：" + base);
        return m.group(1);
    }
    static void sizes(long compressed, long size, long used) throws IOException {
        if (compressed < 0 || size < 0 || size > MAX_SOURCE || used > MAX_EXPANDED - size) throw new IOException("压缩包内容过大或大小无效");
        if (size > 16L * 1024 * 1024 && compressed > 0 && size / compressed > 1000) throw new IOException("压缩比异常，已阻止解压");
    }
}
