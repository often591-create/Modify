package com.often591.modify;

/** Input rules for the Wi-Fi ADB connection. Only private IPv4 literals are accepted, never DNS names. */
final class AdbHostPolicy {
    static final int DEFAULT_PORT = 5555;

    /** Parses strict dotted-decimal IPv4 ("192.168.1.5"); returns null for anything else. */
    static int[] parseIpv4(String text) {
        if (text == null) return null;
        String[] parts = text.trim().split("\\.", -1);
        if (parts.length != 4) return null;
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.isEmpty() || p.length() > 3) return null;
            for (int k = 0; k < p.length(); k++) if (p.charAt(k) < '0' || p.charAt(k) > '9') return null;
            if (p.length() > 1 && p.charAt(0) == '0') return null;
            int v = Integer.parseInt(p);
            if (v > 255) return null;
            out[i] = v;
        }
        return out;
    }

    /** 10/8, 172.16/12, 192.168/16 and link-local 169.254/16 only. */
    static boolean isPrivate(String host) {
        int[] a = parseIpv4(host);
        if (a == null) return false;
        if (a[0] == 10) return true;
        if (a[0] == 172 && a[1] >= 16 && a[1] <= 31) return true;
        if (a[0] == 192 && a[1] == 168) return true;
        return a[0] == 169 && a[1] == 254;
    }

    /** Returns the port, or -1 if the text is not an integer in 1024..65535 (blank = default). */
    static int port(String text) {
        if (text == null || text.trim().isEmpty()) return DEFAULT_PORT;
        String t = text.trim();
        if (t.length() > 5) return -1;
        for (int i = 0; i < t.length(); i++) if (t.charAt(i) < '0' || t.charAt(i) > '9') return -1;
        int v = Integer.parseInt(t);
        return v >= 1024 && v <= 65535 ? v : -1;
    }
}
