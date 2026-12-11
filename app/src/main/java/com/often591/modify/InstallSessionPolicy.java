package com.often591.modify;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class InstallSessionPolicy {
    static int sessionId(String wire) {
        if (wire == null || !wire.startsWith("0\n")) return -1;
        Matcher m = Pattern.compile("(?m)^Success: created install session \\[([0-9]{1,10})\\]\\s*$").matcher(wire.substring(2));
        if (!m.find()) return -1;
        String value = m.group(1);
        if (m.find() || wire.toLowerCase(java.util.Locale.ROOT).contains("failure") || wire.contains("Error:")) return -1;
        try { return Integer.parseInt(value); } catch (NumberFormatException e) { return -1; }
    }
    static boolean entryName(String name) { return name != null && name.matches("part[0-9]{1,3}\\.apk"); }
}
