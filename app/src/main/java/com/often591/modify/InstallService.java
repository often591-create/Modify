package com.often591.modify;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

/** Keeps a user-started local file/import job alive, with visible progress and cancellation. */
public class InstallService extends Service {
    private InstallWork work;
    private boolean foregroundStarted;
    private final Runnable observer = this::refresh;
    static String begin(Context context) {
        try { context.startForegroundService(new Intent(context, InstallService.class)); return null; }
        catch (RuntimeException e) { return e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()); }
    }
    @Override public void onCreate() {
        super.onCreate();
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null) throw new IllegalStateException("系统通知服务不可用");
            manager.createNotificationChannel(new NotificationChannel("installer", "安装与解压进度", NotificationManager.IMPORTANCE_LOW));
            startForeground(101, notification("准备处理", 0, -1));
            foregroundStarted = true;
        } catch (RuntimeException e) {
            InstallWork current = InstallWork.current();
            if (current != null) current.foregroundFailed(e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
            stopSelf();
        }
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (!foregroundStarted) { stopSelf(); return START_NOT_STICKY; }
        if (work != null) work.unlisten(observer);
        work = InstallWork.current();
        if (work != null) { work.listen(observer); if (intent != null && "cancel".equals(intent.getAction())) work.cancel(); }
        refresh(); return START_NOT_STICKY;
    }
    private Notification notification(String text, long done, long total) {
        PendingIntent open = PendingIntent.getActivity(this, 101, new Intent(this, InstallActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cancel = PendingIntent.getService(this, 102, new Intent(this, InstallService.class).setAction("cancel"), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "installer").setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Modify 安装器").setContentText(text).setContentIntent(open).setOngoing(true)
                .setProgress(100, total > 0 ? (int)Math.min(100, done * 100.0 / total) : 0, total <= 0 || text.contains("提交"))
                .addAction(new Notification.Action.Builder(null, "停止", cancel).build()).build();
    }
    private void refresh() {
        if (work == null || !work.busy()) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return; }
        // The foreground notification was already posted by onCreate. A rejected progress
        // refresh must not crash the process in the middle of a package install.
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.notify(101, notification(work.stage, work.done, work.total));
        } catch (RuntimeException unavailable) { /* in-app progress remains available */ }
    }
    @Override public void onDestroy() { if (work != null) work.unlisten(observer); super.onDestroy(); }
    @Override public void onTimeout(int startId, int foregroundServiceType) {
        if (work != null) work.cancel(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
