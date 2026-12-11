package com.often591.modify;

import java.util.Arrays;

/** The on-disk journal is data, never an arbitrary command execution interface. */
final class UndoPolicy {
    private UndoPolicy() {}

    static boolean packageName(String s) {
        return s != null && s.length() <= 255 && s.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*");
    }

    static boolean filePath(String s) {
        return FilePolicy.allowed(s, false);
    }

    static boolean scope(String s) {
        return packageName(s) || "@system:animation".equals(s) || "@system:display".equals(s)
                || "@system:refresh".equals(s) || "@tool:input".equals(s) || "@tool:capture".equals(s)
                || (s != null && s.startsWith("@file:") && filePath(s.substring(6)));
    }

    static String[] normalize(String scope, String[] a) {
        if (!scope(scope) || a == null || a.length < 3 || a.length > 10) return null;
        for (String part : a) if (part == null || part.length() > 4096 || part.indexOf('\0') >= 0) return null;
        if (scope.startsWith("@system:")) return system(scope, a) ? a.clone() : null;
        if (scope.startsWith("@file:")) {
            return a.length == 4 && a[0].equals("modify-file") && a[1].equals("rename")
                    && FilePolicy.validRename(a[2], a[3]) && scope.substring(6).equals(a[3])
                    ? a.clone() : null;
        }
        if (!packageName(scope)) return null;
        if (a[0].equals("pm") && Arrays.asList("enable", "disable", "disable-user", "disable-until-used", "default-state").contains(a[1])) {
            if ((a.length == 3 && scope.equals(a[2])) || (a.length == 5 && user(a, 2) && scope.equals(a[4])))
                return new String[]{"pm", a[1], "--user", "0", scope};
        }
        if (a[0].equals("cmd") && a[1].equals("package") && a[2].equals("install-existing")) {
            if ((a.length == 4 && scope.equals(a[3])) || (a.length == 6 && user(a, 3) && scope.equals(a[5])))
                return new String[]{"cmd", "package", "install-existing", "--user", "0", scope};
        }
        if (a[0].equals("pm") && Arrays.asList("grant", "revoke").contains(a[1]) && a.length == 6
                && user(a, 2) && scope.equals(a[4]) && packageName(a[5]) && a[5].contains(".")) return a.clone();
        if (a.length == 6 && a[0].equals("pm") && a[1].equals("uninstall") && a[2].equals("-k")
                && user(a, 3) && scope.equals(a[5])) return a.clone();
        if (a[0].equals("cmd") && a[1].equals("appops") && a[2].equals("set")) {
            int i = a.length == 6 ? 3 : a.length == 8 && user(a, 3) ? 5 : -1;
            if (i >= 0 && scope.equals(a[i]) && a[i+1].equals("RUN_ANY_IN_BACKGROUND")
                    && Arrays.asList("allow", "ignore", "deny", "default", "foreground").contains(a[i+2]))
                return new String[]{"cmd", "appops", "set", "--user", "0", scope, a[i+1], a[i+2]};
        }
        return null;
    }

    private static boolean user(String[] a, int i) { return a[i].equals("--user") && a[i+1].equals("0"); }

    private static boolean system(String scope, String[] a) {
        if (scope.equals("@system:display")) {
            return a.length == 3 && a[0].equals("wm") && TuningValues.displayValue(a[1], a[2]);
        }
        if (a.length != 6 && a.length != 7) return false;
        if (!a[0].equals("settings") || !user(a, 1)) return false;
        boolean delete = a.length == 6 && a[3].equals("delete");
        boolean put = a.length == 7 && a[3].equals("put") && finiteNumber(a[6]);
        if (!delete && !put) return false;
        if (scope.equals("@system:animation")) return a[4].equals("global")
                && Arrays.asList("window_animation_scale", "transition_animation_scale", "animator_duration_scale").contains(a[5]);
        return scope.equals("@system:refresh") && a[4].equals("system")
                && Arrays.asList("min_refresh_rate", "peak_refresh_rate").contains(a[5]);
    }

    private static boolean finiteNumber(String s) {
        try { return TuningValues.numericSetting(s) != null; }
        catch (IllegalArgumentException e) { return false; }
    }
}
