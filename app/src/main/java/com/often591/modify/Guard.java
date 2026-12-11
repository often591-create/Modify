package com.often591.modify;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** 不允许停用或卸载的关键组件。 */
final class Guard {
    private static final Set<String> FIXED = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.settings", "com.android.phone",
            "com.android.shell", "com.android.packageinstaller",
            "com.google.android.packageinstaller", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "moe.shizuku.privileged.api"));

    static boolean isProtected(Context c, String pkg) {
        if (FIXED.contains(pkg) || pkg.equals(c.getPackageName())
                || pkg.startsWith("com.android.providers.")) return true;
        ResolveInfo home = c.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        if (home != null && pkg.equals(home.activityInfo.packageName)) return true;
        String ime = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        return ime != null && ime.startsWith(pkg + "/");
    }
}
