package com.often591.modify;

/** Shared lexical boundary for the UI, durable undo records, and privileged file service. */
final class FilePolicy {
    static final String DATA = "/storage/emulated/0/Android/data";
    static final String OBB = "/storage/emulated/0/Android/obb";
    private FilePolicy() {}

    /** Native file errors end with " (errno N)"; ENOENT is 2 on every Android ABI. */
    static boolean notFoundMessage(String message) {
        return message != null && message.endsWith(" (errno 2)");
    }

    static boolean validName(String name) {
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")
                || name.length() > 255 || name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 255)
            return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c < 32 || c == 127) return false;
        }
        return true;
    }

    static boolean allowed(String path, boolean allowRoot) {
        if (path == null || path.length() > 2048) return false;
        String root = root(path);
        if (root == null) return false;
        if (path.equals(root)) return allowRoot;
        String tail = path.substring(root.length() + 1);
        for (String part : tail.split("/", -1)) if (!validName(part)) return false;
        return true;
    }

    static String root(String path) {
        if (path == null) return null;
        if (path.equals(DATA) || path.startsWith(DATA + "/")) return DATA;
        if (path.equals(OBB) || path.startsWith(OBB + "/")) return OBB;
        return null;
    }

    static String parent(String path) {
        if (!allowed(path, false)) return null;
        return path.substring(0, path.lastIndexOf('/'));
    }

    static String name(String path) {
        if (!allowed(path, false)) return null;
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static String child(String directory, String name) {
        if (!allowed(directory, true) || !validName(name)) return null;
        String result = directory + "/" + name;
        return allowed(result, false) ? result : null;
    }

    static boolean validRename(String source, String destination) {
        return allowed(source, false) && allowed(destination, false)
                && !source.equals(destination) && parent(source).equals(parent(destination));
    }

    static boolean validObbTarget(String path) {
        if (!allowed(path, false) || !OBB.equals(root(path))) return false;
        String tail = path.substring(OBB.length() + 1);
        String[] parts = tail.split("/", -1);
        if (parts.length != 2 || parts[0].length() > 255
                || !parts[0].matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")) return false;
        return parts[1].matches("(?:main|patch)\\.[0-9]{1,20}\\."
                + java.util.regex.Pattern.quote(parts[0]) + "\\.obb");
    }

    // Recycle bin: <root>/<package>/.modify-recycle/<id>/<original name>. A rename
    // inside the same package directory never crosses storage or quota projects.
    static final String RECYCLE = ".modify-recycle";
    private static final java.util.regex.Pattern RECYCLE_ID = java.util.regex.Pattern.compile("[0-9]{8}-[0-9]{6}-[0-9a-f]{6}");

    private static String[] tail(String path) {
        if (!allowed(path, false)) return null;
        return path.substring(root(path).length() + 1).split("/", -1);
    }
    /** The top-level package directory that owns a path, e.g. Android/data/com.example. */
    static String packageDir(String path) {
        String[] parts = tail(path);
        return parts == null ? null : root(path) + "/" + parts[0];
    }
    static boolean inRecycle(String path) {
        String[] parts = tail(path);
        return parts != null && parts.length >= 2 && RECYCLE.equals(parts[1]);
    }
    static boolean validRecycleId(String id) { return id != null && RECYCLE_ID.matcher(id).matches(); }
    /** True only for a recycled entry itself: root/package/.modify-recycle/id/name. */
    static boolean recycleItem(String path) {
        String[] parts = tail(path);
        return parts != null && parts.length == 4 && RECYCLE.equals(parts[1]) && validRecycleId(parts[2]);
    }
    /** The per-deletion container: root/package/.modify-recycle/id. */
    static boolean recycleSlot(String path) {
        String[] parts = tail(path);
        return parts != null && parts.length == 3 && RECYCLE.equals(parts[1]) && validRecycleId(parts[2]);
    }
    /** Items below a package directory can be recycled; the package directory itself cannot. */
    static boolean recyclable(String source) {
        String[] parts = tail(source);
        return parts != null && parts.length >= 2 && !inRecycle(source);
    }
    static String recycleTarget(String source, String id) {
        if (!recyclable(source) || !validRecycleId(id)) return null;
        String target = packageDir(source) + "/" + RECYCLE + "/" + id + "/" + name(source);
        return allowed(target, false) ? target : null;
    }
    static String recycleIdOf(String item) { return recycleItem(item) ? tail(item)[2] : null; }
    /** A move into the bin stays inside the source's package directory; the slot may keep an earlier name. */
    static boolean validRecycle(String source, String item) {
        return recycleItem(item) && recyclable(source) && packageDir(source).equals(packageDir(item));
    }
    /** Shapes of journaled file inverses: same-directory rename, or a move into / out of the bin. */
    static boolean validFileUndo(String operation, String from, String to) {
        if ("rename".equals(operation)) return validRename(from, to);
        if ("restore".equals(operation)) return validRestore(from, to);
        if ("recycle".equals(operation)) return validRecycle(from, to);
        return false;
    }
    /** A restore stays in the same package directory and never lands inside the bin. */
    static boolean validRestore(String item, String destination) {
        return recycleItem(item) && recyclable(destination) && packageDir(item).equals(packageDir(destination));
    }

    static boolean nested(String parent, String child) {
        return child != null && parent != null && (child.equals(parent) || child.startsWith(parent + "/"));
    }
}
