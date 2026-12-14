package com.often591.modify;

/**
 * Strict parsing retained for legacy optimization records and display rollback.
 * New optimization settings are no longer exposed or created.
 */
final class TuningValues {
    private TuningValues() {}

    static boolean token(String token) {
        return token != null && token.matches("[0-9a-f]{32}");
    }

    static boolean displayValue(String kind, String value) {
        if (value == null) return false;
        if (!"size".equals(kind) && !"density".equals(kind)) return false;
        if ("reset".equals(value)) return true;
        try {
            if ("size".equals(kind) && value.matches("[1-9][0-9]{0,4}x[1-9][0-9]{0,4}")) {
                String[] xy = value.split("x");
                return Integer.parseInt(xy[0]) <= 32768 && Integer.parseInt(xy[1]) <= 32768;
            }
            return "density".equals(kind) && value.matches("[1-9][0-9]{1,4}")
                    && Integer.parseInt(value) >= 72 && Integer.parseInt(value) <= 10000;
        } catch (NumberFormatException e) { return false; }
    }

    static String originalOverride(String kind, String text) {
        if (!"size".equals(kind) && !"density".equals(kind))
            throw new IllegalArgumentException("未知屏幕参数");
        String[] values = displaySnapshot(kind, text);
        return values[1] == null ? "reset" : values[1];
    }

    static String physical(String kind, String text) {
        if (!"size".equals(kind) && !"density".equals(kind))
            throw new IllegalArgumentException("未知屏幕参数");
        return displaySnapshot(kind, text)[0];
    }

    /** Only the standard single-display wm snapshot can establish that an override is absent. */
    private static String[] displaySnapshot(String kind, String text) {
        if (text == null || text.length() > 8192)
            throw new IllegalArgumentException("读取屏幕参数失败");
        String[] values = new String[2];
        String physicalPrefix = "Physical " + kind + ": ";
        String overridePrefix = "Override " + kind + ": ";
        for (String row : text.split("\\r\\n|\\r|\\n", -1)) {
            if (row.matches("[ \t]*")) continue;
            int index;
            String value;
            if (row.startsWith(physicalPrefix)) {
                index = 0; value = row.substring(physicalPrefix.length());
            } else if (row.startsWith(overridePrefix)) {
                index = 1; value = row.substring(overridePrefix.length());
            } else throw new IllegalArgumentException("屏幕参数格式不受支持");
            // Trim only ordinary horizontal whitespace, never control characters.
            value = value.replaceAll("^[ \t]+|[ \t]+$", "");
            if (values[index] != null || !displayValue(kind, value) || "reset".equals(value))
                throw new IllegalArgumentException("屏幕参数重复或无效，无法安全还原");
            values[index] = value;
        }
        if (values[0] == null)
            throw new IllegalArgumentException("系统没有提供有效的物理" + label(kind) + "，已禁止修改");
        return values;
    }

    static String numericSetting(String value) {
        if ("null".equals(value)) return null;
        if (value == null || value.length() > 40 || !value.matches("[+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?"))
            throw new IllegalArgumentException("原设置不是可安全还原的数值");
        double number = Double.parseDouble(value);
        if (Double.isNaN(number) || Double.isInfinite(number) || number < 0 || number > 10000)
            throw new IllegalArgumentException("原设置超出可还原范围");
        return value;
    }

    static String state(String output) {
        if (output == null) return "unknown";
        String first = output.split("\\n", 2)[0].trim();
        switch (first) {
            case "preparing": case "armed": case "applying": case "waiting": case "restoring":
            case "kept": case "restored": case "failed": return first;
            default: return "unknown";
        }
    }

    static String label(String kind) { return "size".equals(kind) ? "分辨率" : "DPI"; }
}
