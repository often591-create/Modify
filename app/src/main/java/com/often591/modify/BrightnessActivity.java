package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Personal brightness: on/off, overall darkness, reset, and a live read-out of what it is doing. */
public final class BrightnessActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView status, live, scaleText;
    private SeekBar seek;
    private boolean resumed;
    private final Runnable tick = new Runnable() {
        @Override public void run() { show(); status.postDelayed(this, 1000); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.bri_title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, getString(R.string.bri_title), 24);
        Ui.text(box, getString(R.string.bri_intro), 14);
        status = Ui.text(box, "", 16);
        status.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        live = Ui.text(box, "", 14);
        Ui.button(box, getString(R.string.bri_toggle), v -> toggle());
        scaleText = Ui.text(box, "", 14);
        seek = new SeekBar(this);
        seek.setMax(80);
        seek.setProgress(BrightnessService.scale(this) - 20);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) BrightnessService.setScale(BrightnessActivity.this, p + 20);
                scaleText.setText(getString(R.string.bri_scale, p + 20));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(seek);
        Ui.text(box, getString(R.string.bri_scale_note), 13);
        Ui.button(box, getString(R.string.bri_reset), v -> { BrightnessService.resetCurve(this); show(); });
        Ui.text(box, getString(R.string.bri_learn_note), 13);
    }

    @Override protected void onResume() { super.onResume(); resumed = true; status.post(tick); }
    @Override protected void onPause() { resumed = false; status.removeCallbacks(tick); super.onPause(); }

    private void toggle() {
        if (BrightnessService.running) { BrightnessService.stop(this); status.postDelayed(this::show, 300); return; }
        if (!BrightnessService.hasSensor(this)) { status.setText(R.string.bri_no_sensor); return; }
        if (BrightnessService.canWrite(this)) { BrightnessService.start(this); status.postDelayed(this::show, 300); return; }
        // Shizuku can allow "change system settings" by itself; otherwise open the system page for it.
        if (Shell.ready()) Shell.run(r -> {
            if (!resumed || isDestroyed() || isFinishing()) return;
            if (BrightnessService.canWrite(this)) { BrightnessService.start(this); status.postDelayed(this::show, 300); }
            else openWriteSettings();
        }, "appops", "set", getPackageName(), "WRITE_SETTINGS", "allow");
        else openWriteSettings();
    }

    private void openWriteSettings() {
        try { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))); }
        catch (RuntimeException e) { status.setText(R.string.bri_need_write); }
    }

    private void show() {
        if (isFinishing() || isDestroyed()) return;
        if (!BrightnessService.hasSensor(this)) status.setText(R.string.bri_no_sensor);
        else if (!BrightnessService.running && !BrightnessService.canWrite(this)) status.setText(R.string.bri_need_write);
        else status.setText(BrightnessService.running ? R.string.bri_on : R.string.bri_off);
        scaleText.setText(getString(R.string.bri_scale, seek.getProgress() + 20));
        live.setText(BrightnessService.running && BrightnessService.lux >= 0
                ? getString(R.string.bri_live, Math.round(BrightnessService.lux), BrightnessService.lastSet) : "");
    }
}
