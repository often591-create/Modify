package com.often591.modify.wifi.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import com.often591.modify.BuildConfig;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Update;
import com.often591.modify.wifi.data.CrashLog;
import com.often591.modify.wifi.net.UpdateCheck;
import java.io.IOException;
import java.util.Collections;

/** Version, what changed, what data the app keeps and where it sends anything; update check and debug info. */
public class AboutActivity extends BaseActivity {
    private Button check;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout page = Ui.page(this);
        Ui.card(page, getString(R.string.wd_app_name)).addView(Ui.body(this, version()));
        Ui.card(page, getString(R.string.wd_about_changes_title)).addView(Ui.body(this, getString(R.string.wd_about_changes)));
        Ui.card(page, getString(R.string.wd_about_privacy_title)).addView(Ui.body(this, getString(R.string.wd_about_privacy)));
        Ui.card(page, getString(R.string.wd_about_limits_title)).addView(Ui.body(this, getString(R.string.wd_about_limits)));
        LinearLayout tools = Ui.card(page, getString(R.string.wd_about_tools_title));
        tools.addView(Ui.note(this, getString(R.string.wd_about_tools_note)));
        check = Ui.button(this, getString(R.string.wd_about_check_update), v -> checkUpdate());
        check.setContentDescription(getString(R.string.wd_about_check_update));
        Button debug = Ui.button(this, getString(R.string.wd_about_debug), v -> shareDebug());
        debug.setContentDescription(getString(R.string.wd_about_debug));
        tools.addView(Ui.pair(this, check, debug));
        content(getString(R.string.wd_about), true, Ui.scroll(page));
    }

    private String version() {
        return getString(R.string.wd_about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                Build.MANUFACTURER + " " + Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT);
    }

    /** Asks GitHub for the newest release, only when tapped. Nothing from the measurements is sent. */
    private void checkUpdate() {
        check.setEnabled(false);
        check.setText(R.string.wd_update_checking);
        new Thread(() -> {
            Update.Result r = null;
            try {
                r = Update.parse(UpdateCheck.latest("WiFiAnalyzer/" + BuildConfig.VERSION_NAME), BuildConfig.VERSION_CODE);
            } catch (IOException | RuntimeException ignored) {
                // Reported below as "could not check".
            }
            final Update.Result res = r;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                check.setEnabled(true);
                check.setText(R.string.wd_about_check_update);
                if (res == null) {
                    Ui.message(this, getString(R.string.wd_about_check_update), getString(R.string.wd_update_failed));
                } else if (!res.newer) {
                    Ui.message(this, getString(R.string.wd_about_check_update),
                            getString(R.string.wd_update_latest, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
                } else {
                    Ui.confirm(this, getString(R.string.wd_update_new, res.version, res.code, BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE), getString(R.string.wd_update_open),
                            () -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Update.PAGE))));
                }
            });
        }, "update-check").start();
    }

    /** Version, phone and the recorded crashes as plain text, shared only when the user taps. */
    private void shareDebug() {
        String crashes = CrashLog.read(this);
        String body = "WiFi Analyzer\n" + version() + "\n\n"
                + (crashes.isEmpty() ? getString(R.string.wd_debug_no_crash) : crashes);
        Share.text(this, body, Collections.emptyList());
    }
}
