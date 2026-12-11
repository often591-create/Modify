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
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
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
        return protectionReason(c, pkg) != null;
    }
    /** Null means verified as an ordinary app; a reason distinguishes protection from an unavailable check. */
    static String protectionReason(Context c, String pkg) {
        if (c == null) return "无法核实应用上下文，已阻止修改";
        if (!validPackage(pkg)) return "包名无效，已阻止修改";
        if (fixed(c, pkg)) return "关键组件受到保护：系统基础组件、Modify 或 Shizuku";
        String checking = "应用信息";
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo app = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            // Shared system UIDs and persistent processes are not safe removal targets.
            if (app.uid < 0 || app.uid % 100000 < 10000 || (app.flags & ApplicationInfo.FLAG_PERSISTENT) != 0)
                return "关键组件受到保护：系统 UID 或常驻进程";
            Set<String> packages = new HashSet<>(); packages.add(pkg);
            checking = "共享 UID 应用";
            String[] shared = pm.getPackagesForUid(app.uid);
            if (shared != null) for (String peer : shared) {
                if (fixed(c, peer)) return "关键组件受到保护：与系统基础组件共享 UID";
                packages.add(peer);
            }
            checking = "桌面组件";
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> homes = pm.queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (homes == null) return "无法核实桌面组件，已阻止修改";
            for (ResolveInfo homeInfo : homes)
                if (homeInfo.activityInfo != null && packages.contains(homeInfo.activityInfo.packageName))
                    return "关键组件受到保护：桌面启动器";
            checking = "当前输入法";
            String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (componentMatches(packages, ime)) return "关键组件受到保护：当前输入法";
            checking = "已启用的输入法";
            // ENABLED_INPUT_METHODS is unreadable for targetSdk >= 34. The
            // public service API is available on every supported Android version.
            InputMethodManager input = c.getSystemService(InputMethodManager.class);
            if (input == null) return "无法核实已启用的输入法：系统服务不可用，已阻止修改";
            List<InputMethodInfo> enabledInput = input.getEnabledInputMethodList();
            if (enabledInput == null) return "无法核实已启用的输入法：系统没有返回列表，已阻止修改";
            for (InputMethodInfo info : enabledInput) {
                if (info == null || !validPackage(info.getPackageName())) return "无法核实已启用的输入法：列表无效，已阻止修改";
                if (packages.contains(info.getPackageName())) return "关键组件受到保护：已启用的输入法";
            }
            checking = "已启用的无障碍服务";
            String enabled = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled != null) for (String component : enabled.split(":"))
                if (componentMatches(packages, component)) return "关键组件受到保护：已启用的无障碍服务";
            checking = "默认助理";
            String assistant = Settings.Secure.getString(c.getContentResolver(), "assistant");
            if (componentMatches(packages, assistant)) return "关键组件受到保护：默认助理";
            checking = "设备管理员";
            DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
            if (dpm == null) return "无法核实设备管理员：系统服务不可用，已阻止修改";
            List<ComponentName> admins = dpm.getActiveAdmins();
            if (admins != null) for (ComponentName admin : admins)
                if (admin != null && packages.contains(admin.getPackageName())) return "关键组件受到保护：设备管理员";
            checking = "默认电话应用";
            TelecomManager telecom = c.getSystemService(TelecomManager.class);
            if (telecom != null && packages.contains(telecom.getDefaultDialerPackage())) return "关键组件受到保护：默认电话应用";
            checking = "默认短信应用";
            return packages.contains(Telephony.Sms.getDefaultSmsPackage(c)) ? "关键组件受到保护：默认短信应用" : null;
        } catch (Exception e) {
            String detail = e.getMessage();
            if (detail != null && detail.length() > 200) detail = detail.substring(0, 200);
            return "无法核实" + checking + "，已阻止修改：" + e.getClass().getSimpleName()
                    + (detail == null ? "" : "（" + detail + "）");
        }
    }
}
