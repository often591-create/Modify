package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Declared permission inventory plus reversible primary-user runtime grants. */
public final class PermissionsActivity extends Activity {
    private static final class Entry {
        final String name, label, detail, reason;
        final boolean granted;
        Entry(String name, String label, String detail, boolean granted, String reason) {
            this.name = name; this.label = label; this.detail = detail;
            this.granted = granted; this.reason = reason;
        }
    }
    private String pkg;
    private LinearLayout list;
    private TextView status;
    private boolean busy, previouslyReady;
    private int generation;
    private final Runnable shellChanged = () -> {
        Shell.connect();
        if (isDestroyed() || isFinishing()) return;
        boolean now = Shell.ready();
        if (now != previouslyReady) { previouslyReady = now; if (!busy) load(); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        pkg = getIntent().getStringExtra("package");
        if (!Guard.validPackage(pkg)) { finish(); return; }
        setTitle("应用权限");
        LinearLayout box = Ui.page(this);
        Ui.text(box, "应用权限", 22);
        Ui.text(box, pkg + "\n一般权限由系统管理；可修改的运行时权限通过 Shizuku 执行，并记录原始授权状态。", 14);
        status = Ui.text(box, "读取中…", 14);
        Ui.button(box, "系统权限设置", v -> openSettings());
        Ui.button(box, "刷新权限", v -> { if (!busy) load(); });
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); box.addView(list);
    }
    @Override protected void onResume() {
        super.onResume(); Shell.listen(shellChanged); Shell.connect();
        previouslyReady = Shell.ready(); if (!busy) load();
    }
    @Override protected void onPause() { Shell.unlisten(shellChanged); super.onPause(); }
    @Override protected void onDestroy() { generation++; super.onDestroy(); }

    private void openSettings() {
        try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))); }
        catch (RuntimeException e) { status.setText("当前系统没有提供应用详情页面：" + e.getMessage()); }
    }
    private void load() {
        final int token = ++generation;
        status.setText("正在读取声明权限和主用户状态…");
        final android.content.Context app = getApplicationContext();
        Shell.background(() -> {
            List<Entry> entries = new ArrayList<>();
            String message;
            try {
                PackageManager pm = app.getPackageManager();
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                String protection = Guard.protectionReason(app, pkg);
                boolean ready = Shell.ready();
                Shell.Result dump = ready ? Shell.runNow("dumpsys", "package", pkg)
                        : new Shell.Result(false, "Shizuku 未连接");
                if (info.requestedPermissions != null) for (int i = 0; i < info.requestedPermissions.length; i++) {
                    String name = info.requestedPermissions[i];
                    boolean granted = info.requestedPermissionsFlags != null && i < info.requestedPermissionsFlags.length
                            && (info.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                    String label = name, detail = "", reason = null;
                    try {
                        PermissionInfo permission = pm.getPermissionInfo(name, 0);
                        CharSequence title = permission.loadLabel(pm), description = permission.loadDescription(pm);
                        if (title != null) label = title.toString();
                        if (description != null) detail = description.toString();
                        int type = permission.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
                        if (type != PermissionInfo.PROTECTION_DANGEROUS)
                            reason = type == PermissionInfo.PROTECTION_NORMAL ? "普通权限由系统在安装时管理"
                                    : "签名、特殊或系统权限，不能使用运行时授权命令修改";
                        else if (info.applicationInfo == null || info.applicationInfo.targetSdkVersion < 23)
                            reason = "旧版应用不支持独立运行时授权，请使用系统权限设置";
                        else if (protection != null) reason = protection;
                        else if (!ChangeLog.primaryUser()) reason = "当前版本只管理主用户权限";
                        else if (!ready || !dump.ok) reason = "Shizuku 未就绪或无法读取系统权限策略";
                        else {
                            AppPermissionPolicy.State state = AppPermissionPolicy.parse(dump.output, pkg, name);
                            if (state.granted != granted) reason = "权限状态正在变化，请刷新后重试";
                            else reason = state.blockedReason();
                        }
                    } catch (PackageManager.NameNotFoundException e) { reason = "系统未提供这个权限的定义"; }
                    catch (RuntimeException e) { reason = e.getMessage() == null ? "无法安全识别权限状态" : e.getMessage(); }
                    entries.add(new Entry(name, label, detail, granted, reason));
                }
                entries.sort((a,b) -> {
                    int c = Boolean.compare(a.reason != null, b.reason != null);
                    return c != 0 ? c : a.name.compareTo(b.name);
                });
                message = entries.isEmpty() ? "此应用没有声明权限。" : "共 " + entries.size() + " 项权限。";
                if (!ready) message += " Shizuku 未连接，目前只能查看和打开系统设置。";
            } catch (Exception e) { message = "读取权限失败：" + e.getMessage(); }
            final String done = message;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                status.setText(done); list.removeAllViews();
                for (Entry entry : entries) {
                    Ui.text(list, entry.label + " · " + (entry.granted ? "已授予" : "未授予") + "\n" + entry.name, 16);
                    if (!entry.detail.isEmpty()) Ui.text(list, entry.detail, 13);
                    if (entry.reason != null) Ui.text(list, entry.reason, 13);
                    else Ui.button(list, entry.granted ? "收回此权限" : "授予此权限", v -> confirm(entry));
                }
            });
        });
    }
    private void confirm(Entry entry) {
        if (busy) return;
        if (!Shell.ready()) { status.setText("Shizuku 已断开，请重新连接后再试。"); return; }
        new AlertDialog.Builder(this).setTitle(entry.granted ? "收回权限？" : "授予权限？")
                .setMessage(entry.label + "\n" + entry.name + "\n" + (entry.granted
                        ? "收回权限可能使目标应用停止运行。可从改动记录还原授权状态。"
                        : "目标应用将可使用该权限。请确认你信任这个应用。"))
                .setNegativeButton("取消", null)
                .setPositiveButton("确认", (d,w) -> apply(entry)).show();
    }
    private void apply(Entry entry) {
        if (busy) return;
        busy = true; list.setEnabled(false);
        status.setText("正在" + (entry.granted ? "收回" : "授予") + "权限…");
        final android.content.Context app = getApplicationContext();
        final boolean desired = !entry.granted;
        ChangeLog.apply(app, (desired ? "授予权限 " : "收回权限 ") + entry.name, pkg, () -> {
            PackageManager pm = app.getPackageManager();
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            PermissionInfo permission = pm.getPermissionInfo(entry.name, 0);
            if (!AppCommandPolicy.validPermission(entry.name)
                    || info.requestedPermissions == null || !Arrays.asList(info.requestedPermissions).contains(entry.name)
                    || (permission.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS
                    || info.applicationInfo == null || info.applicationInfo.targetSdkVersion < 23)
                throw new IllegalStateException("权限定义或应用状态已变化，请刷新");
            String[] peers = pm.getPackagesForUid(info.applicationInfo.uid);
            if (peers == null || peers.length == 0 || peers.length > 8 || !Arrays.asList(peers).contains(pkg))
                throw new IllegalStateException("无法完整核实共享 UID 的关联应用，已阻止权限修改");
            for (String peer : peers) if (!Guard.validPackage(peer))
                throw new IllegalStateException("共享 UID 中存在无法识别的应用，已阻止权限修改");
            boolean current = pm.checkPermission(entry.name, pkg) == PackageManager.PERMISSION_GRANTED;
            if (current != entry.granted) throw new IllegalStateException("权限已被其他操作改变，请刷新");
            Shell.Result dump = Shell.runNow("dumpsys", "package", pkg);
            if (!dump.ok) throw new IllegalStateException("无法检查权限策略：" + dump.output);
            AppPermissionPolicy.State state = AppPermissionPolicy.parse(dump.output, pkg, entry.name);
            if (state.granted != current) throw new IllegalStateException("系统权限状态不一致，请刷新");
            String blocked = state.blockedReason();
            if (blocked != null) throw new IllegalStateException(blocked);
            return new ChangeLog.Plan(() -> {
                Shell.Result result = Shell.runNow("pm", desired ? "grant" : "revoke", "--user", "0", pkg, entry.name);
                if (!result.ok) return new Shell.Result(false, AppCommandPolicy.permissionFailure(result.output));
                boolean actual = pm.checkPermission(entry.name, pkg) == PackageManager.PERMISSION_GRANTED;
                return actual == desired ? new Shell.Result(true, desired ? "权限已授予" : "权限已收回")
                        : new Shell.Result(false, "系统未确认权限改变；请刷新核对，可能受到厂商或设备策略限制。\n" + result.output);
            }, new String[]{"pm", current ? "grant" : "revoke", "--user", "0", pkg, entry.name}).withTargets(peers);
        }, result -> {
            busy = false;
            if (isDestroyed() || isFinishing()) return;
            list.setEnabled(true);
            new AlertDialog.Builder(this).setTitle(result.ok ? "权限操作完成" : "权限操作未确认完成")
                    .setMessage(result.output).setPositiveButton("好", null).show();
            load();
        });
    }
}
