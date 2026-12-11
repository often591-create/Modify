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
        Ui.text(box, Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE, 18);
        status = Ui.text(box, "", 16);
        action = Ui.button(box, "授权 Shizuku", v -> {
            try {
                if (Shell.running() && !Shell.granted()) Shizuku.requestPermission(1);
                else Shell.connect();
            } catch (RuntimeException e) { output.setText("授权失败：" + e); }
        });
        test = Ui.button(box, "测试二级权限", v ->
                Shell.run(r -> { if (!isDestroyed() && !isFinishing()) output.setText(r.output); }, "id"));
        output = Ui.text(box, "", 13);
        for (Module m : Module.values()) {
            Class<?> target = m == Module.INSTALL ? InstallActivity.class
                    : m == Module.APPS ? AppsActivity.class : ModuleActivity.class;
            Ui.button(box, m.title + "\n" + m.desc, v -> startActivity(
                    new Intent(this, target).putExtra("module", m.name())));
        }
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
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
                : !Shell.ready() ? "● 连接中…" : "● 二级权限已就绪";
        status.setText(s);
        action.setEnabled(Shell.running() && !Shell.ready());
        test.setEnabled(Shell.ready());
    }
}
