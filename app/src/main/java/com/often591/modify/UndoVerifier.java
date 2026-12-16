package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Looper;
import java.util.Arrays;

/** Executes one already-journalled inverse and verifies its resulting state off the UI thread. */
final class UndoVerifier {
    private UndoVerifier() {}

    static Shell.Result run(Context context, String[] command) {
        if (Looper.myLooper() == Looper.getMainLooper()) return fail("禁止在主线程还原或核对状态");
        if (context == null || !ChangeLog.primaryUser()) return fail("当前用户不支持还原");
        if (!Shell.ready()) return fail("Shizuku 未连接或授权已失效");
        try {
            Context app = context.getApplicationContext();
            if (app == null) app = context;
            String scope = scope(command);
            String[] cmd = scope == null ? null : UndoPolicy.normalize(scope, command);
            if (cmd == null) return fail("还原指令形状或范围无效，未执行");
            PackageManager pm = app.getPackageManager();
            if (UndoPolicy.packageName(scope) && Guard.isProtected(app, scope))
                return fail("目标已成为关键组件，禁止还原改动");
            if (cmd[0].equals("modify-file")) {
                // RemoteFiles validates real paths, excludes symlinks/overwrites, and
                // checks the resulting rename before reporting success.
                return Shell.fileOperationNow(cmd[1], cmd[2], cmd[3]);
            }
            if (cmd[0].equals("wm")) requireForegroundPrimary();
            if (permission(cmd)) requireRuntimePermission(pm, cmd[4], cmd[5]);
            if (systemInstall(cmd) || systemRemove(cmd)) requireSystem(pm, scope);

            Shell.Result result = Shell.runNow(cmd);
            if (!result.ok) return alreadyOriginal(pm, cmd)
                    ? success("系统拒绝了还原指令，但 " + scope + " 目前仍是改动前的状态，无需还原") : result;
            if (cmd[0].equals("pm") && enabledState(cmd[1]) >= 0) {
                int expected = enabledState(cmd[1]);
                int actual = pm.getApplicationEnabledSetting(cmd[4]);
                if (actual != expected) return mismatch("启用状态", Integer.toString(expected), Integer.toString(actual));
                return success("已核对 " + cmd[4] + " 的原始启用状态（" + cmd[1] + "）");
            }
            if (permission(cmd)) {
                requireRuntimePermission(pm, cmd[4], cmd[5]);
                boolean expected = cmd[1].equals("grant");
                int permission = pm.checkPermission(cmd[5], cmd[4]);
                if (permission != PackageManager.PERMISSION_GRANTED && permission != PackageManager.PERMISSION_DENIED)
                    return fail("权限回读返回未知状态，未标记还原完成");
                boolean actual = permission == PackageManager.PERMISSION_GRANTED;
                if (actual != expected) return mismatch("权限", expected ? "已授予" : "已收回", actual ? "已授予" : "已收回");
                return success("已核对 " + cmd[4] + " 的 " + cmd[5] + " " + (actual ? "已授予" : "已收回"));
            }
            if (systemInstall(cmd) || systemRemove(cmd)) {
                ApplicationInfo info = requireSystem(pm, scope);
                boolean expected = systemInstall(cmd), actual = (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
                if (actual != expected) return mismatch("主用户安装状态", expected ? "已安装" : "已移除", actual ? "已安装" : "已移除");
                return success("已核对系统应用 " + scope + (actual ? "已为主用户装回" : "已为主用户移除"));
            }
            if (cmd[0].equals("cmd") && cmd[1].equals("appops")) {
                Shell.Result after = Shell.runNow("cmd", "appops", "get", "--user", "0", cmd[5], cmd[6]);
                if (!after.ok) return unreadable(cmd[6], after.output);
                String actual;
                if(AppOpPolicy.supported(cmd[6])){
                    AppOpPolicy.Observation observed=AppOpPolicy.single(after.output,cmd[6]);
                    if(!observed.confirms(cmd[7])&&!("allow".equals(cmd[7])&&observed.source==AppOpPolicy.Source.DEFAULT&&"allow".equals(observed.mode)))
                        return mismatch(cmd[6],cmd[7],String.valueOf(observed.mode));
                    actual=cmd[7];
                }else if(BackgroundPolicy.OP.equals(cmd[6])&&"default".equals(cmd[7])){
                    AppOpPolicy.Observation observed=BackgroundPolicy.parse(after.output);
                    if(!BackgroundPolicy.exact(observed,"default"))return mismatch(cmd[6],cmd[7],String.valueOf(observed.mode));
                    actual="default";
                }else{
                    actual=AppCommandPolicy.operationMode(after.output,cmd[6]);
                    if(!cmd[7].equals(actual))return mismatch(cmd[6],cmd[7],actual);
                }
                return success("已核对 " + cmd[5] + " · " + cmd[6] + " · " + actual);
            }
            if (cmd[0].equals("settings")) {
                Shell.Result after = Shell.runNow("settings", "--user", "0", "get", cmd[4], cmd[5]);
                if (!after.ok) return unreadable("系统设置", after.output);
                String actual = TuningValues.numericSetting(after.output.trim());
                String expected = cmd[3].equals("delete") ? null : cmd[6];
                if (!java.util.Objects.equals(expected, actual))
                    return mismatch(cmd[5], expected == null ? "未设置" : expected, actual == null ? "未设置" : actual);
                return success("已核对 " + cmd[5] + " 的原值：" + (actual == null ? "未设置" : actual));
            }
            if (cmd[0].equals("wm")) {
                Shell.Result after = Shell.runNow("wm", cmd[1]);
                requireForegroundPrimary();
                if (!after.ok) return unreadable("显示设置", after.output);
                String actual = TuningValues.originalOverride(cmd[1], after.output);
                boolean same = cmd[2].equals(actual);
                // wm omits an override when it equals the physical value.
                if (!same && !cmd[2].equals("reset") && actual.equals("reset"))
                    same = cmd[2].equals(TuningValues.physical(cmd[1], after.output));
                if (!same) return mismatch(TuningValues.label(cmd[1]), cmd[2], actual);
                return success("已核对" + TuningValues.label(cmd[1]) + "：" + cmd[2]);
            }
            return fail("没有对应的还原状态验证器，未标记还原完成");
        } catch (Exception e) {
            return fail("还原状态未通过核对：" + String.valueOf(e.getMessage()) + "。请刷新检查，记录保持待确认。");
        }
    }

    /** Read-only check for the usual stuck case: the change itself was refused (vendor or policy). */
    private static boolean alreadyOriginal(PackageManager pm, String[] cmd) {
        try {
            if (cmd[0].equals("pm") && enabledState(cmd[1]) >= 0)
                return pm.getApplicationEnabledSetting(cmd[4]) == enabledState(cmd[1]);
            if (permission(cmd))
                return pm.checkPermission(cmd[5], cmd[4]) == (cmd[1].equals("grant")
                        ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED);
            return false;
        } catch (RuntimeException e) { return false; }
    }

    private static String scope(String[] cmd) {
        if (cmd == null || cmd.length < 3 || cmd.length > 10) return null;
        for (String arg : cmd) if (arg == null) return null;
        if (cmd[0].equals("pm")) {
            if (enabledState(cmd[1]) >= 0 && cmd.length == 5) return cmd[4];
            if (permission(cmd)) return cmd[4];
            if (systemRemove(cmd)) return cmd[5];
        }
        if (systemInstall(cmd)) return cmd[5];
        if (cmd.length == 8 && cmd[0].equals("cmd") && cmd[1].equals("appops")) return cmd[5];
        if ((cmd.length == 6 || cmd.length == 7) && cmd[0].equals("settings"))
            return cmd[4].equals("global") ? "@system:animation" : "@system:refresh";
        if (cmd.length == 3 && cmd[0].equals("wm")) return "@system:display";
        if (cmd.length == 4 && cmd[0].equals("modify-file")) return "@file:" + cmd[3];
        return null;
    }
    private static boolean permission(String[] cmd) {
        return cmd.length == 6 && cmd[0].equals("pm") && (cmd[1].equals("grant") || cmd[1].equals("revoke"));
    }
    private static boolean systemInstall(String[] cmd) {
        return cmd.length == 6 && cmd[0].equals("cmd") && cmd[1].equals("package") && cmd[2].equals("install-existing");
    }
    private static boolean systemRemove(String[] cmd) {
        return cmd.length == 6 && cmd[0].equals("pm") && cmd[1].equals("uninstall") && cmd[2].equals("-k");
    }
    private static int enabledState(String verb) {
        switch (verb) {
            case "default-state": return PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
            case "enable": return PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            case "disable": return PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            case "disable-user": return PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
            case "disable-until-used": return PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
            default: return -1;
        }
    }
    private static void requireRuntimePermission(PackageManager pm, String pkg, String permission) throws Exception {
        PermissionInfo info = pm.getPermissionInfo(permission, 0);
        if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS)
            throw new IllegalStateException("该权限不是可核对的运行时权限");
        PackageInfo target = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        if (target.applicationInfo == null || target.applicationInfo.targetSdkVersion < 23
                || (target.applicationInfo.flags & ApplicationInfo.FLAG_INSTALLED) == 0
                || target.requestedPermissions == null || !Arrays.asList(target.requestedPermissions).contains(permission))
            throw new IllegalStateException("应用当前未安装、没有声明权限或不支持运行时权限");
    }
    private static ApplicationInfo requireSystem(PackageManager pm, String pkg) throws Exception {
        ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
        if ((info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0)
            throw new IllegalStateException("此包不再是系统应用，已阻止还原安装状态");
        return info;
    }
    private static void requireForegroundPrimary() {
        Shell.Result user = Shell.runNow("am", "get-current-user");
        if (!user.ok || !user.output.trim().equals("0"))
            throw new IllegalStateException("当前前台用户不是主用户，或无法核对用户，已停止显示还原");
    }
    private static Shell.Result fail(String text) { return new Shell.Result(false, text); }
    private static Shell.Result success(String text) { return new Shell.Result(true, text); }
    private static Shell.Result unreadable(String field, String output) {
        return fail("还原指令已返回，但无法回读" + field + "，结果待确认：" + output);
    }
    private static Shell.Result mismatch(String field, String expected, String actual) {
        return fail("还原指令已返回，但" + field + "回读不符；预期 " + expected + "，实际 " + actual + "。可能被系统或厂商策略覆盖。");
    }
}

