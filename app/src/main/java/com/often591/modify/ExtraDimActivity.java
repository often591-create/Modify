package com.often591.modify;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Switch and strength for the dimming layer, plus the quick-settings tile. */
public final class ExtraDimActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView status, strength;
    private Button addTile;
    private SeekBar seek;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.dim_title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, getString(R.string.dim_title), 24);
        Ui.text(box, getString(R.string.dim_intro), 14);
        status = Ui.text(box, "", 16);
        status.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        Ui.button(box, getString(R.string.dim_toggle), v -> toggle());
        strength = Ui.text(box, "", 14);
        seek = new SeekBar(this);
        seek.setMax(100);
        seek.setProgress(DimService.level(this));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) DimService.setLevel(ExtraDimActivity.this, p);
                strength.setText(getString(R.string.dim_strength, p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(seek);
        Ui.text(box, getString(R.string.dim_limit_note), 13);
        addTile = Ui.button(box, getString(R.string.dim_add_tile), v -> addTile());
        Ui.text(box, getString(R.string.dim_tile_note), 13);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void toggle() {
        if (DimService.running) { DimService.stop(this); refresh(); return; }
        if (DimService.canDraw(this)) { DimService.start(this); refresh(); return; }
        // Shizuku can allow "display over other apps" by itself; otherwise open the system page for it.
        if (Shell.ready()) Shell.run(r -> {
            if (DimService.canDraw(this)) { DimService.start(this); refresh(); } else openOverlaySettings();
        }, "appops", "set", getPackageName(), "SYSTEM_ALERT_WINDOW", "allow");
        else openOverlaySettings();
    }

    private void openOverlaySettings() {
        try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
        catch (RuntimeException e) { status.setText(R.string.dim_need_overlay); }
    }

    private void refresh() {
        // the service starts a moment after the call, so read the state a little later too
        status.postDelayed(this::showState, 300);
        showState();
        addTile.setVisibility(Build.VERSION.SDK_INT >= 33 ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private void showState() {
        if (isFinishing()) return;
        if (!DimService.canDraw(this) && !DimService.running) status.setText(R.string.dim_need_overlay);
        else status.setText(DimService.running ? R.string.dim_on : R.string.dim_off);
        strength.setText(getString(R.string.dim_strength, seek.getProgress()));
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) return;
        StatusBarManager m = getSystemService(StatusBarManager.class);
        if (m == null) return;
        m.requestAddTileService(new ComponentName(this, ExtraDimTileService.class), getString(R.string.dim_tile),
                Icon.createWithResource(this, R.drawable.ic_dim), getMainExecutor(), result -> { });
    }
}
