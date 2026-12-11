package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Toast;
import org.json.JSONArray;

public class ModuleActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Module m = Module.valueOf(getIntent().getStringExtra("module"));
        setTitle(m.title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, m.title, 22);
        if (m != Module.HISTORY) {
            Ui.text(box, m.desc + "\n\n还在开发中。", 16);
            return;
        }
        showHistory(box);
    }

    private void showHistory(LinearLayout box) {
        JSONArray list = ChangeLog.all(this);
        if (list.length() == 0) {
            Ui.text(box, "目前没有任何改动。", 16);
            return;
        }
        for (int i = list.length() - 1; i >= 0; i--) {
            Ui.text(box, list.optJSONObject(i).optString("title"), 16);
        }
        Ui.button(box, "全部还原", v -> new AlertDialog.Builder(this)
                .setMessage("把上面的改动全部改回去？")
                .setPositiveButton("还原", (d, w) -> Shell.background(() -> {
                    int failed = ChangeLog.restoreAll(this);
                    Shell.ui(() -> {
                        Toast.makeText(this, failed == 0 ? "已还原"
                                : failed + " 项还原失败，请确认 Shizuku 已连接", Toast.LENGTH_LONG).show();
                        recreate();
                    });
                }))
                .setNegativeButton("取消", null).show());
    }
}
