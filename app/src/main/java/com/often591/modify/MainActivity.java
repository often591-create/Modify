package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private TextView status, output, guide;
    private Button action, test;
    private final Runnable shellChanged = this::refresh;

    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> refresh();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = Ui.page(this);
        Ui.text(box, "Modify", 30).setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        TextView tagline = Ui.text(box, "手机上的瑞士军刀：装包、转文件、管应用、看系统", 14);
        tagline.setTextColor(Ui.muted(this));
        Ui.text(box, "v" + BuildConfig.VERSION_NAME + " · " + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE, 12)
                .setTextColor(Ui.muted(this));
        status = Ui.text(box, "", 16);
        status.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        action = Ui.button(box, "授权 Shizuku", v -> {
            try {
                if (Shell.running() && !Shell.granted()) Shell.requestPermission(1);
                else Shell.connect();
            } catch (RuntimeException e) { output.setText("授权失败：" + e); }
        });
        guide = Ui.text(box, "", 13);
        guide.setTextColor(Ui.muted(this));
        test = Ui.button(box, "检测 Shizuku / ADB 身份", v ->
                Shell.run(r -> { if (!isDestroyed() && !isFinishing()) output.setText(r.output); }, "id"));
        output = Ui.text(box, "", 13);
        Module[][] groups = {
            {Module.INSTALL, Module.CONVERT},
            {Module.APPS, Module.FILES, Module.RECYCLE, Module.PRELOADED},
            {Module.NETWORK, Module.MONITOR, Module.CAPABILITIES, Module.TOOLS, Module.HISTORY}
        };
        String[] names = {"最常用", "管理", "监测与高级"};
        for (int g = 0; g < groups.length; g++) {
            Ui.section(box, names[g]);
            for (Module m : groups[g]) {
                Class<?> target = m.screen();
                Ui.card(box, m == Module.NETWORK ? getString(R.string.net_title) : m.title,
                        m == Module.NETWORK ? getString(R.string.net_description) : m.desc, v -> startActivity(
                        new Intent(this, target).putExtra("module", m.name())));
            }
        }
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
        Ui.text(box, "离线工具 · 无广告 · 不收集数据\n修改前记录原状态；未知或失败结果保留供核对。", 13);
    }

    @Override protected void onResume() {
        super.onResume();
        Shell.listen(shellChanged);
        refresh();
    }

    @Override protected void onPause() {
        Shell.unlisten(shellChanged);
        super.onPause();
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);
        super.onDestroy();
    }

    private void refresh() {
        if (isDestroyed() || isFinishing()) return;
        Shell.connect();
        boolean ok = Shell.ready();
        status.setText((ok ? "● " : "○ ") + Shell.connectionMessage());
        status.setBackground(Ui.round(ok ? (Ui.dark(this) ? 0xFF1F3B2A : 0xFFE3F6EA) : (Ui.dark(this) ? 0xFF3D3320 : 0xFFFFF1D6), 14, this));
        guide.setText(ok ? "" : "不连接 Shizuku 也能用：文件转换（完全离线）、普通权限安装单个 APK。连接后才能用：免厂商验证安装、分包安装、管理 Android/data、停用应用等。\n首次连接：安装并启动 Shizuku → 回到这里点「授权 Shizuku」。");
        action.setEnabled(Shell.running() && !Shell.ready());
        test.setEnabled(Shell.ready());
    }
}
