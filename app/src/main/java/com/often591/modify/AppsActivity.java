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
    private int loadGeneration;
    private final Runnable shellChanged = Shell::connect;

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
        Shell.listen(shellChanged);
        Shell.connect();
        load();
    }

    @Override protected void onPause() {
        Shell.unlisten(shellChanged);
        super.onPause();
    }

    private void load() {
        final int generation = ++loadGeneration;
        new Thread(() -> {
            try {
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
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || generation != loadGeneration) return;
                all.clear(); all.addAll(found); show();
            });
            } catch (RuntimeException e) {
                Shell.ui(() -> { if (!isDestroyed() && !isFinishing()) toast("读取应用失败：" + e); });
            }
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
        if (a == null) return;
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
            else if (i == 2) forceStop(a);
            else background(a, i == 3);
        }).show();
    }

    private void toggle(App a) {
        ChangeLog.apply(this, (a.enabled ? "停用 " : "启用 ") + a.label, a.pkg, () -> {
            PackageManager pm = getPackageManager();
            ApplicationInfo now = pm.getApplicationInfo(a.pkg, 0);
            if (now.enabled != a.enabled) throw new IllegalStateException("应用状态已变化，请刷新");
            int old = pm.getApplicationEnabledSetting(a.pkg);
            String previous;
            switch (old) {
                case PackageManager.COMPONENT_ENABLED_STATE_DEFAULT: previous = "default-state"; break;
                case PackageManager.COMPONENT_ENABLED_STATE_ENABLED: previous = "enable"; break;
                case PackageManager.COMPONENT_ENABLED_STATE_DISABLED: previous = "disable"; break;
                case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER: previous = "disable-user"; break;
                case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED: previous = "disable-until-used"; break;
                default: throw new IllegalStateException("不支持的启用状态");
            }
            return new ChangeLog.Plan(new String[]{"pm", a.enabled ? "disable-user" : "enable", "--user", "0", a.pkg},
                    new String[]{"pm", previous, "--user", "0", a.pkg});
        }, this::report);
    }

    private void uninstall(App a) {
        new AlertDialog.Builder(this).setTitle("卸载 " + a.label + "？")
                .setMessage(a.system ? "仅对主用户移除，尝试保留数据，可通过改动记录装回。厂商可能限制此操作。"
                        : "这是自己安装的应用，卸载可能永久删除数据，无法自动还原。")
                .setPositiveButton("继续", (d,w) -> {
                    if (a.system) removeApp(a);
                    else new AlertDialog.Builder(this).setTitle("再次确认卸载")
                        .setMessage(a.label + "\n" + a.pkg + "\n此操作不可自动还原。")
                        .setPositiveButton("确认卸载", (dd,ww) -> removeApp(a))
                        .setNegativeButton("取消", null).show();
                }).setNegativeButton("取消", null).show();
    }

    private void removeApp(App a) {
        ChangeLog.apply(this, (a.system ? "移除 " : "卸载 ") + a.label, a.pkg, () -> {
            ApplicationInfo now = getPackageManager().getApplicationInfo(a.pkg, 0);
            if (((now.flags & ApplicationInfo.FLAG_SYSTEM) != 0) != a.system)
                throw new IllegalStateException("应用类型已变化，请刷新");
            return a.system ? new ChangeLog.Plan(
                    new String[]{"pm", "uninstall", "-k", "--user", "0", a.pkg},
                    new String[]{"cmd", "package", "install-existing", "--user", "0", a.pkg})
                    : new ChangeLog.Plan(new String[]{"pm", "uninstall", "--user", "0", a.pkg}, null);
        }, this::report);
    }

    private void forceStop(App a) {
        new AlertDialog.Builder(this).setMessage("强制停止 " + a.label + "？运行状态无法自动还原。")
                .setPositiveButton("停止", (d,w) -> ChangeLog.apply(this, "强制停止 " + a.label, a.pkg,
                    () -> new ChangeLog.Plan(new String[]{"am", "force-stop", "--user", "0", a.pkg}, null),
                    this::report)).setNegativeButton("取消", null).show();
    }

    private void background(App a, boolean restrict) {
        ChangeLog.apply(this, (restrict ? "限制后台 " : "解除后台限制 ") + a.label, a.pkg, () -> {
            Shell.Result now = Shell.runNow("cmd", "appops", "get", "--user", "0", a.pkg, "RUN_ANY_IN_BACKGROUND");
            if (!now.ok) throw new IllegalStateException("无法读取原始模式：" + now.output);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "(?m)^\\s*RUN_ANY_IN_BACKGROUND:\\s*(allow|ignore|deny|default|foreground)(?:\\s*;|\\s*$)")
                    .matcher(now.output);
            String old;
            if (m.find()) old = m.group(1);
            else if (now.output.trim().equals("No operations.")) old = "default";
            else throw new IllegalStateException("厂商未返回可识别的原始模式，已阻止改动：" + now.output);
            String desired = restrict ? "ignore" : "allow";
            if (desired.equals(old)) throw new IllegalStateException("已经是该状态");
            return new ChangeLog.Plan(
                    new String[]{"cmd","appops","set","--user","0",a.pkg,"RUN_ANY_IN_BACKGROUND",desired},
                    new String[]{"cmd","appops","set","--user","0",a.pkg,"RUN_ANY_IN_BACKGROUND",old});
        }, this::report);
    }

    private void report(Shell.Result r) {
        if (isDestroyed() || isFinishing()) return;
        toast(r.ok ? "完成" : "未确认完成：" + r.output);
        load();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
