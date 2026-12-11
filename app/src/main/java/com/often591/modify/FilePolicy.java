package com.often591.modify;

/** Shared lexical boundary for the UI, durable undo records, and privileged file service. */
final class FilePolicy {
    static final String DATA = "/storage/emulated/0/Android/data";
    static final String OBB = "/storage/emulated/0/Android/obb";
    private FilePolicy() {}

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

    static boolean nested(String parent, String child) {
        return child != null && parent != null && (child.equals(parent) || child.startsWith(parent + "/"));
    }
}
