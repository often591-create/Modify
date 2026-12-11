package com.often591.modify;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.TextView;
import rikka.shizuku.Shizuku;

/** Reports the two real privilege boundaries without claiming root/system-signature powers. */
public class CapabilityActivity extends Activity {
    private TextView state, diagnostic;
    private final Runnable observer = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> Shell.ui(this::refresh);
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("权限与能力");
        LinearLayout box = Ui.page(this);
        Ui.text(box, "普通应用权限", 21);
        Ui.text(box, "无需 Shizuku：读取机型与电池信息、查看可见应用、选择本地文件、解压与检查安装包、导出允许读取的 APK。文件访问由系统选择器按次授权，不申请无关的联系人、定位或网络权限。", 15);
        Ui.button(box, "通知权限（安装／录屏进度）", v -> {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 50);
            else open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        });
        Ui.button(box, "本应用的系统权限设置", v -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        Ui.text(box, "Shizuku / ADB 级权限", 21);
        state = Ui.text(box, "", 15);
        Ui.button(box, "请求授权 / 重新连接", v -> {
            try { if (Shell.running() && !Shell.granted()) Shizuku.requestPermission(51); else Shell.connect(); }
            catch (RuntimeException e) { diagnostic.setText("请求失败：" + e.getMessage()); }
            refresh();
        });
        Ui.button(box, "检测实际身份与权限", v -> Shell.run(r -> {
            if (!isDestroyed() && !isFinishing()) diagnostic.setText(r.ok ? "指令服务返回：\n" + r.output : "未能执行：" + r.output);
        }, "id"));
        diagnostic = Ui.text(box, "", 14); diagnostic.setTextIsSelectable(true);
        Ui.text(box, "已接入：安装与分包会话、应用停用／卸载、可更改的运行时权限、后台限制、显示参数、受系统允许的 Android/data 与 obb 访问、进程／日志、截图／录屏／输入。每项操作仍由系统做最终权限检查。", 15);
        Ui.text(box, "权限边界", 21);
        Ui.text(box, "ADB / Shell 不等于 Root 或系统签名。不能任意授予 signature 权限、绕过设备管理策略、修改只读系统分区或解密其他应用的私有资料。厂商拒绝或能力缺失时会显示具体原因。关键组件保护在执行和还原时都会重新检查。\n\n修改仅支持主用户；显示和输入还会核对当前前台用户，避免误改工作资料或其他使用者。", 15);
        Ui.button(box, "管理其他应用的权限", v -> open(new Intent(this, AppsActivity.class)));
        Ui.button(box, "系统应用与特殊权限设置", v -> open(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)));
        Shizuku.addRequestPermissionResultListener(permission);
    }
    @Override protected void onResume() { super.onResume(); Shell.listen(observer); refresh(); }
    @Override protected void onPause() { Shell.unlisten(observer); super.onPause(); }
    @Override protected void onDestroy() { Shizuku.removeRequestPermissionResultListener(permission); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) { super.onRequestPermissionsResult(request, permissions, grants); refresh(); }
    private void refresh() {
        if (isDestroyed() || isFinishing() || state == null) return;
        Shell.connect();
        state.setText(!Shell.running() ? "服务未启动：请先打开 Shizuku 启动。" : !Shell.granted() ? "服务已启动：等待你授权。"
                : !Shell.ready() ? "已授权，正在连接命令服务…" : "已授权并连接。可用能力仍受设备系统限制。");
    }
    private void open(Intent intent) {
        try { startActivity(intent); }
        catch (RuntimeException e) { new AlertDialog.Builder(this).setMessage("系统未提供此页面：" + e.getMessage()).setPositiveButton("知道了", null).show(); }
    }
}
