package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

/** Planners run in ChangeLog's serialized worker immediately before journaling. */
final class AppOperations {
    enum Action {
        DISABLE("停用"), ENABLE("启用"), UNINSTALL("卸载／移除"), RESTORE("装回系统应用"),
        FORCE_STOP("强制停止"), RESTRICT("限制后台"), UNRESTRICT("解除后台限制"), CACHE("清理缓存");
        final String title;
        Action(String title) { this.title = title; }
    }
    static final String SHELL_STATE_LIMIT = "此应用目前是系统设定的停用状态（系统停用或“用到时才启用”）。"
            + "通过 ADB 启动的 Shizuku 没有权限改变这种状态，Android 会直接拒绝；只有 Root 方式启动的 Shizuku 可以。";
    static boolean installed(ApplicationInfo app) { return (app.flags & ApplicationInfo.FLAG_INSTALLED) != 0; }
    static boolean system(ApplicationInfo app) {
        return (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }
    static ChangeLog.Plan plan(Context context, String pkg, Action action) throws Exception {
        return plan(context,pkg,action,AppTargetSnapshot.read(context,pkg));
    }
    static ChangeLog.Plan plan(Context context,String pkg,Action action,AppTargetSnapshot reviewed)throws Exception{
        Object session=Shell.connectionIdentity();
        PermissionControl.requireSession(context,session);PermissionControl.foreground(context);
        if(reviewed==null||!reviewed.matches(AppTargetSnapshot.read(context,pkg)))
            throw new IllegalStateException(context.getString(R.string.apps_6));
        boolean systemTransition=reviewed.target.system&&(action==Action.UNINSTALL||action==Action.RESTORE);
        final SystemUndoPolicy.State systemBefore=systemTransition?SystemAppIdentity.read(context,pkg):null;
        if(systemBefore!=null&&(systemBefore.installed!=reviewed.target.installed||systemBefore.enabled!=reviewed.enabledSetting))
            throw new IllegalStateException(context.getString(R.string.apps_6));
        ChangeLog.Plan prepared=prepare(context,pkg,action,reviewed,session);
        if(systemBefore!=null)prepared.withSystem(systemBefore,session);
        if(action==Action.DISABLE||action==Action.ENABLE||action==Action.RESTRICT||action==Action.UNRESTRICT){
            AccessPolicy.Row owner=AccessStore.read(context,pkg);
            if(owner.uid!=reviewed.target.uid||owner.first!=reviewed.target.installedAt||owner.updated!=reviewed.target.updatedAt)
                throw new IllegalStateException(context.getString(R.string.apps_6));
            if((action==Action.RESTRICT||action==Action.UNRESTRICT)&&!PermissionControl.singleOwner(context.getPackageManager(),owner))
                throw new IllegalStateException(context.getString(R.string.pa_shared));
            prepared.withOwner(owner);
        }
        // The write-ahead journal and service calls may take time. Revalidate immediately
        // before executing even if the original package name and UID have not changed.
        return prepared.before(()->{
            try{
                PermissionControl.requireSession(context,session);PermissionControl.foreground(context);
                if(!reviewed.matches(AppTargetSnapshot.read(context,pkg))
                        ||systemBefore!=null&&!systemBefore.same(SystemAppIdentity.read(context,pkg)))
                    return Shell.refused(context.getString(R.string.apps_6));
                String protectedReason=Guard.protectionReason(context,pkg);
                if(protectedReason!=null)return Shell.refused(protectedReason);
                PermissionControl.requireSession(context,session);
                return new Shell.Result(true,"");
            }catch(Exception changed){return Shell.refused(String.valueOf(changed.getMessage()));}
        });
    }
    private static ChangeLog.Plan prepare(Context context, String pkg, Action action,AppTargetSnapshot reviewed,Object session) throws Exception {
        PackageManager pm = context.getPackageManager();
        String protection = Guard.protectionReason(context, pkg);
        if (protection != null) throw new IllegalStateException(protection);
        ApplicationInfo app = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
        boolean present = installed(app), system = system(app);
        if (action == Action.RESTORE) {
            if (!system || present) throw new IllegalStateException("只能装回已为主用户移除的系统应用");
            String[] command = {"cmd", "package", "install-existing", "--user", "0", pkg};
            return new ChangeLog.Plan(() -> {
                Shell.Result result = Shell.runNow(command);
                if (!result.ok) return result;
                try {
                    return installed(pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES))
                            ? new Shell.Result(true, "已装回系统应用")
                            : new Shell.Result(false, "系统未确认装回，请刷新核对：" + result.output);
                } catch (Exception e) { return new Shell.Result(false, "装回结果待确认：" + e.getMessage()); }
            }, new String[]{"pm", "uninstall", "-k", "--user", "0", pkg});
        }
        if (!present) throw new IllegalStateException("此应用已移除，请先装回或刷新列表");
        if (action == Action.DISABLE || action == Action.ENABLE) {
            boolean enable = action == Action.ENABLE;
            int current = pm.getApplicationEnabledSetting(pkg);
            String previous = enabledCommand(current);
            int wanted = enable ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
            if (!AppCommandPolicy.canSwitchEnabledState(Shell.rootServer(), current, wanted))
                throw new IllegalStateException(SHELL_STATE_LIMIT);
            return new ChangeLog.Plan(() -> {
                Shell.Result result = Shell.runNow("pm", enable ? "enable" : "disable-user", "--user", "0", pkg);
                if (!result.ok) return result;
                int expected = enable ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
                try {
                    return pm.getApplicationEnabledSetting(pkg) == expected ? result
                            : new Shell.Result(false, "系统未确认启用状态，可能被厂商策略限制：" + result.output);
                } catch (RuntimeException e) { return new Shell.Result(false, "无法核实启用状态：" + e.getMessage()); }
            }, new String[]{"pm", previous, "--user", "0", pkg});
        }
        if (action == Action.UNINSTALL) {
            String[] command = system ? new String[]{"pm", "uninstall", "-k", "--user", "0", pkg}
                    : new String[]{"pm", "uninstall", "--user", "0", pkg};
            int state = system ? pm.getApplicationEnabledSetting(pkg) : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
            String previous = system ? enabledCommand(state) : null;
            // Undo reinstalls for user 0 (state DEFAULT) and then sets the old state; refuse if that cannot work.
            if (system && !AppCommandPolicy.canSwitchEnabledState(Shell.rootServer(), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state))
                throw new IllegalStateException(SHELL_STATE_LIMIT + "为保证可装回原状态，已阻止移除；它目前已是停用状态，通常不需要再移除。");
            ChangeLog.Operation uninstall = () -> {
                Shell.Result result = confirmed(Shell.runNow(command));
                if (!result.ok) return result;
                try {
                    if (installed(pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)))
                        return new Shell.Result(false, "系统报告成功，但应用仍标记为已安装，请刷新核对");
                } catch (PackageManager.NameNotFoundException expected) {
                    // A fully removed user app no longer has a package record.
                } catch (RuntimeException e) {
                    return new Shell.Result(false, "无法核实卸载结果：" + e.getMessage());
                }
                return result;
            };
            return system ? ChangeLog.Plan.withUndo(uninstall, new String[][]{
                    {"cmd", "package", "install-existing", "--user", "0", pkg},
                    {"pm", previous, "--user", "0", pkg}
            }) : new ChangeLog.Plan(uninstall, null);
        }
        if (action == Action.FORCE_STOP)
            return new ChangeLog.Plan(new String[]{"am", "force-stop", "--user", "0", pkg}, null).noLastingState();
        if (action == Action.RESTRICT || action == Action.UNRESTRICT) {
            AppOpPolicy.Observation old=readBackground(pkg);
            String desired=action==Action.RESTRICT?"ignore":"allow";
            if(!BackgroundPolicy.canChange(old,desired))
                throw new IllegalStateException("后台模式已是目标值，或无法明确核实原始范围");
            String previous=BackgroundPolicy.inverse(old);
            return new ChangeLog.Plan(()->{
                try{
                    PermissionControl.requireSession(context,session);PermissionControl.foreground(context);
                    if(!old.same(readBackground(pkg))||!reviewed.matches(AppTargetSnapshot.read(context,pkg))
                            ||Guard.isProtected(context,pkg)||!PermissionControl.singleOwner(pm,AccessStore.read(context,pkg)))
                        return Shell.refused("后台模式或目标已变化，请刷新后重新确认");
                    PermissionControl.requireSession(context,session);
                }catch(Exception invalid){return Shell.refused("无法重新核实原后台模式");}
                Shell.Result result=Shell.runNow("cmd","appops","set","--user","0",pkg,BackgroundPolicy.OP,desired);
                if(!result.ok)return result;
                try{
                    PermissionControl.foreground(context);
                    if(BackgroundPolicy.effective(readBackground(pkg),desired)
                            &&reviewed.matches(AppTargetSnapshot.read(context,pkg))
                            &&session==Shell.connectionIdentity())return result;
                }catch(Exception ignored){}
                return new Shell.Result(false,"后台限制结果待确认：请刷新核对");
            },new String[]{"cmd","appops","set","--user","0",pkg,BackgroundPolicy.OP,previous}).withBackground(desired);
        }
        if (action == Action.CACHE) {
            Shell.Result help = Shell.runNow("cmd", "package", "help");
            if (!help.ok || !AppCommandPolicy.supportsCacheOnly(help.output))
                throw new IllegalStateException("当前系统不支持安全的单应用缓存清理；请使用系统应用详情中的清理缓存。Modify 不会改用清除全部数据");
            return new ChangeLog.Plan(() -> confirmed(Shell.runNow("pm", "clear", "--user", "0", "--cache-only", pkg)), null).noLastingState();
        }
        throw new IllegalStateException("不支持的应用操作");
    }
    static AppOpPolicy.Observation readBackground(String pkg){
        if(!Guard.validPackage(pkg))return AppOpPolicy.UNKNOWN;
        Shell.Result read=Shell.runNow("cmd","appops","get","--user","0",pkg,BackgroundPolicy.OP);
        return read.ok?BackgroundPolicy.parse(read.output):AppOpPolicy.UNKNOWN;
    }
    private static String enabledCommand(int state) {
        switch (state) {
            case PackageManager.COMPONENT_ENABLED_STATE_DEFAULT: return "default-state";
            case PackageManager.COMPONENT_ENABLED_STATE_ENABLED: return "enable";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED: return "disable";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER: return "disable-user";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED: return "disable-until-used";
            default: throw new IllegalStateException("无法识别原始启用状态");
        }
    }
    private static Shell.Result confirmed(Shell.Result result) {
        return result.ok && AppCommandPolicy.success(result.output) ? result
                : new Shell.Result(false, "系统未确认完成：" + result.output);
    }
}

