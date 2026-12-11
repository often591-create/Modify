package com.often591.modify;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict, Android-independent parsing shared by UI and privileged display guard. */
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
        String physical = line(text, "Physical " + kind + ": ", true);
        if (!displayValue(kind, physical) || "reset".equals(physical))
            throw new IllegalArgumentException("系统没有提供有效的物理" + label(kind) + "，已禁止修改");
        String override = line(text, "Override " + kind + ": ", false);
        if (override == null) return "reset";
        if (!displayValue(kind, override) || "reset".equals(override))
            throw new IllegalArgumentException("无法确认原有" + label(kind) + "覆盖值，已禁止修改");
        return override;
    }

    static String physical(String kind, String text) {
        originalOverride(kind, text); // Also reject contradictory or malformed output.
        return line(text, "Physical " + kind + ": ", true);
    }

    private static String line(String text, String prefix, boolean required) {
        if (text == null || text.length() > 8192 || text.toLowerCase(Locale.ROOT)
                .matches("(?s).*(error|exception|denied|failure).*"))
            throw new IllegalArgumentException("读取屏幕参数失败");
        Pattern p = Pattern.compile("(?m)^" + Pattern.quote(prefix) + "([^\\r\\n]+)\\r?$");
        Matcher m = p.matcher(text);
        String found = null;
        while (m.find()) {
            if (found != null) throw new IllegalArgumentException("屏幕参数重复，无法安全还原");
            found = m.group(1).trim();
        }
        if (required && found == null) throw new IllegalArgumentException("机型未返回标准屏幕参数");
        if (text.contains(prefix.trim()) && found == null)
            throw new IllegalArgumentException("屏幕参数格式不受支持");
        return found;
    }

    static String newDisplayValue(String kind, String input, String physical) {
        String value = input == null ? "" : input.trim().toLowerCase(Locale.ROOT).replace('×', 'x');
        if (!displayValue(kind, value)) throw new IllegalArgumentException("请输入有效的" + label(kind));
        if ("reset".equals(value)) return value;
        if ("density".equals(kind)) {
            int n = Integer.parseInt(value);
            if (n < 120 || n > 1000) throw new IllegalArgumentException("DPI 需在 120～1000 之间");
        } else {
            String[] xy = value.split("x"), hw = physical.split("x");
            int w = Integer.parseInt(xy[0]), h = Integer.parseInt(xy[1]);
            if (w < 320 || h < 320 || w > 7680 || h > 7680
                    || w > 2L * Integer.parseInt(hw[0]) || h > 2L * Integer.parseInt(hw[1]))
                throw new IllegalArgumentException("宽高至少 320，且不超过物理尺寸的两倍（最大 7680）");
        }
        return value;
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

    static long deadline(String output) {
        try {
            String[] lines = output.split("\\n", 3);
            long n = lines.length > 1 ? Long.parseLong(lines[1].trim()) : 0;
            return Math.max(0, n);
        } catch (RuntimeException e) { return 0; }
    }

    static String label(String kind) { return "size".equals(kind) ? "分辨率" : "DPI"; }
}
