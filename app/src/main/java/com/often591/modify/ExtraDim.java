package com.often591.modify;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

/**
 * Android's built-in "extra dim" (dims below the lowest brightness). Switching it needs the
 * WRITE_SECURE_SETTINGS permission, which Shizuku grants once; after that the tile works by itself.
 */
final class ExtraDim {
    private ExtraDim() { }
    static final String PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String ACTIVE = "reduce_bright_colors_activated", LEVEL = "reduce_bright_colors_level";

    /** Extra dim exists from Android 12. */
    static boolean supported() { return Build.VERSION.SDK_INT >= 31; }

    static boolean permitted(Context c) {
        return c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean active(Context c) {
        try { return Settings.Secure.getInt(c.getContentResolver(), ACTIVE, 0) == 1; }
        catch (RuntimeException e) { return false; }
    }

    /** Strength 0..100 (higher is darker). */
    static int level(Context c) {
        try { return Math.max(0, Math.min(100, Settings.Secure.getInt(c.getContentResolver(), LEVEL, 50))); }
        catch (RuntimeException e) { return 50; }
    }

    static boolean setActive(Context c, boolean on) {
        if (!supported() || !permitted(c)) return false;
        try {
            Settings.Secure.putInt(c.getContentResolver(), ACTIVE, on ? 1 : 0);
            return active(c) == on;
        } catch (RuntimeException denied) { return false; }
    }

    static boolean setLevel(Context c, int level) {
        if (!supported() || !permitted(c)) return false;
        try {
            Settings.Secure.putInt(c.getContentResolver(), LEVEL, Math.max(0, Math.min(100, level)));
            return true;
        } catch (RuntimeException denied) { return false; }
    }
}
