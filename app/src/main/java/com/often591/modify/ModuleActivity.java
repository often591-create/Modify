package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;

public class ModuleActivity extends Activity {
    private boolean busy;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Module m;
        try { m = Module.valueOf(getIntent().getStringExtra("module")); }
        catch (RuntimeException e) { finish(); return; }
        setTitle(m.title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, m.title, 22);
        if (m != Module.HISTORY) {
            Ui.text(box, m.desc + "\n\n还在开发中。", 16);
            return;
        }
        showHistory(box);
    }

    @Override protected void onResume() { super.onResume(); Shell.connect(); }

    private void showHistory(LinearLayout box) {
        JSONArray list;
        try { list = ChangeLog.all(this); }
        catch (RuntimeException e) { Ui.text(box, "记录无法读取：" + e.getMessage(), 16); return; }
        if (list.length() == 0) {
            Ui.text(box, "目前没有任何改动。", 16); return;
        }
        for (int i = list.length() - 1; i >= 0; i--) {
            final int index = i;
            JSONObject item = list.optJSONObject(i);
            if (item == null) { Ui.text(box, "记录损坏，请停止修改。", 16); continue; }
            String state = item.optString("state", "legacy");
            String status = item.optBoolean("irreversible") ? "不可还原（保留记录）"
                    : "restored".equals(state) ? "已还原"
                    : "applied".equals(state) ? "已执行"
                    : "legacy".equals(state) ? "旧版记录（还原状态需核实）" : "结果待确认";
            Ui.text(box, item.optString("title") + "\n" + status, 16);
            if (ChangeLog.outstanding(item)) {
                final String expected = item.toString();
                Ui.button(box, "还原此项", v -> {
                    if (busy) return;
                    new AlertDialog.Builder(this).setMessage("还原 " + item.optString("title") + "？")
                        .setPositiveButton("还原", (d,w) -> execute(() -> ChangeLog.restoreOne(
                                getApplicationContext(), index, expected)))
                        .setNegativeButton("取消", null).show();
                }).setEnabled(ChangeLog.canRestore(list, i));
            }
        }
        Ui.button(box, "全部还原", v -> {
            if (busy) return;
            new AlertDialog.Builder(this).setMessage("按新到旧还原可恢复的改动？不可还原的记录会保留。")
                    .setPositiveButton("还原", (d,w) -> execute(() -> ChangeLog.restoreAll(getApplicationContext())))
                    .setNegativeButton("取消", null).show();
        });
    }
    private void execute(ChangeLog.Operation work) {
        if (busy) return;
        busy = true;
        Shell.background(() -> {
            Shell.Result r = work.run();
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing()) return;
                busy = false;
                Toast.makeText(this, r.output, Toast.LENGTH_LONG).show();
                recreate();
            });
        });
    }
}
