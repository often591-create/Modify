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
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Privileged scoped browser; destructive actions still go through the durable journal. */
public class FilesActivity extends Activity {
    private static final class Entry {
        final String name, type, path, reason;
        final long size;
        Entry(JSONObject object, String directory) {
            name = object.optString("name"); type = object.optString("type");
            path = FilePolicy.child(directory, name); size = object.optLong("size", -1);
            reason = object.optString("reason");
        }
        boolean supported() { return path != null && ("file".equals(type) || "directory".equals(type)); }
        @Override public String toString() {
            return ("directory".equals(type) ? "[目录] " : "file".equals(type) ? "" : "[不支持] ")
                    + name + ("file".equals(type) ? "\n" + bytes(size) : "");
        }
    }

    private String current = FilePolicy.DATA, copied;
    private int nextOffset = -1, loadGeneration;
    private boolean busy, loading;
    private TextView location, status;
    private ProgressBar progress;
    private Button up, next, paste, data, obb, refresh, recycle;
    private ListView list;
    private ArrayAdapter<Entry> adapter;
    private final List<Entry> shown = new ArrayList<>();
    private final Runnable connection = () -> {
        if (isFinishing() || isDestroyed()) return;
        updateButtons();
        if (!Shell.ready() && !busy) status.setText("Shizuku 未连接。请先在首页启动并授权，再点击刷新。");
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("文件管理");
        if (saved != null) {
            String path = saved.getString("path");
            if (FilePolicy.allowed(path, true)) current = path;
            String copy = saved.getString("copied");
            if (FilePolicy.allowed(copy, false)) copied = copy;
        }
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(12 * getResources().getDisplayMetrics().density); box.setPadding(pad,pad,pad,pad);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.ime());
                v.setPadding(pad + in.left, pad + in.top, pad + in.right, pad + in.bottom);
            }
            return insets;
        });
        Ui.text(box,"浏览 Android/data 和 Android/obb；点击目录进入，长按项目操作。删除默认移入回收桶，可还原。",14);
        LinearLayout roots = row(box);
        data = button(roots,"Android/data", () -> navigate(FilePolicy.DATA));
        obb = button(roots,"Android/obb", () -> navigate(FilePolicy.OBB));
        recycle = button(roots,"回收桶", this::openRecycle);
        location = Ui.text(box,current,13); location.setTextIsSelectable(true);
        LinearLayout navigation = row(box);
        up = button(navigation,"上一级", () -> navigate(FilePolicy.parent(current)));
        refresh = button(navigation,"刷新", () -> load(false));
        paste = button(navigation,"粘贴", this::paste);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(View.GONE); box.addView(progress);
        status = Ui.text(box,"",13);
        list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, shown);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,position,id) -> {
            if (busy || loading) return;
            Entry entry = adapter.getItem(position);
            if (entry == null) return;
            if ("directory".equals(entry.type)) navigate(entry.path); else actions(entry);
        });
        list.setOnItemLongClickListener((parent,v,position,id) -> {
            if (!busy && !loading) actions(adapter.getItem(position));
            return true;
        });
        box.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        next = Ui.button(box,"加载更多",v -> load(true));
        setContentView(box); updateButtons();
    }

    @Override protected void onResume() {
        super.onResume(); Shell.listen(connection); Shell.connect();
        if (!busy) load(false);
    }
    @Override protected void onPause() { Shell.unlisten(connection); super.onPause(); }
    @Override protected void onDestroy() { ++loadGeneration; super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("path",current); state.putString("copied",copied); super.onSaveInstanceState(state);
    }

    private static LinearLayout row(LinearLayout box) {
        LinearLayout row = new LinearLayout(box.getContext()); row.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(row); return row;
    }
    private Button button(LinearLayout row, String title, Runnable click) {
        Button button = new Button(this); button.setText(title); button.setAllCaps(false);
        button.setOnClickListener(v -> { if (!busy && !loading) click.run(); });
        row.addView(button,new LinearLayout.LayoutParams(0,-2,1)); return button;
    }
    private void navigate(String path) {
        if (busy || loading || !FilePolicy.allowed(path,true)) return;
        current = path; location.setText(path); copied = copied != null && FilePolicy.allowed(copied,false) ? copied : null;
        load(false);
    }
    private void updateButtons() {
        boolean enabled = !busy && !loading;
        data.setEnabled(enabled); obb.setEnabled(enabled); refresh.setEnabled(enabled); recycle.setEnabled(enabled);
        up.setEnabled(enabled && FilePolicy.parent(current) != null);
        paste.setEnabled(enabled && copied != null && Shell.ready() && !FilePolicy.inRecycle(current));
        next.setVisibility(nextOffset >= 0 ? View.VISIBLE : View.GONE); next.setEnabled(enabled && nextOffset >= 0);
        list.setEnabled(enabled); progress.setVisibility(busy || loading ? View.VISIBLE : View.GONE);
    }

    private void load(boolean append) {
        if (busy || loading) return;
        if (!ChangeLog.primaryUser()) { status.setText("文件管理只支持主用户（用户 0），已阻止跨用户访问。"); return; }
        if (!Shell.ready()) { connection.run(); return; }
        if (append && nextOffset < 0) return;
        final String requested = current;
        final int offset = append ? nextOffset : 0, token = ++loadGeneration;
        loading = true; status.setText("正在读取目录…"); updateButtons();
        Shell.background(() -> {
            Shell.Result result = Shell.fileListNow(requested,offset);
            List<Entry> entries = new ArrayList<>(); String error = null; int following = -1, total = 0, unsupported = 0;
            if (result.ok) {
                try {
                    JSONObject object = new JSONObject(result.output);
                    if (!requested.equals(object.getString("path"))) throw new IllegalStateException("返回路径不一致");
                    JSONArray items = object.getJSONArray("entries");
                    if (items.length() > 200) throw new IllegalStateException("目录页过大");
                    for (int i = 0; i < items.length(); i++) entries.add(new Entry(items.getJSONObject(i),requested));
                    following = object.getInt("nextOffset"); total = object.getInt("total");
                    unsupported = object.optInt("unsupportedNames");
                    if (following != -1 && following <= offset) throw new IllegalStateException("无效分页位置");
                } catch (Exception e) { error = "目录返回格式异常：" + e.getMessage(); }
            } else error = result.output;
            final String failure = error;
            final int nextPage = following, count = total, hidden = unsupported;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != loadGeneration) return;
                loading = false;
                if (failure != null) {
                    if (!append) { shown.clear(); adapter.notifyDataSetChanged(); }
                    nextOffset = -1; status.setText(failure);
                } else {
                    if (!append) shown.clear();
                    shown.addAll(entries); adapter.notifyDataSetChanged(); nextOffset = nextPage;
                    status.setText("已显示 " + shown.size() + " / " + count + " 项"
                            + (hidden > 0 ? "；" + hidden + " 个名称含不支持的字符" : "")
                            + (copied != null ? "\n待复制：" + FilePolicy.name(copied) : ""));
                }
                updateButtons();
            });
        });
    }

    private void actions(Entry entry) {
        if (entry == null) return;
        if (!entry.supported()) {
            message("不支持的项目",entry.reason.isEmpty() ? "符号链接、特殊文件或已失效的项目不能操作。" : entry.reason); return;
        }
        if (FilePolicy.inRecycle(entry.path)) {
            new AlertDialog.Builder(this).setTitle("回收桶中的项目")
                    .setMessage("这里是 Modify 的回收桶。请在“回收桶”页面还原或永久删除，不要直接修改。")
                    .setPositiveButton("打开回收桶",(d,w) -> openRecycle()).setNegativeButton("取消",null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(entry.name).setItems(new String[]{"复制","重命名","移入回收桶","永久删除"},(dialog,index) -> {
            if (index == 0) {
                copied = entry.path; status.setText("已选择 " + entry.name + "。进入目标目录后点击粘贴。"); updateButtons();
            } else if (index == 1) rename(entry); else if (index == 2) moveToRecycle(entry); else delete(entry);
        }).setNegativeButton("取消",null).show();
    }

    private void rename(Entry entry) {
        EditText name = new EditText(this); name.setSingleLine(); name.setText(entry.name); name.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("重命名")
                .setMessage("仅在原目录改名；目标已存在时拒绝覆盖。")
                .setView(name).setPositiveButton("重命名",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String destination = FilePolicy.child(FilePolicy.parent(entry.path),name.getText().toString());
            if (!FilePolicy.validRename(entry.path,destination)) { name.setError("名称无效或没有变化"); return; }
            dialog.dismiss();
            mutate("重命名 " + entry.name,"rename",entry.path,destination,
                    new String[]{"modify-file","rename",destination,entry.path});
        }));
        dialog.show();
    }

    private void paste() {
        if (!FilePolicy.allowed(copied,false)) return;
        final String source = copied, directory = current;
        EditText name = new EditText(this); name.setSingleLine(); name.setText(FilePolicy.name(source));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("复制到当前目录")
                .setMessage("源：" + source + "\n目标目录：" + directory + "\n原文件会保留；不覆盖同名项目。副本不会自动删除。")
                .setView(name).setPositiveButton("复制",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String destination = FilePolicy.child(directory,name.getText().toString());
            if (destination == null || FilePolicy.nested(source,destination)) { name.setError("目标无效，不能复制到自身或子目录"); return; }
            dialog.dismiss(); mutate("复制 " + FilePolicy.name(source),"copy",source,destination,null);
        }));
        dialog.show();
    }

    private void openRecycle() {
        try { startActivity(new android.content.Intent(this, RecycleActivity.class)); }
        catch (RuntimeException e) { message("无法打开回收桶", String.valueOf(e.getMessage())); }
    }

    /** Measures first so a full bin is reported before anything moves; nothing is deleted automatically. */
    private void moveToRecycle(Entry entry) {
        if (busy || loading) return;
        if (!FilePolicy.recyclable(entry.path)) {
            new AlertDialog.Builder(this).setTitle("不能移入回收桶")
                    .setMessage(entry.path + "\n这是应用的顶层目录，回收桶就放在它里面，所以不能把它自己移进去。只能永久删除（需要二次确认）。")
                    .setPositiveButton("永久删除…",(d,w) -> delete(entry)).setNegativeButton("取消",null).show();
            return;
        }
        busy = true; status.setText("正在检查回收桶空间…"); updateButtons();
        final int token = loadGeneration;
        Shell.background(() -> {
            String problem = null; long size = -1, used = -1;
            try {
                RecycleBin.Scan scan = RecycleBin.scanNow(getApplicationContext());
                used = scan.total; size = RecycleBin.measureNow(entry.path);
            } catch (Exception e) { problem = e.getMessage(); }
            final String failure = problem; final long itemSize = size, inBin = used;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != loadGeneration) { busy = false; return; }
                busy = false; updateButtons();
                long cap = RecycleBin.cap(this);
                if (failure != null) { message("未移入回收桶", failure); return; }
                if (inBin + itemSize > cap) {
                    new AlertDialog.Builder(this).setTitle("回收桶空间不足")
                            .setMessage("已用 " + InstallCheck.bytes(inBin) + " / 上限 " + InstallCheck.bytes(cap) + "，此项 " + InstallCheck.bytes(itemSize)
                                    + "。\n回收桶不会自动永久删除旧项目。请先清理回收桶或调高上限；也可以直接永久删除此项（需要二次确认）。")
                            .setPositiveButton("打开回收桶",(d,w) -> openRecycle())
                            .setNeutralButton("永久删除…",(d,w) -> delete(entry))
                            .setNegativeButton("取消",null).show();
                    return;
                }
                busy = true; status.setText("正在移入回收桶…请等待结果，不要重复操作。"); updateButtons();
                RecycleBin.moveIn(getApplicationContext(), entry.path, result -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    if (result.ok && FilePolicy.nested(entry.path, copied)) copied = null;
                    updateButtons();
                    if (!result.ok && result.output.contains("不支持原子且不覆盖的重命名")) {
                        new AlertDialog.Builder(this).setTitle("这台手机不能使用回收桶")
                                .setMessage(result.output + "\n\n文件保持原位，没有被改动。这台手机的存储不支持“不覆盖的移动”，Modify 不会用可能覆盖文件的方式代替。如确定不需要，可以永久删除（需要二次确认）。")
                                .setPositiveButton("永久删除…",(d,w) -> delete(entry)).setNegativeButton("取消",null).show();
                    } else message(result.ok ? "已移入回收桶" : "未确认移入回收桶", result.ok
                            ? entry.name + "（" + InstallCheck.bytes(itemSize) + "）已移入回收桶，可在“回收桶”页面还原。此操作已写入改动记录。\n注意：若所属应用被卸载或清除数据，回收桶里的这项会被系统一并删除。"
                            : result.output);
                    load(false);
                });
            });
        });
    }

    private void delete(Entry entry) {
        new AlertDialog.Builder(this).setTitle("永久删除 " + entry.name + "？")
                .setMessage(entry.path + "\n" + ("directory".equals(entry.type) ? "整个目录及其内容都将被删除。\n" : "")
                        + "永久删除不经过回收桶，可能损坏对应应用的数据，且无法还原。")
                .setPositiveButton("继续",(d,w) -> new AlertDialog.Builder(this).setTitle("再次确认永久删除")
                        .setMessage(entry.path + "\n请确认已备份。")
                        .setPositiveButton("确认永久删除",(dd,ww) -> mutate("永久删除 " + entry.name,"delete",entry.path,"",null))
                        .setNegativeButton("取消",null).show())
                .setNegativeButton("取消",null).show();
    }

    private void mutate(String title,String operation,String source,String destination,String[] undo) {
        if (busy || loading) return;
        busy = true; status.setText(title + "…请等待结果，不要重复操作。"); updateButtons();
        ChangeLog.apply(getApplicationContext(),title,"@file:" + source,
                () -> {
                    ChangeLog.Plan plan = new ChangeLog.Plan(() -> Shell.fileOperationNow(operation,source,destination),undo);
                    return "delete".equals(operation) ? plan.withTargets("@file:" + source)
                            : plan.withTargets("@file:" + source,"@file:" + destination);
                },result -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    if (result.ok && "delete".equals(operation) && FilePolicy.nested(source,copied)) copied = null;
                    // Renaming a directory also moves a file chosen for copying inside it.
                    if (result.ok && "rename".equals(operation) && FilePolicy.nested(source,copied)) {
                        String moved = destination + copied.substring(source.length());
                        copied = FilePolicy.allowed(moved,false) ? moved : null;
                    }
                    updateButtons();
                    message(result.ok ? "操作完成" : "操作未确认完成",result.output);
                    load(false);
                });
    }
    private void message(String title,String text) {
        if (isDestroyed() || isFinishing()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("知道了",null).show();
    }
    private static String bytes(long value) {
        if (value < 0) return "大小未知";
        if (value >= 1024L*1024*1024) return String.format(Locale.ROOT,"%.2f GiB",value/(1024d*1024*1024));
        if (value >= 1024L*1024) return String.format(Locale.ROOT,"%.2f MiB",value/(1024d*1024));
        if (value >= 1024) return String.format(Locale.ROOT,"%.1f KiB",value/1024d);
        return value + " B";
    }
}
