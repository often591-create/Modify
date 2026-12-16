package com.often591.modify;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parsers used before app mutations. Unknown OEM output fails closed. */
final class AppCommandPolicy {
    private AppCommandPolicy() {}

    /**
     * Android lets the ADB shell switch a whole package only among DEFAULT(0), ENABLED(1) and
     * DISABLED_USER(3); DISABLED(2) and DISABLED_UNTIL_USED(4) throw "Shell cannot change component
     * state". Root may change any state. Values are PackageManager.COMPONENT_ENABLED_STATE_*.
     */
    static boolean canSwitchEnabledState(boolean root, int from, int to) {
        if (root) return true;
        return shellSwitchable(from) && shellSwitchable(to);
    }
    private static boolean shellSwitchable(int state) { return state == 0 || state == 1 || state == 3; }

    static String backgroundMode(String output) {
        return operationMode(output,"RUN_ANY_IN_BACKGROUND");
    }
    static String operationMode(String output,String operation) {
        boolean background="RUN_ANY_IN_BACKGROUND".equals(operation);
        if(!background&&!"PLAY_AUDIO".equals(operation)&&!"VIBRATE".equals(operation))
            throw new IllegalArgumentException("Unrecognized AppOp");
        if (output == null) throw new IllegalArgumentException("系统没有返回后台模式");
        if (!BoundedCommandOutput.isComplete(output))
            throw new IllegalArgumentException("后台模式输出不完整，已阻止改动");
        String text = output.trim();
        // Android 9+ adds a second line naming the op's default when the app was never changed.
        // That named mode is what the app runs with, so it is also what an undo must set back.
        Matcher unset = Pattern.compile("No operations\\.?(?:\\s*\\n\\s*Default mode:\\s*(allow|ignore|deny|default|foreground))?")
                .matcher(text);
        if(unset.matches()){
            if(!background&&unset.group(1)==null)throw new IllegalArgumentException("Unknown default AppOp");
            return unset.group(1)==null?"default":unset.group(1);
        }
        Matcher matcher = Pattern.compile("(?m)^[ \\t]*"+Pattern.quote(operation)+":[ \\t]*(allow|ignore|deny|default|foreground)(?:[ \\t]*;[^\\r\\n]*|[ \\t]*)$")
                .matcher(text);
        // Count every declaration, including unknown values and UID-level overrides.
        // Never accept a valid-looking line when the remaining response contradicts it.
        int declarations = 0;
        for (String line : text.split("\\r\\n|\\r|\\n")) {
            String lower = line.trim().toLowerCase(Locale.ROOT);
            if(!background&&!lower.isEmpty()&&!lower.startsWith(operation.toLowerCase(Locale.ROOT)+":"))
                throw new IllegalArgumentException("Ambiguous AppOp");
            if (lower.startsWith("no operations") || lower.startsWith("default mode:")
                    || lower.startsWith("failure") || lower.startsWith("failed")
                    || lower.startsWith("error:") || lower.startsWith("exception")
                    || lower.contains("securityexception") || lower.startsWith("permission denial"))
                throw new IllegalArgumentException("后台模式输出包含冲突或错误，已阻止改动");
            String op = operation.toLowerCase(Locale.ROOT);
            for (int at = lower.indexOf(op); at >= 0; at = lower.indexOf(op, at + op.length()))
                declarations++;
        }
        String mode = null;
        while (matcher.find()) {
            if (mode != null) throw new IllegalArgumentException("系统返回了多个后台模式，已阻止改动");
            mode = matcher.group(1);
        }
        if (mode == null || declarations != 1)
            throw new IllegalArgumentException("无法唯一识别原始后台模式，已阻止改动");
        return mode;
    }

    static boolean supportsCacheOnly(String help) {
        if (!BoundedCommandOutput.isComplete(help)) return false;
        return Pattern.compile("(?m)^[ \\t]*clear[ \\t]+[^\\r\\n]*\\[--cache-only\\][^\\r\\n]*PACKAGE[ \\t]*$")
                .matcher(help).find();
    }

    static boolean success(String output) {
        if (!BoundedCommandOutput.isComplete(output)) return false;
        String text = output.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("failure") || lower.contains("failed") || lower.contains("error:")
                || lower.contains("exception") || lower.contains("permission denial")) return false;
        return Pattern.compile("(?m)^Success(?:\\s*|:.*)$").matcher(text).find();
    }

    static boolean validPermission(String name) {
        return name != null && name.length() <= 255
                && name.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    }

    static String permissionFailure(String output) {
        String text = output == null ? "" : output;
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("not a changeable permission type") || lower.contains("not a runtime permission"))
            return "此权限属于普通、签名或系统权限，ADB 无法当作运行时权限授予。\n" + text;
        if (lower.contains("fixed") || lower.contains("policy"))
            return "权限被系统或设备管理策略固定，Modify 不会绕过该限制。\n" + text;
        if (lower.contains("restricted") || lower.contains("not whitelisted") || lower.contains("allowlist"))
            return "这是受限制的权限，安装来源或系统策略未允许授予。\n" + text;
        if (lower.contains("not requested"))
            return "该应用没有在安装包中声明这个权限，不能强行授予。\n" + text;
        if (lower.contains("securityexception") || lower.contains("permission denial") || lower.contains("not allowed"))
            return "当前系统拒绝了 ADB 权限操作，可能由厂商安全设置或设备策略限制。\n" + text;
        return text.isEmpty() ? "系统未确认权限操作完成，请刷新核对。" : text;
    }
}
