package com.often591.modify;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Fail closed for known critical packages, home, IME, admin, phone and SMS roles. */
final class Guard {
    private static final Set<String> FIXED = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.settings", "com.android.phone",
            "com.android.shell", "com.android.packageinstaller", "com.android.permissioncontroller",
            "com.google.android.packageinstaller", "com.google.android.permissioncontroller",
            "com.android.networkstack", "com.google.android.networkstack",
            "com.android.networkstack.tethering", "com.google.android.networkstack.tethering",
            "com.android.server.telecom", "com.android.keychain", "com.android.incallui",
            "com.android.bluetooth", "com.android.nfc", "com.android.se",
            "com.miui.securitycenter", "com.miui.home", "com.miui.packageinstaller",
            "com.vivo.permissionmanager", "com.vivo.launcher", "com.vivo.abe",
            "com.oppo.launcher", "com.oplus.securitypermission", "com.coloros.safecenter",
            "com.coloros.securitypermission", "moe.shizuku.privileged.api"));

    static boolean validPackage(String pkg) {
        return pkg != null && pkg.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*");
    }

    static boolean isProtected(Context c, String pkg) {
        if (!validPackage(pkg) || FIXED.contains(pkg) || pkg.equals(c.getPackageName()) ||
                pkg.startsWith("com.android.providers.") || pkg.startsWith("com.google.android.providers."))
            return true;
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(home, 0))
                if (r.activityInfo != null && pkg.equals(r.activityInfo.packageName)) return true;
            String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.startsWith(pkg + "/")) return true;
            String imes = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS);
            if (imes != null) for (String item : imes.split(":"))
                if (item.startsWith(pkg + "/")) return true;
            DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
            if (dpm != null) {
                List<ComponentName> admins = dpm.getActiveAdmins();
                if (admins != null) for (ComponentName admin : admins)
                    if (pkg.equals(admin.getPackageName())) return true;
            }
            TelecomManager telecom = c.getSystemService(TelecomManager.class);
            return (telecom != null && pkg.equals(telecom.getDefaultDialerPackage())) ||
                    pkg.equals(Telephony.Sms.getDefaultSmsPackage(c));
        } catch (RuntimeException e) { return true; }
    }
}
