package com.often591.modify;

import java.util.TreeSet;

final class BluetoothAudioPolicy {
    // AudioDeviceInfo.TYPE_* values, including types introduced after API 26.
    static String profile(int type) {
        switch (type) {
            case 7: return "SCO";
            case 8: return "A2DP";
            case 23: return "ASHA";
            case 26: case 27: case 30: return "LE Audio";
            default: return null;
        }
    }

    static String values(int[] entries, String fallback, String suffix) {
        TreeSet<Integer> unique = new TreeSet<>();
        if (entries != null) for (int n : entries) if (n > 0) unique.add(n);
        if (unique.isEmpty()) return fallback;
        StringBuilder result = new StringBuilder();
        for (int n : unique) {
            if (result.length() > 0) result.append(", ");
            result.append(n);
        }
        return result.append(suffix).toString();
    }
}
