package com.often591.modify;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Protection is re-evaluated immediately before every mutation and undo. */
final class Guard {
    private static final Set<String> FIXED = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui", "com.android.settings", "com.android.phone",
            "com.android.shell", "com.android.packageinstaller", "com.android.permissioncontroller",
            "com.google.android.packageinstaller", "com.google.android.permissioncontroller",
            "com.android.networkstack", "com.google.android.networkstack",
            "com.android.networkstack.tethering", "com.google.android.networkstack.tethering",
            "com.android.server.telecom", "com.android.keychain", "com.android.incallui",
            "com.android.bluetooth", "com.android.nfc", "com.android.se", "com.android.vpndialogs",
            "com.android.settings.intelligence", "com.android.managedprovisioning",
            "com.android.emergency", "com.google.android.apps.safetyhub",
            "com.miui.securitycenter", "com.miui.securitycore", "com.miui.home", "com.miui.packageinstaller",
            "com.vivo.permissionmanager", "com.vivo.launcher", "com.vivo.abe", "com.iqoo.secure",
            "com.oppo.launcher", "com.oplus.launcher", "com.oplus.securitypermission", "com.oplus.safecenter",
            "com.coloros.safecenter", "com.coloros.securitypermission", "moe.shizuku.privileged.api"));

    static boolean validPackage(String pkg) {
        return pkg != null && pkg.length() <= 255 && pkg.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*");
    }
    private static boolean fixed(Context context, String pkg) {
        return !validPackage(pkg) || FIXED.contains(pkg) || pkg.equals(context.getPackageName())
                || pkg.startsWith("com.android.providers.") || pkg.startsWith("com.google.android.providers.");
    }
    static boolean isFileScopeProtected(Context context, String pkg) {
        if (context == null || fixed(context, pkg)) return true;
        try { context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES); }
        catch (PackageManager.NameNotFoundException missing) { return false; }
        catch (RuntimeException failure) { return true; }
        return isProtected(context, pkg);
    }
    private static boolean componentMatches(Set<String> packages, String component) {
        if (component == null) return false;
        ComponentName name = ComponentName.unflattenFromString(component);
        return name != null && packages.contains(name.getPackageName());
    }
    static boolean isProtected(Context c, String pkg) {
        if (c == null || fixed(c, pkg)) return true;
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo app = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            // Shared system UIDs and persistent processes are not safe removal targets.
            if (app.uid < 0 || app.uid % 100000 < 10000 || (app.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) return true;
            Set<String> packages = new HashSet<>(); packages.add(pkg);
            String[] shared = pm.getPackagesForUid(app.uid);
            if (shared != null) for (String peer : shared) {
                if (fixed(c, peer)) return true;
                packages.add(peer);
            }
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> homes = pm.queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (homes == null) return true;
            for (ResolveInfo homeInfo : homes)
                if (homeInfo.activityInfo != null && packages.contains(homeInfo.activityInfo.packageName)) return true;
            String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (componentMatches(packages, ime)) return true;
            for (String key : new String[]{Settings.Secure.ENABLED_INPUT_METHODS, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES}) {
                String enabled = Settings.Secure.getString(c.getContentResolver(), key);
                if (enabled != null) for (String component : enabled.split(":")) {
                    // Enabled IMEs can carry an appended subtype list separated by semicolons.
                    int end = component.indexOf(';');
                    if (componentMatches(packages, end < 0 ? component : component.substring(0, end))) return true;
                }
            }
            String assistant = Settings.Secure.getString(c.getContentResolver(), "assistant");
            if (componentMatches(packages, assistant)) return true;
            DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
            if (dpm == null) return true;
            List<ComponentName> admins = dpm.getActiveAdmins();
            if (admins != null) for (ComponentName admin : admins)
                if (admin != null && packages.contains(admin.getPackageName())) return true;
            TelecomManager telecom = c.getSystemService(TelecomManager.class);
            if (telecom != null && packages.contains(telecom.getDefaultDialerPackage())) return true;
            return packages.contains(Telephony.Sms.getDefaultSmsPackage(c));
        } catch (Exception e) { return true; }
    }
}
