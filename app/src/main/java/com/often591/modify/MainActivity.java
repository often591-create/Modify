package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView status, output, guide;
    private Button action, test, openShizuku, getShizuku;
    private boolean pro;
    private android.view.View[] proOnly;
    private FeedbackPolicy.Category feedbackCategory = FeedbackPolicy.Category.GENERAL;
    private final Runnable shellChanged = this::refresh;

    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> refresh();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = Ui.page(this);
        Ui.text(box, "Modify", 30).setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        TextView tagline = Ui.text(box, S.get(R.string.main_0), 14);
        tagline.setTextColor(Ui.muted(this));
        Ui.text(box, "v" + BuildConfig.VERSION_NAME + " · " + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE, 12)
                .setTextColor(Ui.muted(this));
        pro = getSharedPreferences("home", MODE_PRIVATE).getBoolean("pro", false);
        Ui.section(box, pro ? S.get(R.string.main_mode_pro) : S.get(R.string.main_mode_normal));
        if (!pro) {
            TextView hint = Ui.text(box, S.get(R.string.main_normal_hint), 13);
            hint.setTextColor(Ui.muted(this));
        }
        Ui.button(box, pro ? S.get(R.string.main_switch_normal) : S.get(R.string.main_switch_pro), v -> {
            getSharedPreferences("home", MODE_PRIVATE).edit().putBoolean("pro", !pro).apply();
            recreate();
        });
        status = Ui.text(box, "", 16);
        status.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        action = Ui.button(box, S.get(R.string.main_1), v -> {
            feedbackCategory = FeedbackPolicy.Category.GENERAL;
            try {
                if (Shell.running() && !Shell.granted()) Shell.requestPermission(1);
                else Shell.connect();
            } catch (RuntimeException e) {
                feedbackCategory = FeedbackPolicy.Category.SHIZUKU_AUTH_FAILED;
                output.setText(S.get(R.string.main_2, e));
            }
        });
        guide = Ui.text(box, "", 13);
        guide.setTextColor(Ui.muted(this));
        openShizuku = Ui.button(box, S.get(R.string.main_open_shizuku), v -> {
            Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
            if (launch != null) startActivity(launch);
        });
        getShizuku = Ui.button(box, S.get(R.string.main_get_shizuku), v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://shizuku.rikka.app/download/"))); }
            catch (RuntimeException ignored) { }
        });
        test = Ui.button(box, S.get(R.string.main_3), v ->
                Shell.run(r -> {
                    if (isDestroyed() || isFinishing()) return;
                    feedbackCategory = r.ok ? FeedbackPolicy.Category.GENERAL : FeedbackPolicy.Category.SHIZUKU_TEST_FAILED;
                    output.setText(r.ok ? identity(r.output) : r.output);
                }, "id"));
        output = Ui.text(box, "", 13);
        proOnly = new android.view.View[]{status, action, guide, openShizuku, getShizuku, test, output};
        Module[][] groups = pro ? new Module[][]{
            {Module.APPS, Module.FILES, Module.RECYCLE, Module.PRELOADED},
            {Module.MONITOR, Module.ADB_HOST, Module.CAPABILITIES, Module.HISTORY},
            // everything the standard mode offers stays available here, so nobody has to switch modes
            {Module.CONVERT, Module.INSTALL, Module.PHOTO_GRADE, Module.INTEGRITY},
            {Module.NETWORK, Module.BLUETOOTH, Module.BUG_REPORT, Module.TV_REMOTE, Module.AUTO_DIAL, Module.CLOCK}
        } : new Module[][]{
            {Module.CONVERT, Module.INSTALL, Module.PHOTO_GRADE, Module.INTEGRITY},
            {Module.NETWORK, Module.BLUETOOTH, Module.BUG_REPORT, Module.TV_REMOTE, Module.AUTO_DIAL, Module.CLOCK}
        };
        String[] names = pro ? new String[]{S.get(R.string.main_5), S.get(R.string.main_6), S.get(R.string.main_4), S.get(R.string.main_diag)} : new String[]{S.get(R.string.main_4), S.get(R.string.main_diag)};
        for (int g = 0; g < groups.length; g++) {
            Ui.section(box, names[g]);
            for (Module m : groups[g]) {
                Class<?> target = m.screen();
                Ui.card(box, m.title(this), m.description(this), v -> startActivity(
                        new Intent(this, target).putExtra("module", m.name())));
            }
        }
        Ui.section(box, getString(R.string.feedback_settings));
        int[] looks = {R.string.look_system, R.string.look_light, R.string.look_dark};
        Ui.button(box, S.get(R.string.main_look, getString(looks[Appearance.get(this)]).replaceAll("（.*", "")), v -> {
            String[] items = new String[looks.length];
            for (int i = 0; i < items.length; i++) items[i] = getString(looks[i]);
            new android.app.AlertDialog.Builder(this).setTitle(R.string.main_look_title)
                    .setSingleChoiceItems(items, Appearance.get(this), (dialog, which) -> {
                        Appearance.set(this, which);
                        dialog.dismiss();
                        recreate();
                    }).setNegativeButton(android.R.string.cancel, null).show();
        });
        Ui.button(box, getString(R.string.feedback_title), v -> FeedbackDialog.show(this, feedbackCategory));
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
        Ui.text(box, S.get(R.string.main_7), 13);
    }

    @Override protected void onResume() {
        super.onResume();
        Shell.listen(shellChanged);
        refresh();
    }

    @Override protected void onPause() {
        Shell.unlisten(shellChanged);
        super.onPause();
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);
        super.onDestroy();
    }

    /** Turns the raw output of `id` into a sentence an ordinary user can read. */
    private String identity(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.contains("uid=2000")) return S.get(R.string.main_ok_shell);
        if (text.contains("uid=0(") || text.startsWith("uid=0")) return S.get(R.string.main_ok_root);
        return S.get(R.string.main_ok_other, text);
    }

    private void refresh() {
        if (isDestroyed() || isFinishing()) return;
        Shell.connect();
        boolean ok = Shell.ready();
        if (proOnly != null) for (android.view.View v : proOnly) if (v != null) v.setVisibility(pro ? android.view.View.VISIBLE : android.view.View.GONE);
        status.setText((ok ? "● " : "○ ") + Shell.connectionMessage());
        status.setBackground(Ui.round(ok ? (Ui.dark(this) ? 0xFF1F3B2A : 0xFFE3F6EA) : (Ui.dark(this) ? 0xFF3D3320 : 0xFFFFF1D6), 14, this));
        guide.setText(ok ? "" : S.get(R.string.main_steps));
        action.setEnabled(Shell.running() && !Shell.ready());
        test.setEnabled(Shell.ready());
        boolean installed = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api") != null;
        openShizuku.setVisibility(pro && !ok && installed ? android.view.View.VISIBLE : android.view.View.GONE);
        getShizuku.setVisibility(pro && !ok && !installed ? android.view.View.VISIBLE : android.view.View.GONE);
    }
}
