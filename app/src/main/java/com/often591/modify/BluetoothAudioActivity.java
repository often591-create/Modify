package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;

public final class BluetoothAudioActivity extends Activity {
    private static final BluetoothReadWorker WORK = new BluetoothReadWorker();
    private final Handler main = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private TextView output;
    private FutureTask<Void> pending;
    private Runnable timeout;
    private boolean visible;
    private int generation;
    private final Runnable refresh = this::read;
    private final AudioDeviceCallback changes = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) { schedule(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) { schedule(); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        audio = getApplicationContext().getSystemService(AudioManager.class);
        LinearLayout page = Ui.page(this);
        Ui.section(page, getString(R.string.bt_title));
        Ui.text(page, getString(R.string.bt_note), 14).setTextColor(Ui.muted(this));
        output = Ui.text(page, "", 16);
        Ui.button(page, getString(R.string.bt_refresh), v -> schedule());
        Ui.button(page, getString(R.string.bt_settings), v -> {
            try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
            catch (RuntimeException e) {
                Toast.makeText(this, R.string.bt_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (audio != null) {
            try { audio.registerAudioDeviceCallback(changes, main); }
            catch (RuntimeException ignored) { /* Manual refresh remains available. */ }
        }
        schedule();
    }

    @Override protected void onStop() {
        visible = false;
        generation++;
        if (audio != null) {
            try { audio.unregisterAudioDeviceCallback(changes); }
            catch (RuntimeException ignored) { }
        }
        main.removeCallbacksAndMessages(null);
        cancelRead();
        super.onStop();
    }

    private void schedule() {
        if (!visible) return;
        main.removeCallbacks(refresh);
        main.postDelayed(refresh, 150);
    }

    private void cancelRead() {
        if (timeout != null) main.removeCallbacks(timeout);
        timeout = null;
        WORK.cancel(pending);
        pending = null;
    }

    private void read() {
        if (!visible) return;
        final int id = ++generation;
        cancelRead();
        output.setText(R.string.bt_loading);
        try {
            pending = WORK.submit(() -> {
                String result;
                try { result = describe(); }
                catch (RuntimeException e) { result = getString(R.string.bt_unavailable); }
                String message = result;
                main.post(() -> {
                    // Never clear a newer request's timeout or publish a stale result.
                    if (!visible || generation != id) return;
                    if (timeout != null) main.removeCallbacks(timeout);
                    timeout = null;
                    pending = null;
                    output.setText(message);
                });
            });
        } catch (RejectedExecutionException busy) {
            // Another Activity may own the only queued slot. Manual refresh is available.
            output.setText(R.string.bt_timeout);
            return;
        }
        timeout = () -> {
            if (!visible || generation != id) return;
            generation++;
            cancelRead();
            output.setText(R.string.bt_timeout);
        };
        main.postDelayed(timeout, 5000);
    }

    private String describe() {
        if (audio == null) return getString(R.string.bt_unavailable);
        StringBuilder out = new StringBuilder();
        String unknown = getString(R.string.bt_unknown);
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d == null) continue;
            String profile = BluetoothAudioPolicy.profile(d.getType());
            if (profile == null) continue;
            if ("ASHA".equals(profile)) profile = getString(R.string.bt_hearing);
            CharSequence name = d.getProductName();
            if (out.length() > 0) out.append("\n\n");
            out.append(profile);
            if (name != null && name.length() > 0) out.append(" · ").append(name);
            out.append('\n').append(getString(R.string.bt_rates,
                    BluetoothAudioPolicy.values(d.getSampleRates(), unknown, " Hz")));
            out.append('\n').append(getString(R.string.bt_channels,
                    BluetoothAudioPolicy.values(d.getChannelCounts(), unknown, "")));
        }
        return out.length() == 0 ? getString(R.string.bt_empty) : out.toString();
    }
}
