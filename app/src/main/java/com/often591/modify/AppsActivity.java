package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.AdapterView;
import android.widget.Toast;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class AppsActivity extends Activity {
    private static final class App {
        String label, pkg; boolean system, enabled;
        @Override public String toString() {
            return label + (enabled ? "" : "（已停用）") + "\n" + pkg;
        }
    }

    private final List<App> all = new ArrayList<>();
    private ArrayAdapter<App> adapter;
    private EditText search;
    private Spinner filter;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            }
            return in;
        });
        search = new EditText(this);
        search.setHint("搜索名称或包名");
        search.setSingleLine();
        filter = new Spinner(this);
        filter.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"自己装的", "系统自带", "已停用", "全部"}));
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> actions(adapter.getItem(pos)));
        box.addView(search);
        box.addView(filter);
        box.addView(list);
        setContentView(box);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { show(); }
        });
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { show(); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
    }

    @Override protected void onResume() {
        super.onResume();
        Shell.listen(Shell::connect);
        Shell.connect();
        load();
    }

    private void load() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<App> found = new ArrayList<>();
            for (ApplicationInfo i : pm.getInstalledApplications(0)) {
                App a = new App();
                a.label = String.valueOf(i.loadLabel(pm));
                a.pkg = i.packageName;
                a.system = (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                a.enabled = i.enabled;
                found.add(a);
            }
            found.sort((x, y) -> x.label.compareToIgnoreCase(y.label));
            Shell.ui(() -> { all.clear(); all.addAll(found); show(); });
        }).start();
    }

    private void show() {
        String q = search.getText().toString().toLowerCase();
        int f = filter.getSelectedItemPosition();
        List<App> out = new ArrayList<>();
        for (App a : all) {
            if (f == 0 && a.system || f == 1 && !a.system || f == 2 && a.enabled) continue;
            if (!q.isEmpty() && !a.label.toLowerCase().contains(q) && !a.pkg.toLowerCase().contains(q)) continue;
            out.add(a);
        }
        adapter.clear();
        adapter.addAll(out);
    }

    private void actions(App a) {
        if (!Shell.ready()) {
            toast("Shizuku 未连接，请回首页检查");
            return;
        }
        if (Guard.isProtected(this, a.pkg)) {
            new AlertDialog.Builder(this).setTitle(a.label)
                    .setMessage("这是关键组件，为避免开不了机或无法操作，不允许改动。")
                    .setPositiveButton("好", null).show();
            return;
        }
        String[] items = {a.enabled ? "停用" : "启用", "卸载", "强制停止", "限制后台运行", "解除后台限制"};
        new AlertDialog.Builder(this).setTitle(a.label).setItems(items, (d, i) -> {
            if (i == 0) toggle(a);
            else if (i == 1) uninstall(a);
            else if (i == 2) Shell.run(this::report, "am", "force-stop", a.pkg);
            else background(a, i == 3);
        }).show();
    }

    private void toggle(App a) {
        String[] off = {"pm", "disable-user", "--user", "0", a.pkg};
        String[] on = {"pm", "enable", a.pkg};
        ChangeLog.apply(this, (a.enabled ? "停用 " : "启用 ") + a.label,
                a.enabled ? off : on, a.enabled ? on : off, this::report);
    }

    private void uninstall(App a) {
        new AlertDialog.Builder(this).setTitle("卸载 " + a.label + "？")
                .setMessage(a.system ? "系统自带应用只对当前用户移除，可在“改动记录”装回。应用数据会清掉。"
                        : "这是你自己装的应用，卸载后数据会清掉，无法还原。")
                .setPositiveButton("卸载", (d, w) -> {
                    if (a.system) {
                        ChangeLog.apply(this, "移除 " + a.label,
                                new String[]{"pm", "uninstall", "--user", "0", a.pkg},
                                new String[]{"cmd", "package", "install-existing", a.pkg}, this::report);
                    } else {
                        Shell.run(this::report, "pm", "uninstall", a.pkg);
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    private void background(App a, boolean restrict) {
        String[] set = {"cmd", "appops", "set", a.pkg, "RUN_ANY_IN_BACKGROUND", restrict ? "ignore" : "allow"};
        Shell.run(now -> {
            if (!now.ok) report(now);
            else if (now.output.contains("ignore") == restrict) toast("本来就是这个状态");
            else {
                String[] undo = set.clone();
                undo[5] = restrict ? "allow" : "ignore";
                ChangeLog.apply(this, (restrict ? "限制后台 " : "解除后台限制 ") + a.label,
                        set, undo, this::report);
            }
        }, "cmd", "appops", "get", a.pkg, "RUN_ANY_IN_BACKGROUND");
    }

    private void report(Shell.Result r) {
        toast(r.ok ? "完成" : "失败：" + r.output);
        load();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
