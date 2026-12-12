package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Lists only what Modify moved into its bin; restore or permanently delete through the journal. */
public class RecycleActivity extends Activity {
    private static final class Row {
        final RecycleBin.Item item;
        Row(RecycleBin.Item item) { this.item = item; }
        @Override public String toString() {
            RecycleBin.Item i = item;
            if (i.empty) return "[空位置] " + FilePolicy.name(i.slot) + "\n" + i.packageDir() + "\n可永久删除这个空的回收桶位置";
            String size = i.size >= 0 ? InstallCheck.bytes(i.size) : "大小未知";
            return ("directory".equals(i.type) ? "[目录] " : i.unavailable ? "[不可用] " : "") + i.name
                    + "\n原位置：" + (i.original != null ? i.original : "未记录（可还原到 " + i.packageDir() + "/ 下）")
                    + "\n删除时间：" + RecycleBin.date(i.deleted) + " · " + size
                    + (i.reason.isEmpty() ? "" : "\n" + i.reason);
        }
    }

    private TextView summary, status;
    private ProgressBar progress;
    private Button refresh, capButton, empty;
    private ListView list;
    private ArrayAdapter<Row> adapter;
    private final List<Row> rows = new ArrayList<>();
    private boolean busy; private int generation;
    private RecycleBin.Scan last;
    private AlertDialog dialog;
    private final Runnable connection = () -> { if (!isFinishing() && !isDestroyed()) updateButtons(); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("回收桶");
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density); box.setPadding(pad, pad, pad, pad);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(pad + in.left, pad + in.top, pad + in.right, pad + in.bottom);
            }
            return insets;
        });
        Ui.text(box, "这里只有通过 Modify 删除时移入回收桶的文件，可还原到原位置或永久删除。用其他方式删除的文件不会出现在这里，Modify 也无法找回。", 14);
        summary = Ui.text(box, "", 14);
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); box.addView(row);
        refresh = button(row, "刷新", this::load);
        capButton = button(row, "空间上限", this::chooseCap);
        empty = button(row, "清空", this::confirmEmpty);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(View.GONE); box.addView(progress);
        status = Ui.text(box, "", 13);
        list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, v, position, id) -> { if (!busy) actions(adapter.getItem(position)); });
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(box); showSummary(); updateButtons();
    }
    @Override protected void onResume() { super.onResume(); Shell.listen(connection); Shell.connect(); if (!busy) load(); }
    @Override protected void onPause() { Shell.unlisten(connection); super.onPause(); }
    @Override protected void onDestroy() { ++generation; if (dialog != null) { dialog.dismiss(); dialog = null; } super.onDestroy(); }

    private Button button(LinearLayout row, String title, Runnable click) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(v -> { if (!busy) click.run(); });
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1)); return b;
    }
    private void updateButtons() {
        boolean ready = Shell.ready();
        refresh.setEnabled(!busy); capButton.setEnabled(!busy);
        empty.setEnabled(!busy && ready && !rows.isEmpty());
        list.setEnabled(!busy); progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!ready && !busy) status.setText("Shizuku 未连接。请先在首页启动并授权，再点击刷新。");
    }
    private void showSummary() {
        long cap = RecycleBin.cap(this);
        if (last == null) { summary.setText("空间上限：" + InstallCheck.bytes(cap) + "。满了只提示清理，不会自动永久删除。\n回收桶的文件存放在原应用的 Android/data（或 obb）文件夹里：该应用被卸载或清除数据时，里面的回收内容会被系统一并删除，无法还原。"); return; }
        String used = InstallCheck.bytes(last.total) + (last.sizeUnknown ? " 以上" : "");
        summary.setText("已用 " + used + " / 上限 " + InstallCheck.bytes(cap) + " · " + countItems() + " 项"
                + (last.total >= cap ? "\n回收桶已满：新的删除不会移入回收桶。请永久删除不需要的项目或调高上限。" : "")
                + (last.truncated ? "\n项目过多，只显示前 2000 项。" : "")
                + "\n回收桶的文件存放在原应用的 Android/data（或 obb）文件夹里：该应用被卸载或清除数据时，里面的回收内容会被系统一并删除，无法还原。");
    }
    private int countItems() { int n = 0; for (Row r : rows) if (!r.item.empty) n++; return n; }

    private void load() {
        if (busy) return;
        if (!ChangeLog.primaryUser()) { status.setText("回收桶只支持主用户（用户 0）。"); return; }
        if (!Shell.ready()) { updateButtons(); return; }
        busy = true; int token = ++generation; status.setText("正在读取回收桶…"); updateButtons();
        Shell.background(() -> {
            RecycleBin.Scan scan = null; String error = null;
            try { scan = RecycleBin.scanNow(getApplicationContext()); }
            catch (Exception e) { error = "无法读取回收桶：" + e.getMessage(); }
            RecycleBin.Scan done = scan; String failure = error;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                busy = false; rows.clear();
                if (done != null) { last = done; for (RecycleBin.Item item : done.items) rows.add(new Row(item)); }
                adapter.notifyDataSetChanged();
                status.setText(failure != null ? failure : rows.isEmpty() ? "回收桶是空的。" : "点击项目可还原或永久删除。");
                showSummary(); updateButtons();
            });
        });
    }

    private void actions(Row row) {
        if (row == null) return;
        RecycleBin.Item item = row.item;
        if (item.empty || item.unavailable) {
            show(new AlertDialog.Builder(this).setTitle(item.empty ? "空的回收桶位置" : "无法还原此项目")
                    .setMessage(item.slot + (item.reason.isEmpty() ? "" : "\n" + item.reason))
                    .setPositiveButton("永久删除…", (d, w) -> confirmPurge(item)).setNegativeButton("取消", null));
            return;
        }
        show(new AlertDialog.Builder(this).setTitle(item.name).setItems(new String[]{"还原", "永久删除"}, (d, index) -> {
            if (index == 0) startRestore(item, item.original != null ? item.original : item.packageDir() + "/" + item.name, item.original == null);
            else confirmPurge(item);
        }).setNegativeButton("取消", null));
    }

    /** Checks the target first so that an existing file is never overwritten and the user chooses. */
    private void startRestore(RecycleBin.Item item, String destination, boolean fallback) {
        if (!FilePolicy.validRestore(item.item, destination)) { message("还原失败", "原位置记录无效：" + destination); return; }
        busy = true; status.setText("正在检查原位置…"); updateButtons();
        int token = generation;
        Shell.background(() -> {
            String free = null, error = null;
            try { free = RecycleBin.freeNameNow(destination); }
            catch (Exception e) { error = e.getMessage(); }
            String result = free, failure = error;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                busy = false; updateButtons();
                if (failure != null && failure.contains("原目录已不存在") && !fallback) {
                    String root = item.packageDir() + "/" + item.name;
                    show(new AlertDialog.Builder(this).setTitle("原目录已不存在")
                            .setMessage(FilePolicy.parent(destination) + " 已不存在。\n要还原到应用目录 " + item.packageDir() + "/ 下吗？")
                            .setPositiveButton("还原到应用目录", (d, w) -> startRestore(item, root, true)).setNegativeButton("取消", null));
                } else if (failure != null) message("无法还原", failure);
                else if (result.equals(destination)) restore(item, destination);
                else conflict(item, destination, result);
            });
        });
    }

    private void conflict(RecycleBin.Item item, String destination, String keepBoth) {
        show(new AlertDialog.Builder(this).setTitle("原位置已有同名项目")
                .setMessage(destination + "\n已存在。Modify 不会覆盖现有文件，请选择：\n· 改名：自己输入还原后的名称\n· 保留两份：还原为 "
                        + FilePolicy.name(keepBoth) + "，现有文件不变")
                .setPositiveButton("保留两份", (d, w) -> restore(item, keepBoth))
                .setNeutralButton("改名", (d, w) -> rename(item, destination))
                .setNegativeButton("取消", null));
    }

    private void rename(RecycleBin.Item item, String destination) {
        EditText name = new EditText(this); name.setSingleLine(); name.setText(FilePolicy.name(destination)); name.selectAll();
        AlertDialog prompt = new AlertDialog.Builder(this).setTitle("还原为新名称").setMessage("还原到：" + FilePolicy.parent(destination))
                .setView(name).setPositiveButton("还原", null).setNegativeButton("取消", null).create();
        prompt.setOnShowListener(ignored -> prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String target = FilePolicy.child(FilePolicy.parent(destination), name.getText().toString());
            if (target == null || !FilePolicy.validRestore(item.item, target)) { name.setError("名称无效"); return; }
            prompt.dismiss(); startRestore(item, target, true);
        }));
        show(prompt);
    }

    private void restore(RecycleBin.Item item, String destination) {
        busy = true; status.setText("正在还原 " + item.name + "…"); updateButtons();
        RecycleBin.restore(getApplicationContext(), item.item, destination, result -> {
            if (isDestroyed() || isFinishing()) return;
            busy = false; updateButtons();
            String text = result.output;
            if (!result.ok && text.contains("目标已存在")) text += "\n刚刚有同名文件出现，请重新点击还原并选择改名或保留两份。";
            message(result.ok ? "已还原" : "还原未确认完成", text + (result.ok ? "\n此操作已写入改动记录。" : ""));
            load();
        });
    }

    private void confirmPurge(RecycleBin.Item item) {
        String title = item.empty ? FilePolicy.name(item.slot) : item.name;
        show(new AlertDialog.Builder(this).setTitle("永久删除 " + title + "？")
                .setMessage((item.item != null ? item.item : item.slot) + "\n永久删除后无法还原。")
                .setPositiveButton("继续", (d, w) -> show(new AlertDialog.Builder(this).setTitle("再次确认永久删除")
                        .setMessage(title + "\n此操作不可还原。")
                        .setPositiveButton("确认永久删除", (dd, ww) -> purge(item, title))
                        .setNegativeButton("取消", null)))
                .setNegativeButton("取消", null));
    }
    private void purge(RecycleBin.Item item, String title) {
        busy = true; status.setText("正在永久删除 " + title + "…"); updateButtons();
        RecycleBin.purge(getApplicationContext(), item.slot, title, result -> {
            if (isDestroyed() || isFinishing()) return;
            busy = false; updateButtons(); message(result.ok ? "已永久删除" : "永久删除未确认完成", result.output); load();
        });
    }

    private void confirmEmpty() {
        if (rows.isEmpty()) return;
        List<RecycleBin.Item> targets = new ArrayList<>(); for (Row r : rows) targets.add(r.item);
        show(new AlertDialog.Builder(this).setTitle("清空回收桶？").setMessage("将永久删除 " + targets.size() + " 项，无法还原。")
                .setPositiveButton("继续", (d, w) -> show(new AlertDialog.Builder(this).setTitle("再次确认清空")
                        .setMessage("这 " + targets.size() + " 项会被永久删除。")
                        .setPositiveButton("确认清空", (dd, ww) -> { busy = true; updateButtons(); purgeAll(targets, 0, 0); })
                        .setNegativeButton("取消", null)))
                .setNegativeButton("取消", null));
    }
    private void purgeAll(List<RecycleBin.Item> targets, int index, int done) {
        if (isDestroyed() || isFinishing()) return;
        if (index >= targets.size()) { busy = false; updateButtons(); message("清空完成", "已永久删除 " + done + " 项。"); load(); return; }
        RecycleBin.Item item = targets.get(index);
        status.setText("正在永久删除 " + (index + 1) + "/" + targets.size() + "…");
        RecycleBin.purge(getApplicationContext(), item.slot, item.empty ? FilePolicy.name(item.slot) : item.name, result -> {
            if (isDestroyed() || isFinishing()) return;
            if (!result.ok) { busy = false; updateButtons(); message("已停止清空", "已永久删除 " + done + " 项；停止于 " + item.slot + "：" + result.output); load(); return; }
            purgeAll(targets, index + 1, done + 1);
        });
    }

    private void chooseCap() {
        String[] labels = new String[RecycleBin.CAP_CHOICES.length]; long cap = RecycleBin.cap(this); int checked = 2;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = InstallCheck.bytes(RecycleBin.CAP_CHOICES[i]) + (RecycleBin.CAP_CHOICES[i] == RecycleBin.DEFAULT_CAP ? "（默认）" : "");
            if (RecycleBin.CAP_CHOICES[i] == cap) checked = i;
        }
        show(new AlertDialog.Builder(this).setTitle("回收桶空间上限").setSingleChoiceItems(labels, checked, (d, which) -> {
            RecycleBin.setCap(getApplicationContext(), RecycleBin.CAP_CHOICES[which]); d.dismiss(); showSummary();
        }).setNegativeButton("取消", null));
    }

    private void show(AlertDialog.Builder builder) { show(builder.create()); }
    private void show(AlertDialog next) {
        if (isDestroyed() || isFinishing()) return;
        if (dialog != null) dialog.dismiss();
        dialog = next; next.setOnDismissListener(d -> { if (dialog == d) dialog = null; }); next.show();
    }
    private void message(String title, String text) {
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("知道了", null));
    }
}
