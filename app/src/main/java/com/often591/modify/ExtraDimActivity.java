package com.often591.modify;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Switch and strength for extra dim, one-time permission grant through Shizuku, and the quick-settings tile. */
public final class ExtraDimActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView status, strength;
    private Button toggle, grant, addTile;
    private SeekBar seek;
    private final Runnable shizukuChanged = this::refresh;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.dim_title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, getString(R.string.dim_title), 24);
        Ui.text(box, getString(R.string.dim_intro), 14);
        status = Ui.text(box, "", 16);
        status.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        toggle = Ui.button(box, getString(R.string.dim_toggle), v -> {
            if (!ExtraDim.setActive(this, !ExtraDim.active(this))) status.setText(R.string.dim_failed);
            else refresh();
        });
        strength = Ui.text(box, "", 14);
        seek = new SeekBar(this);
        seek.setMax(100);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) ExtraDim.setLevel(ExtraDimActivity.this, p);
                strength.setText(getString(R.string.dim_strength, p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(seek);
        Ui.section(box, getString(R.string.dim_setup));
        grant = Ui.button(box, getString(R.string.dim_grant), v -> Shell.run(r -> {
            status.setText(r.ok ? R.string.dim_granted : R.string.dim_grant_failed);
            refresh();
        }, "pm", "grant", getPackageName(), ExtraDim.PERMISSION));
        Ui.text(box, getString(R.string.dim_grant_note), 13);
        addTile = Ui.button(box, getString(R.string.dim_add_tile), v -> addTile());
        Ui.text(box, getString(R.string.dim_tile_note), 13);
    }

    @Override protected void onResume() { super.onResume(); Shell.listen(shizukuChanged); refresh(); }
    @Override protected void onPause() { Shell.unlisten(shizukuChanged); super.onPause(); }

    private void refresh() {
        boolean supported = ExtraDim.supported(), permitted = ExtraDim.permitted(this);
        if (!supported) status.setText(R.string.dim_unsupported);
        else if (!permitted) status.setText(Shell.ready() ? R.string.dim_need_grant : R.string.dim_need_shizuku);
        else status.setText(ExtraDim.active(this) ? R.string.dim_on : R.string.dim_off);
        toggle.setEnabled(supported && permitted);
        grant.setEnabled(supported && !permitted && Shell.ready());
        seek.setEnabled(supported && permitted);
        seek.setProgress(ExtraDim.level(this));
        strength.setText(getString(R.string.dim_strength, seek.getProgress()));
        addTile.setVisibility(Build.VERSION.SDK_INT >= 33 ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) return;
        StatusBarManager m = getSystemService(StatusBarManager.class);
        if (m == null) return;
        m.requestAddTileService(new ComponentName(this, ExtraDimTileService.class), getString(R.string.dim_tile),
                Icon.createWithResource(this, R.drawable.ic_dim), getMainExecutor(), result -> { });
    }
}
