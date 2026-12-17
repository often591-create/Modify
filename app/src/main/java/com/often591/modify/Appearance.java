package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/** User-selected look: follow system, light or dark. */
public final class Appearance {
    static final int SYSTEM = 0, LIGHT = 1, DARK = 2;
    private static final String FILE = "home", KEY = "appearance";
    private Appearance() { }

    static int get(Context c) {
        int v = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY, SYSTEM);
        return v >= SYSTEM && v <= DARK ? v : SYSTEM;
    }

    static void set(Context c, int mode) {
        SharedPreferences.Editor e = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit();
        e.putInt(KEY, mode).apply();
    }

    /** Wraps an activity base context so resources (and the night theme) follow the chosen look. */
    public static Context wrap(Context base) {
        int mode = get(base);
        if (mode == SYSTEM) return base;
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (mode == LIGHT ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        return base.createConfigurationContext(cfg);
    }
}
