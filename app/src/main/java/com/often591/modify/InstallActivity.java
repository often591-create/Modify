package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import rikka.shizuku.Shizuku;

/** 看清楚是什么之后按一次“安装”。故意保留这一下：别的 App 也能把档案丢给这个页面。 */
public class InstallActivity extends Activity {
    private TextView info;
    private Button install, open;
    private File apk;
    private String pkg;
    private boolean busy;
    private final Shizuku.OnBinderReceivedListener received = this::refresh;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = Ui.page(this);
        info = Ui.text(box, "还没有选择 APK。", 16);
        install = Ui.button(box, "安装", v -> start());
        open = Ui.button(box, "打开", v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) startActivity(i);
        });
        open.setEnabled(false);
        Ui.button(box, "选择 APK 文件", v -> startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/vnd.android.package-archive"), 1));
        Shizuku.addBinderReceivedListenerSticky(received);
        if (getIntent().getData() != null) load(getIntent().getData());
    }

    @Override protected void onResume() {
        super.onResume();
        Shell.listen(this::refresh);
        refresh();
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        super.onDestroy();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res == RESULT_OK && data != null && data.getData() != null) load(data.getData());
    }

    private void refresh() {
        Shell.connect();
        install.setEnabled(apk != null && !busy && Shell.ready());
        install.setText(Shell.ready() ? "安装" : "安装（等待 Shizuku，请确认已启动并在首页授权）");
    }

    private void load(Uri uri) {
        if (busy) return;
        busy = true;
        apk = null;
        open.setEnabled(false);
        info.setText("读取中…");
        refresh();
        new Thread(() -> {
            File f = new File(getCacheDir(), "pending.apk");
            PackageInfo p = null;
            String label = "";
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Files.copy(in, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                PackageManager pm = getPackageManager();
                p = pm.getPackageArchiveInfo(f.getPath(), 0);
                if (p != null) {
                    p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = f.getPath();
                    label = String.valueOf(p.applicationInfo.loadLabel(pm));
                }
            } catch (IOException | SecurityException e) {
                p = null;
            }
            PackageInfo found = p;
            String name = label;
            Shell.ui(() -> {
                busy = false;
                if (found == null) {
                    info.setText("读不出这个文件。目前只支持单个 .apk，不支持 XAPK / APKS。");
                } else {
                    apk = f;
                    pkg = found.packageName;
                    info.setText(name + "\n" + pkg + "\n版本 " + found.versionName
                            + "\n大小 " + android.text.format.Formatter.formatFileSize(this, f.length()));
                }
                refresh();
            });
        }).start();
    }

    private void start() {
        busy = true;
        refresh();
        info.append("\n\n安装中…");
        Shell.install(apk, r -> {
            busy = false;
            info.append("\n" + (r.ok ? "安装成功" : "安装失败：" + r.output));
            open.setEnabled(r.ok);
            if (r.ok) apk = null;
            refresh();
        });
    }
}
