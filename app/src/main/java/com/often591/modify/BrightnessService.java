package com.often591.modify;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

/** Sets the screen brightness from the light sensor using the user's own curve, and learns from manual changes. */
public final class BrightnessService extends Service implements SensorEventListener {
    static volatile boolean running;
    static volatile float lux = -1f;
    static volatile int lastSet = -1;
    private static BrightnessService instance;
    private static final String PREFS = "bright", CURVE = "curve", SCALE = "scale", STOP = "stop";

    private SharedPreferences prefs;
    private BrightnessCurve curve;
    private SensorManager sensors;
    private PowerManager power;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float smooth = -1f, lastUsedLux = -1f;
    private long lastApply;
    private boolean listening, screenRegistered, brightnessRegistered, modeRegistered, attemptedModeSwitch;
    private int originalMode = BrightnessSafety.UNKNOWN;

    static boolean canWrite(Context c) { return Settings.System.canWrite(c); }
    static boolean hasSensor(Context c) {
        SensorManager manager = c.getSystemService(SensorManager.class);
        return manager != null && manager.getDefaultSensor(Sensor.TYPE_LIGHT) != null;
    }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE); }
    static int scale(Context c) { return Math.max(20, Math.min(100, prefs(c).getInt(SCALE, 100))); }

    static void setScale(Context c, int percent) {
        prefs(c).edit().putInt(SCALE, Math.max(20, Math.min(100, percent))).apply();
        BrightnessService s = instance;
        if (s != null) s.lastUsedLux = -1f;
    }

    static void resetCurve(Context c) {
        prefs(c).edit().remove(CURVE).apply();
        BrightnessService s = instance;
        if (s != null) { s.curve = new BrightnessCurve(); s.lastUsedLux = -1f; }
    }

    static boolean start(Context c) {
        if (!canWrite(c) || !hasSensor(c)) return false;
        try { c.startForegroundService(new Intent(c, BrightnessService.class)); return true; }
        catch (RuntimeException notAllowed) { return false; }
    }

    static void stop(Context c) { c.stopService(new Intent(c, BrightnessService.class)); }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        try {
            startForegroundNow();
            if (!canWrite(this) || !hasSensor(this)) { stopSelf(); return START_NOT_STICKY; }
            if (instance == null) {
                instance = this;
                prefs = prefs(this);
                curve = BrightnessCurve.parse(prefs.getString(CURVE, null));
                sensors = getSystemService(SensorManager.class);
                power = getSystemService(PowerManager.class);
                originalMode = readMode();
                if (!BrightnessSafety.validMode(originalMode) || sensors == null || power == null)
                    throw new IllegalStateException("Brightness state unavailable");
                lastSet = -1; lux = -1f;
                if (originalMode == BrightnessSafety.AUTOMATIC) {
                    attemptedModeSwitch = true;
                    if (!Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) || readMode() != BrightnessSafety.MANUAL)
                        throw new IllegalStateException("Cannot switch to manual brightness");
                }
                getContentResolver().registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, observer);
                brightnessRegistered = true;
                getContentResolver().registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, modeObserver);
                modeRegistered = true;
                IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
                f.addAction(Intent.ACTION_SCREEN_OFF);
                registerReceiver(screen, f);
                screenRegistered = true;
                if (power.isInteractive() && !listen()) throw new IllegalStateException("Light sensor registration failed");
                running = true;
            }
        } catch (RuntimeException failure) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private int readMode() {
        try { return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE); }
        catch (Settings.SettingNotFoundException | RuntimeException failure) { return BrightnessSafety.UNKNOWN; }
    }
    private boolean listen() {
        if (listening) return true;
        if (sensors == null) return false;
        Sensor s = sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        if (s != null) listening = sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL);
        return listening;
    }

    private void unlisten() {
        if (!listening) return;
        sensors.unregisterListener(this);
        listening = false;
    }

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                smooth = -1f; lastUsedLux = -1f; lastApply = 0L;
                try { if (!listen()) stopSelf(); } catch (RuntimeException failure) { stopSelf(); }
            } else { handler.removeCallbacks(learn); unlisten(); }
        }
    };

    @Override public void onSensorChanged(SensorEvent e) {
        if (!running || !listening || e == null || e.values.length == 0 || !BrightnessSafety.validLux(e.values[0])) return;
        float v = e.values[0];
        smooth = smooth < 0 ? v : smooth + 0.3f * (v - smooth);
        lux = smooth;
        long now = SystemClock.elapsedRealtime();
        if (now - lastApply < 1000) return;
        if (!canWrite(this) || readMode() != BrightnessSafety.MANUAL) { stopSelf(); return; }
        // only move when the light really changed, so the screen does not flicker
        if (lastUsedLux >= 0 && Math.abs(Math.log1p(smooth) - Math.log1p(lastUsedLux)) < 0.15) return;
        lastApply = now;
        lastUsedLux = smooth;
        int b = curve.brightness(smooth, scale(this));
        if (b == lastSet) return;
        try {
            if (Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, b)) lastSet = b;
            else stopSelf();
        } catch (RuntimeException denied) { stopSelf(); }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private final Runnable learn = () -> {
        if (!running || !listening || !BrightnessSafety.validLux(smooth) || lastSet < 0) return;
        if (!canWrite(this) || readMode() != BrightnessSafety.MANUAL) { stopSelf(); return; }
        int v;
        try { v = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS); }
        catch (Settings.SettingNotFoundException | RuntimeException e) { return; }
        if (!BrightnessSafety.validBrightness(v) || Math.abs(v - lastSet) <= 1) return;
        curve.learn(smooth, v, scale(this));
        prefs.edit().putString(CURVE, curve.text()).apply();
        lastSet = v;
    };

    // a change we did not make is the user moving the slider; wait until they stop, then learn from it
    private final ContentObserver observer = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            handler.removeCallbacks(learn);
            handler.postDelayed(learn, 1200);
        }
    };

    private final ContentObserver modeObserver = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            if (readMode() != BrightnessSafety.MANUAL) stopSelf();
        }
    };

    private void startForegroundNow() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("bright", getString(R.string.bri_title), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, BrightnessActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 2, new Intent(this, BrightnessService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "bright")
                .setSmallIcon(R.drawable.ic_dim).setContentTitle(getString(R.string.bri_notif_title))
                .setContentText(getString(R.string.bri_notif_text)).setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.dim_notif_off), off).build()).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(8, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(8, n);
    }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (instance == this) {
            try { unlisten(); } catch (RuntimeException ignored) { }
            if (screenRegistered) try { unregisterReceiver(screen); } catch (RuntimeException ignored) { }
            if (brightnessRegistered) try { getContentResolver().unregisterContentObserver(observer); } catch (RuntimeException ignored) { }
            if (modeRegistered) try { getContentResolver().unregisterContentObserver(modeObserver); } catch (RuntimeException ignored) { }
            // Only undo our own mode switch; never override a user who already changed it back.
            try {
                if (canWrite(this) && BrightnessSafety.shouldRestore(originalMode, readMode(), attemptedModeSwitch))
                    Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
            } catch (RuntimeException ignored) { }
            instance = null;
        }
        lastSet = -1; lux = -1f;
        super.onDestroy();
    }
}
