package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import rikka.shizuku.Shizuku;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;

/** External callers can preview only; the user must press install once. */
public class InstallActivity extends Activity {
    private static final long MAX_APK = 1024L * 1024 * 1024;
    private TextView info;
    private Button install, open, choose, authorize;
    private TextView connection;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code == 41) Shell.ui(this::refresh);
    };
    private File apk;
    private String pkg;
    private boolean busy, installing;
    private final Runnable shellChanged = this::refresh;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = Ui.page(this);
        connection = Ui.text(box, "", 14);
        authorize = Ui.button(box, "连接 / 授权 Shizuku", v -> {
            try {
                if (Shell.running() && !Shell.granted()) Shizuku.requestPermission(41);
                else Shell.connect();
            } catch (RuntimeException e) { info.append("\n授权失败：" + e); }
            refresh();
        });
        info = Ui.text(box, "还没有选择 APK。", 16);
        install = Ui.button(box, "安装", v -> start());
        open = Ui.button(box, "打开", v -> {
            if (pkg == null) return;
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) startActivity(i);
                else info.append("\n此应用没有可打开的界面。");
            } catch (RuntimeException e) { info.append("\n无法打开：" + e); }
        });
        open.setEnabled(false);
        choose = Ui.button(box, "选择 APK 文件", v -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*"), 1);
            } catch (RuntimeException e) { info.setText("无法打开文件选择器：" + e); }
        });
        Ui.button(box, "复制安装信息", v -> {
            android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
            if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Modify 安装信息", info.getText()));
        });
        Shizuku.addRequestPermissionResultListener(permission);
        refresh();
        if (getIntent().getData() != null) load(getIntent().getData());
    }

    @Override protected void onResume() {
        super.onResume(); Shell.listen(shellChanged); refresh();
    }
    @Override protected void onPause() {
        Shell.unlisten(shellChanged); super.onPause();
    }
    @Override protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permission);
        if (!installing && apk != null) apk.delete();
        super.onDestroy();
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1 && res == RESULT_OK && data != null && data.getData() != null) load(data.getData());
    }

    private void refresh() {
        if (isDestroyed() || isFinishing()) return;
        Shell.connect();
        boolean ready = Shell.ready();
        install.setEnabled(apk != null && !busy && ready);
        choose.setEnabled(!busy);
        String state = !Shell.running() ? "Shizuku 未启动" : !Shell.granted() ? "Shizuku 未授权"
                : !ready ? "Shizuku 已授权，正在连接指令服务" : "Shizuku 指令服务已就绪";
        connection.setText(state);
        authorize.setEnabled(!busy && Shell.running() && !ready);
        install.setText(ready ? "安装" : "安装（等待 Shizuku）");
    }

    private void load(Uri uri) {
        if (busy || isDestroyed() || isFinishing()) return;
        if (apk != null) apk.delete();
        apk = null; pkg = null; busy = true;
        open.setEnabled(false); info.setText("读取中…"); refresh();
        new Thread(() -> {
            File f = null; PackageInfo parsed = null; String label = "", error = "";
            try {
                if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("仅接受有读取授权的 content URI");
                f = File.createTempFile("modify-apk-", ".apk", getCacheDir());
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(f)) {
                    if (in == null) throw new IOException("文件无法读取");
                    byte[] buf = new byte[65536];
                    long total = 0;
                    for (int n; (n = in.read(buf)) != -1;) {
                        total += n;
                        if (total > MAX_APK) throw new IOException("APK 超过 1 GiB");
                        out.write(buf, 0, n);
                    }
                }
                PackageManager pm = getPackageManager();
                parsed = pm.getPackageArchiveInfo(f.getPath(), 0);
                if (parsed == null || parsed.applicationInfo == null || !Guard.validPackage(parsed.packageName))
                    throw new IOException("不是有效的单个 APK");
                if (parsed.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT)
                    throw new IOException("此 APK 需要 Android API " + parsed.applicationInfo.minSdkVersion + "，当前设备不支持");
                parsed.applicationInfo.sourceDir = parsed.applicationInfo.publicSourceDir = f.getPath();
                label = String.valueOf(parsed.applicationInfo.loadLabel(pm));
            } catch (IOException | RuntimeException e) { parsed = null; error = e.toString(); }
            final File file = f;
            final PackageInfo found = parsed;
            final String name = label, reason = error;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing()) { if (file != null) file.delete(); return; }
                busy = false;
                if (found == null) {
                    if (file != null) file.delete();
                    info.setText("读取失败：" + reason + "\n目前只支持单个 APK。");
                } else {
                    apk = file; pkg = found.packageName;
                    info.setText(name + "\n" + pkg + "\n版本 " + found.versionName
                            + "\n大小 " + android.text.format.Formatter.formatFileSize(this, file.length())
                            + "\n请核对来源。安装或覆盖更新无法自动还原。");
                }
                refresh();
            });
        }, "modify-apk-preview").start();
    }

    private void start() {
        if (busy || apk == null || pkg == null || !Shell.ready()) return;
        final File selected = apk;
        final String target = pkg;
        busy = true; installing = true; refresh(); info.append("\n\n安装中…");
        ChangeLog.applyInstall(this, target, selected, r -> {
                    installing = false; busy = false;
                    if (isDestroyed() || isFinishing()) { selected.delete(); return; }
                    info.append("\n" + (r.ok ? "安装成功" : "安装未确认成功：\n" + r.output
                            + "\n" + InstallResult.hint(r.output)));
                    open.setEnabled(r.ok);
                    if (r.ok) { selected.delete(); apk = null; }
                    refresh();
                });
    }
}
