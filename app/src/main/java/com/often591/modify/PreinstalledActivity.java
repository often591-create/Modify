package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Reference list of common preinstalled apps; every change still goes through Guard and the journal. */
public class PreinstalledActivity extends Activity {
    private static final String[] EDITIONS = {"全部", "大陆版", "国际版"};
    private static final class Row {
        final PreinstalledList.App app; final boolean installed, disabled; final String protection;
        Row(PreinstalledList.App app, boolean installed, boolean disabled, String protection) {
            this.app = app; this.installed = installed; this.disabled = disabled; this.protection = protection;
        }
        String state() {
            if (!installed) return "本机未安装";
            return (disabled ? "已停用" : "已启用") + (protection != null ? " · 受保护：" + protection : "");
        }
        @Override public String toString() {
            return "[" + app.levelLabel() + "] " + app.name + "\n" + app.pkg + " · " + app.editionLabel()
                    + "\n用途：" + app.purpose + "\n状态：" + state();
        }
    }

    private PreinstalledList list;
    private int brand, edition; private boolean onlyInstalled = true, busy; private int generation;
    private TextView header, status; private ProgressBar progress;
    private final List<Button> brandButtons = new ArrayList<>();
    private Button editionButton, installedButton;
    private ArrayAdapter<Row> adapter; private ListView view;
    private final List<Row> rows = new ArrayList<>();
    private AlertDialog dialog;
    private final Runnable connection = () -> { if (!isFinishing() && !isDestroyed()) status.setText(statusText()); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("预装软件清单");
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density); box.setPadding(pad, pad, pad, pad);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(pad + in.left, pad + in.top, pad + in.right, pad + in.bottom);
            }
            return insets;
        });
        header = Ui.text(box, "", 13);
        try { list = PreinstalledList.load(this); }
        catch (Exception e) { list = null; header.setText("清单读取失败：" + e.getMessage()); }
        if (saved != null) { brand = saved.getInt("brand", -1); edition = saved.getInt("edition"); onlyInstalled = saved.getBoolean("onlyInstalled", true); }
        else brand = -1;
        if (list != null) {
            if (brand < 0 || brand >= list.brands.size()) {
                int detected = list.detect(Build.MANUFACTURER, Build.BRAND);
                brand = Math.max(0, detected);
                if (detected < 0) onlyInstalled = false;
            }
            header.setText(list.note + "\n“可安全停用”：停用后一般只失去该应用本身的功能；“小心”：可能影响其他功能、数据、安全或系统更新。清单更新于 " + list.updated
                    + "；本机：" + Build.MANUFACTURER + " " + Build.MODEL + "。");
            LinearLayout brands = row(box);
            for (int i = 0; i < list.brands.size(); i++) {
                final int index = i;
                brandButtons.add(button(brands, list.brands.get(i).id, () -> { brand = index; refresh(); }));
            }
            LinearLayout filters = row(box);
            editionButton = button(filters, "", () -> { edition = (edition + 1) % EDITIONS.length; refresh(); });
            installedButton = button(filters, "", () -> { onlyInstalled = !onlyInstalled; refresh(); });
            button(filters, "改动记录", this::openHistory);
        }
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(View.GONE); box.addView(progress);
        status = Ui.text(box, "", 13);
        view = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        view.setAdapter(adapter);
        view.setOnItemClickListener((parent, v, position, id) -> { if (!busy) actions(adapter.getItem(position)); });
        box.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(box);
    }
    @Override protected void onResume() { super.onResume(); Shell.listen(connection); Shell.connect(); refresh(); }
    @Override protected void onPause() { Shell.unlisten(connection); super.onPause(); }
    @Override protected void onDestroy() { ++generation; if (dialog != null) { dialog.dismiss(); dialog = null; } super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("brand", brand); state.putInt("edition", edition); state.putBoolean("onlyInstalled", onlyInstalled);
        super.onSaveInstanceState(state);
    }

    private static LinearLayout row(LinearLayout box) {
        LinearLayout row = new LinearLayout(box.getContext()); row.setOrientation(LinearLayout.HORIZONTAL); box.addView(row); return row;
    }
    private Button button(LinearLayout row, String title, Runnable click) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(v -> { if (!busy) click.run(); });
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1)); return b;
    }
    private String statusText() {
        String base = busy ? "正在读取本机应用状态…" : rows.isEmpty() ? (onlyInstalled ? "本机没有安装此清单中的应用。可点“只看已安装”查看全部。" : "没有符合条件的项目。")
                : "共 " + rows.size() + " 项。点击项目查看说明或停用。";
        return base + (Shell.ready() ? "" : "\nShizuku 未连接：只能查看，不能停用。");
    }

    private void refresh() {
        if (list == null || isFinishing() || isDestroyed()) return;
        for (int i = 0; i < brandButtons.size(); i++)
            brandButtons.get(i).setText((i == brand ? "● " : "") + list.brands.get(i).id);
        editionButton.setText("版本：" + EDITIONS[edition]);
        installedButton.setText(onlyInstalled ? "只看已安装 ✓" : "只看已安装");
        final PreinstalledList.Brand selected = list.brands.get(brand);
        final int filter = edition; final boolean installedOnly = onlyInstalled; final int token = ++generation;
        busy = true; progress.setVisibility(View.VISIBLE); status.setText(statusText());
        Shell.background(() -> {
            List<Row> next = new ArrayList<>();
            PackageManager pm = getApplicationContext().getPackageManager();
            for (PreinstalledList.App app : selected.apps) {
                if (filter == 1 && "global".equals(app.edition)) continue;
                if (filter == 2 && "cn".equals(app.edition)) continue;
                boolean installed = false, disabled = false; String protection = null;
                try {
                    ApplicationInfo info = pm.getApplicationInfo(app.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    installed = (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
                    int state = pm.getApplicationEnabledSetting(app.pkg);
                    disabled = !info.enabled || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                            || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
                    if (installed) protection = Guard.protectionReason(getApplicationContext(), app.pkg);
                } catch (PackageManager.NameNotFoundException absent) { /* not on this device */ }
                catch (RuntimeException e) { protection = "无法核实：" + e.getClass().getSimpleName(); }
                if (installedOnly && !installed) continue;
                next.add(new Row(app, installed, disabled, protection));
            }
            Shell.ui(() -> {
                if (isFinishing() || isDestroyed() || token != generation) return;
                busy = false; progress.setVisibility(View.GONE);
                rows.clear(); rows.addAll(next); adapter.notifyDataSetChanged(); status.setText(statusText());
            });
        });
    }

    private void actions(Row row) {
        if (row == null) return;
        PreinstalledList.App app = row.app;
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(app.name)
                .setMessage(app.pkg + "\n" + app.editionLabel() + " · 参考级别：" + app.levelLabel() + "\n用途：" + app.purpose
                        + "\n状态：" + row.state() + "\n\n清单只作参考；能否停用以 Modify 的关键组件保护为准。停用会写入改动记录，可从改动记录还原。")
                .setNegativeButton("关闭", null);
        if (row.installed && !row.disabled && row.protection == null && Shell.ready())
            builder.setPositiveButton("停用", (d, w) -> confirm(row));
        else if (row.installed && row.disabled) builder.setPositiveButton("去改动记录还原", (d, w) -> openHistory());
        show(builder);
    }

    private void confirm(Row row) {
        PreinstalledList.App app = row.app;
        if (app.safe()) { disable(app); return; }
        show(new AlertDialog.Builder(this).setTitle("这项标记为“小心”")
                .setMessage(app.name + "（" + app.pkg + "）\n" + app.purpose + "\n\n停用可能影响其他功能、数据或系统更新。确定已经用不到吗？")
                .setPositiveButton("仍要停用", (d, w) -> disable(app)).setNegativeButton("取消", null));
    }

    private void disable(PreinstalledList.App app) {
        busy = true; progress.setVisibility(View.VISIBLE); status.setText("正在停用 " + app.name + "…");
        ChangeLog.apply(getApplicationContext(), "停用 " + app.name + "（" + app.pkg + "）", app.pkg,
                () -> AppOperations.plan(getApplicationContext(), app.pkg, AppOperations.Action.DISABLE), result -> {
                    if (isFinishing() || isDestroyed()) return;
                    busy = false; progress.setVisibility(View.GONE);
                    show(new AlertDialog.Builder(this).setTitle(result.ok ? "已停用" : "未确认停用")
                            .setMessage(result.output + (result.ok ? "\n可在改动记录中还原。" : ""))
                            .setPositiveButton("知道了", null));
                    refresh();
                });
    }

    private void openHistory() {
        try { startActivity(new Intent(this, ModuleActivity.class).putExtra("module", Module.HISTORY.name())); }
        catch (RuntimeException e) { show(new AlertDialog.Builder(this).setMessage("无法打开改动记录：" + e.getMessage()).setPositiveButton("知道了", null)); }
    }

    private void show(AlertDialog.Builder builder) {
        if (isDestroyed() || isFinishing()) return;
        if (dialog != null) dialog.dismiss();
        AlertDialog next = builder.create(); dialog = next;
        next.setOnDismissListener(d -> { if (dialog == d) dialog = null; }); next.show();
    }
}
