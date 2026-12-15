package com.often591.modify;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.TextView;
import rikka.shizuku.Shizuku;

/** Reports the two real privilege boundaries without claiming root/system-signature powers. */
public class CapabilityActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView state, diagnostic;
    private final Runnable observer = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> Shell.ui(this::refresh);
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle(S.get(R.string.cap_0));
        LinearLayout box = Ui.page(this);
        Ui.text(box, S.get(R.string.cap_1), 21);
        Ui.text(box, S.get(R.string.cap_2), 15);
        Ui.button(box, S.get(R.string.cap_3), v -> {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 50);
            else open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        });
        Ui.button(box, S.get(R.string.cap_4), v -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        Ui.text(box, S.get(R.string.cap_5), 21);
        state = Ui.text(box, "", 15);
        Ui.button(box, S.get(R.string.cap_6), v -> {
            try { if (Shell.running() && !Shell.granted()) Shell.requestPermission(51); else Shell.connect(); }
            catch (RuntimeException e) { diagnostic.setText(S.get(R.string.cap_7, e.getMessage())); }
            refresh();
        });
        Ui.button(box, S.get(R.string.cap_8), v -> Shell.run(r -> {
            if (!isDestroyed() && !isFinishing()) diagnostic.setText(r.ok ? S.get(R.string.cap_9, r.output) : S.get(R.string.cap_10, r.output));
        }, "id"));
        diagnostic = Ui.text(box, "", 14); diagnostic.setTextIsSelectable(true);
        Ui.text(box, S.get(R.string.cap_11), 15);
        Ui.text(box, S.get(R.string.cap_12), 21);
        Ui.text(box, S.get(R.string.cap_13), 15);
        Ui.button(box, S.get(R.string.cap_14), v -> open(new Intent(this, AppsActivity.class)));
        Ui.button(box, S.get(R.string.cap_15), v -> open(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)));
        Shizuku.addRequestPermissionResultListener(permission);
    }
    @Override protected void onResume() { super.onResume(); Shell.listen(observer); refresh(); }
    @Override protected void onPause() { Shell.unlisten(observer); super.onPause(); }
    @Override protected void onDestroy() { Shizuku.removeRequestPermissionResultListener(permission); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) { super.onRequestPermissionsResult(request, permissions, grants); refresh(); }
    private void refresh() {
        if (isDestroyed() || isFinishing() || state == null) return;
        Shell.connect();
        state.setText(S.get(R.string.cap_16, Shell.connectionMessage()));
    }
    private void open(Intent intent) {
        try { startActivity(intent); }
        catch (RuntimeException e) { new AlertDialog.Builder(this).setMessage(S.get(R.string.cap_17, e.getMessage())).setPositiveButton(S.get(R.string.cap_18), null).show(); }
    }
}
