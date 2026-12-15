package com.often591.modify;

import android.content.Context;

/** String lookup that works from any code path (static helpers, adapters, services). */
final class S {
    private static volatile Context app;
    private S() { }
    static void init(Context context) { app = context.getApplicationContext() != null ? context.getApplicationContext() : context; }
    static String get(int id, Object... args) {
        Context c = app;
        if (c == null) return "";
        return args.length == 0 ? c.getString(id) : c.getString(id, args);
    }
}
