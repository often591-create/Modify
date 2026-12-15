package com.often591.modify;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;

/** Draws a black, touch-through layer over the whole screen so it can get darker than the system's lowest brightness. */
public final class DimService extends Service {
    static volatile boolean running;
    private static DimService instance;
    private static final String PREFS = "dim", LEVEL = "level", STOP = "stop";
    // Android blocks taps through an overlay that is more than 80% opaque, so the layer never goes past that.
    private static final float MIN_ALPHA = 0.12f, MAX_ALPHA = 0.80f;

    private WindowManager windowManager;
    private View layer;

    static boolean canDraw(Context c) { return Settings.canDrawOverlays(c); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, MODE_PRIVATE); }

    /** Strength 0..100, higher is darker. */
    static int level(Context c) { return Math.max(0, Math.min(100, prefs(c).getInt(LEVEL, 60))); }

    static void setLevel(Context c, int level) {
        prefs(c).edit().putInt(LEVEL, Math.max(0, Math.min(100, level))).apply();
        DimService s = instance;
        if (s != null) s.apply();
    }

    /** @return false when the layer could not be started. */
    static boolean start(Context c) {
        if (!canDraw(c)) return false;
        try { c.startForegroundService(new Intent(c, DimService.class)); return true; }
        catch (RuntimeException notAllowed) { return false; }
    }

    static void stop(Context c) { c.stopService(new Intent(c, DimService.class)); }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        startForegroundNow();
        if (!canDraw(this)) { stopSelf(); return START_NOT_STICKY; }
        if (layer == null) {
            windowManager = getSystemService(WindowManager.class);
            layer = new View(this);
            layer.setBackgroundColor(Color.BLACK);
            try { windowManager.addView(layer, params()); }
            catch (RuntimeException denied) { layer = null; stopSelf(); return START_NOT_STICKY; }
        }
        instance = this;
        running = true;
        apply();
        return START_NOT_STICKY;
    }

    private WindowManager.LayoutParams params() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.alpha = alpha();
        return p;
    }

    private float alpha() { return MIN_ALPHA + (MAX_ALPHA - MIN_ALPHA) * level(this) / 100f; }

    private void apply() {
        if (layer == null) return;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) layer.getLayoutParams();
        p.alpha = alpha();
        try { windowManager.updateViewLayout(layer, p); } catch (RuntimeException ignored) { }
    }

    private void startForegroundNow() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("dim", getString(R.string.dim_title), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, ExtraDimActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 1, new Intent(this, DimService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "dim")
                .setSmallIcon(R.drawable.ic_dim).setContentTitle(getString(R.string.dim_notif_title))
                .setContentText(getString(R.string.dim_notif_text)).setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.dim_notif_off), off).build()).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(7, n);
    }

    @Override public void onDestroy() {
        if (layer != null) { try { windowManager.removeView(layer); } catch (RuntimeException ignored) { } layer = null; }
        running = false;
        instance = null;
        super.onDestroy();
    }
}
