package com.often591.modify;

import android.content.Context;
import android.content.res.Resources;

/** String lookup that works from any code path (static helpers, adapters, services). */
final class S {
    private static volatile Resources strings;
    private S() { }
    static void init(Context context) {
        Context app=context.getApplicationContext();
        strings=(app==null?context:app).getResources();
    }
    static String get(int id, Object... args) {
        Resources c = strings;
        if (c == null) return "";
        return args.length == 0 ? c.getString(id) : c.getString(id, args);
    }
}
