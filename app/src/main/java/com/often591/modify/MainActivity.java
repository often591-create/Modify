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
    private TextView status, output;
    private Button action, test;
    private final Runnable shellChanged = this::refresh;

    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> refresh();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = Ui.page(this);
        Ui.text(box, "Modify " + BuildConfig.VERSION_NAME, 25);
        Ui.text(box, Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE, 18);
        Ui.text(box, "API " + Build.VERSION.SDK_INT + " · " + Build.DISPLAY + "\n安全更新 " + Build.VERSION.SECURITY_PATCH, 13);
        status = Ui.text(box, "", 16);
        action = Ui.button(box, "授权 Shizuku", v -> {
            try {
                if (Shell.running() && !Shell.granted()) Shizuku.requestPermission(1);
                else Shell.connect();
            } catch (RuntimeException e) { output.setText("授权失败：" + e); }
        });
        test = Ui.button(box, "检测 Shizuku / ADB 身份", v ->
                Shell.run(r -> { if (!isDestroyed() && !isFinishing()) output.setText(r.output); }, "id"));
        output = Ui.text(box, "", 13);
        for (Module m : Module.values()) {
            Class<?> target = m.screen();
            Ui.button(box, m.title + "\n" + m.desc, v -> startActivity(
                    new Intent(this, target).putExtra("module", m.name())));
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
        String s = !Shell.running() ? "● Shizuku 未启动：请先打开 Shizuku 启动服务"
                : !Shell.granted() ? "● Shizuku 已启动，尚未授权"
                : !Shell.ready() ? "● 连接中…" : "● Shizuku / ADB 权限已就绪";
        status.setText(s);
        action.setEnabled(Shell.running() && !Shell.ready());
        test.setEnabled(Shell.ready());
    }
}
