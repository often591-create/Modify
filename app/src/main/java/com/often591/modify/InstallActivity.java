package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import rikka.shizuku.Shizuku;

/** External callers provide files only. The user must confirm the entire visible plan once. */
public class InstallActivity extends Activity {
    private TextView connection, stage, details, results;
    private ProgressBar progress;
    private Button install, systemInstall, choose, cancel, open, authorize;
    private InstallWork work;
    private AlertDialog activeDialog;
    private String externalId;
    private final Runnable observer = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code == 41) Shell.ui(this::refresh);
    };
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("安装与解压");
        LinearLayout box = Ui.page(this);
        Ui.text(box, "Android 通用安装器", 20);
        Ui.text(box, "APK · XAPK · APKS · APKM · ZIP · RAR · 7Z · TAR · GZ · BZ2 · XZ · ZST · LZ4", 14);
        Ui.text(box, "打开或分享下载文件给 Modify，也可在这里多选。自动识别、解压、匹配分包，安装前检查版本、签名、系统要求和空间，核对一次后安装。遇到失败立即停止后续项目。", 14);
        connection = Ui.text(box, "", 14);
        authorize = Ui.button(box, "连接 / 授权 Shizuku", v -> {
            try { if (Shell.running() && !Shell.granted()) Shell.requestPermission(41); else Shell.connect(); }
            catch (RuntimeException e) { message("授权失败：" + e.getMessage()); }
            refresh();
        });
        stage = Ui.text(box, "请选择安装文件", 16);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000); box.addView(progress);
        choose = Ui.button(box, "选择文件（可多选）", v -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1);
            } catch (RuntimeException e) { message("无法打开系统文件选择器：" + e.getMessage()); }
        });
        details = Ui.text(box, "", 14); details.setTextIsSelectable(true);
        install = Ui.button(box, "确认安装", v -> { if (work != null) work.install(); refresh(); });
        systemInstall = Ui.button(box, "使用系统安装（普通权限，单 APK）", v -> startSystemInstall());
        cancel = Ui.button(box, "停止当前任务", v -> { if (work != null) work.cancel(); refresh(); });
        open = Ui.button(box, "打开最近安装的应用", v -> {
            if (work == null || work.lastInstalled == null) return;
            try {
                Intent intent = getPackageManager().getLaunchIntentForPackage(work.lastInstalled);
                if (intent == null) message("此应用没有可打开的界面。"); else startActivity(intent);
            } catch (RuntimeException e) { message("无法打开应用：" + e.getMessage()); }
        });
        results = Ui.text(box, "", 13); results.setTextIsSelectable(true);
        Ui.button(box, "复制结果", v -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("Modify 安装信息", connection.getText() + "\n" + stage.getText() + "\n" + details.getText() + "\n" + results.getText()));
        });
        Ui.button(box, "从其他 App 打开 / 默认安装器", v -> showDialog(new AlertDialog.Builder(this).setTitle("从文件管理器或下载页面使用")
                .setMessage("下载完成后选择“打开”或“分享”，再选择 Modify。系统若提供“始终使用”，可将 Modify 作为这种文件的默认处理程序。\n\n是否允许替换默认安装器由手机系统决定；部分 vivo、OPPO、红米机型会要求额外的 USB 安装授权。Modify 不会绕过系统限制。\n\n支持常见压缩格式及多层嵌套。加密或分卷压缩包、AAB 发布源包、源码工程、APEX 系统模块及需要在线下发的资源包会说明限制。")
                .setPositiveButton("知道了", null)));
        Shizuku.addRequestPermissionResultListener(permission);
        attach(InstallWork.current());
        if (saved != null) {
            externalId = saved.getString("externalId");
        }
        if (saved == null) receive(getIntent());
        refresh();
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); receive(intent); }
    @Override protected void onResume() { super.onResume(); Shell.listen(observer); attach(InstallWork.current()); refresh(); }
    @Override protected void onPause() { Shell.unlisten(observer); if (work != null) work.unlisten(observer); super.onPause(); }
    @Override protected void onDestroy() {
        if (work != null) work.unlisten(observer);
        if (activeDialog != null) { activeDialog.dismiss(); activeDialog = null; }
        Shizuku.removeRequestPermissionResultListener(permission); super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("externalId", externalId);
        super.onSaveInstanceState(state);
    }
    private void attach(InstallWork next) { if (work != null) work.unlisten(observer); work = next; if (work != null) work.listen(observer); }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && result == RESULT_OK && data != null) receive(data);
        if (request == 62 && externalId != null) {
            String id = externalId; externalId = null;
            InstallWork selected = work;
            ChangeLog.externalResult(getApplicationContext(), id, result, value -> {
                // A result restored after process death belongs to its journal
                // entry; it must never finish or delete a newly selected job.
                if (selected != null && id.equals(selected.externalId)) selected.externalFinished(value);
                if (!isDestroyed() && !isFinishing()) { message(value.output); refresh(); }
            });
        }
    }
    private void startSystemInstall() {
        if (work == null || work.state != InstallWork.State.READY) return;
        if (!SystemInstallBridge.canRequestInstalls(this)) {
            showDialog(new AlertDialog.Builder(this).setMessage("请允许 Modify 请求安装应用。返回后再点击系统安装，Android 会显示自己的安装确认。")
                    .setPositiveButton("打开设置", (d,w) -> {
                        try { startActivity(SystemInstallBridge.settingsIntent(this)); }
                        catch (RuntimeException e) { message("系统未提供安装授权页面：" + e.getMessage()); }
                    }).setNegativeButton("取消", null)); return;
        }
        if (work.blocked != null) { message(work.blocked); return; }
        if (!work.reserveSystemInstall()) { message("普通权限安装只支持完整单 APK；分包、批次和 OBB 请使用 Shizuku。"); return; }
        InstallWork selected = work;
        ChangeLog.apply(getApplicationContext(), selected.packages.get(0), (result, intent, id) -> {
            if (!result.ok || selected.cancelled() || isDestroyed() || isFinishing()) {
                if (id != null) ChangeLog.externalResult(getApplicationContext(), id, RESULT_CANCELED, selected::externalFinished);
                else selected.externalFinished(result);
                if (!isDestroyed() && !isFinishing()) message(result.output); return;
            }
            externalId = id; selected.externalId = id;
            try { startActivityForResult(intent, 62); }
            catch (RuntimeException e) {
                externalId = null;
                ChangeLog.externalResult(getApplicationContext(), id, RESULT_CANCELED, selected::externalFinished);
                message("无法启动系统安装器：" + e.getMessage());
            }
        });
        refresh();
    }
    private void receive(Intent intent) {
        if (intent == null) return;
        List<Uri> uris = new ArrayList<>();
        try {
            if (intent.getData() != null) uris.add(intent.getData());
            if (Intent.ACTION_SEND.equals(intent.getAction())) {
                Uri shared = intent.getParcelableExtra(Intent.EXTRA_STREAM); if (shared != null && !uris.contains(shared)) uris.add(shared);
            }
            if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                ArrayList<Uri> shared = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (shared != null) {
                    if (shared.size() > ArchivePolicy.MAX_INPUTS) { message("一次最多选择 64 个文件。"); return; }
                    for (Uri uri : shared) if (uri != null && !uris.contains(uri)) uris.add(uri);
                }
            }
            ClipData clip = intent.getClipData();
            if (clip != null) for (int i = 0; i < clip.getItemCount() && uris.size() <= ArchivePolicy.MAX_INPUTS; i++) {
                Uri uri = clip.getItemAt(i).getUri(); if (uri != null && !uris.contains(uri)) uris.add(uri);
            }
            if (uris.isEmpty()) return;
            if (work != null && work.busy()) { message("已有任务正在处理，请先等待完成或停止，再打开这些文件。"); return; }
            if (uris.size() > ArchivePolicy.MAX_INPUTS) { message("一次最多选择 64 个文件。"); return; }
            attach(InstallWork.prepare(this, uris)); refresh();
        } catch (RuntimeException e) { message("无法读取外部应用传入的文件：" + e.getMessage()); }
    }
    private void refresh() {
        if (isDestroyed() || isFinishing() || connection == null) return;
        Shell.connect(); boolean ready = Shell.ready();
        connection.setText(Shell.connectionMessage() + (!ready
                ? "\n普通权限可解压、查看并请求系统安装单 APK；静默、分包与批量安装需连接 Shizuku。" : ""));
        authorize.setEnabled(Shell.running() && !ready);
        boolean busy = work != null && work.busy();
        choose.setEnabled(!busy); cancel.setEnabled(busy); cancel.setVisibility(busy ? View.VISIBLE : View.GONE);
        boolean allowed = work != null && work.state == InstallWork.State.READY && work.blocked == null;
        install.setEnabled(allowed && ready);
        systemInstall.setEnabled(allowed && work.packages.size() == 1
                && work.packages.get(0).parts.size() == 1 && work.packages.get(0).obbs.isEmpty());
        cancel.setEnabled(busy && work.externalId == null && externalId == null);
        install.setText(work != null && !work.packages.isEmpty() ? "确认安装这 " + work.packages.size() + " 个应用" : "确认安装");
        open.setEnabled(work != null && work.lastInstalled != null && !busy);
        progress.setVisibility(work == null ? View.GONE : View.VISIBLE);
        if (work == null) return;
        boolean indeterminate = work.total <= 0 || work.stage.contains("提交");
        progress.setIndeterminate(busy && indeterminate);
        if (!indeterminate) progress.setProgress((int)Math.min(1000, work.done * 1000.0 / work.total));
        String amounts = work.done > 0 && work.state != InstallWork.State.DONE
                ? String.format(java.util.Locale.ROOT, "\n%.1f MiB%s", work.done / 1048576.0,
                    work.total > 0 ? String.format(java.util.Locale.ROOT, " / %.1f MiB · %.0f%%",
                            work.total / 1048576.0, Math.min(100.0, work.done * 100.0 / work.total)) : "") : "";
        stage.setText(work.stage + amounts); details.setText(work.preview); results.setText(work.results());
    }
    private void showDialog(AlertDialog.Builder builder) {
        if (isDestroyed() || isFinishing()) return;
        if (activeDialog != null) activeDialog.dismiss();
        AlertDialog dialog = builder.create(); activeDialog = dialog;
        dialog.setOnDismissListener(d -> { if (activeDialog == d) activeDialog = null; });
        dialog.show();
    }
    private void message(String value) { showDialog(new AlertDialog.Builder(this).setMessage(value).setPositiveButton("知道了", null)); }
}
