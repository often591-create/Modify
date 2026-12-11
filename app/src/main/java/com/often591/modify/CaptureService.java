package com.often591.modify;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

/** User-started, visible, bounded capture. Switching apps does not stop an intentional recording. */
public class CaptureService extends Service {
    static final String START = "com.often591.modify.CAPTURE_START";
    static final String STOP = "com.often591.modify.CAPTURE_STOP";
    private static final int NOTIFICATION = 410;
    private static final String CHANNEL = "modify_capture";
    static final class Status {
        final boolean active;
        final String token,message;
        final int seconds;
        final long started;
        Status(boolean active,String token,String message,int seconds,long started) {
            this.active=active; this.token=token; this.message=message; this.seconds=seconds; this.started=started;
        }
    }
    private static volatile Status state = new Status(false,"","尚未开始",0,0);
    private static final Object STATE_LOCK=new Object();
    static Status status() { return state; }
    private static void begin(Status value) { synchronized (STATE_LOCK) { state=value; } }
    private static boolean publish(String token,Status value) {
        synchronized (STATE_LOCK) {
            if (!token.equals(state.token)) return false;
            state=value; return true;
        }
    }
    private static boolean publishStarting(String token,Status value) {
        synchronized (STATE_LOCK) {
            if (!state.active || !token.equals(state.token)) return false;
            state=value; return true;
        }
    }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean cancelled;
    private volatile boolean destroyed;
    private String currentToken;
    private int seconds;
    private boolean working;
    private boolean foregroundStarted;
    private long startDeadline;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!working) return;
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.notify(NOTIFICATION,notification());
            handler.postDelayed(this,1000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null) throw new IllegalStateException("系统通知服务不可用");
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"用户发起的截图与录屏",NotificationManager.IMPORTANCE_LOW));
            startForeground(NOTIFICATION,notification());
            foregroundStarted = true;
        } catch (RuntimeException e) {
            begin(new Status(false,"","无法启动捕获进度服务："+e.getClass().getSimpleName()+"；请保持 Modify 在前台后重试。",0,0));
            stopSelf();
        }
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if (!foregroundStarted) { stopSelf(); return START_NOT_STICKY; }
        if (intent == null) { if (!working) stopSelf(); return START_NOT_STICKY; }
        if (STOP.equals(intent.getAction())) {
            if (working && currentToken != null && currentToken.equals(intent.getStringExtra("token"))) requestStop();
            if (!working) stopSelf();
            return START_NOT_STICKY;
        }
        if (!START.equals(intent.getAction()) || working) { if (!working) stopSelf(); return START_NOT_STICKY; }
        String token = intent.getStringExtra("token");
        Uri destination = intent.getData(); int length = intent.getIntExtra("seconds",-1);
        if (!CapturePolicy.token(token) || destination == null || !"content".equals(destination.getScheme())
                || length != 0 && !CapturePolicy.seconds(length)) {
            begin(new Status(false,"","保存目标或录制参数无效",0,0)); stopSelf(); return START_NOT_STICKY;
        }
        currentToken = token; seconds = length; working = true; cancelled = false;
        startDeadline = SystemClock.elapsedRealtime()+15000;
        begin(new Status(true,token,"3 秒后开始，可以切换到要捕获的画面",length,0));
        handler.post(ticker);
        handler.postDelayed(() -> executeCapture(token,destination,length),3000);
        return START_NOT_STICKY;
    }

    private void executeCapture(String token,Uri destination,int length) {
        if (!working || !token.equals(currentToken)) return;
        String title = length == 0 ? "保存截图" : "录屏（最多 " + length + " 秒）";
        ChangeLog.apply(getApplicationContext(),title,"@tool:capture",() -> {
            if (cancelled || destroyed) throw new IllegalStateException("已取消，未开始捕获");
            if (SystemClock.elapsedRealtime() > startDeadline) throw new IllegalStateException("系统任务队列繁忙，准备时间已过；请重新开始捕获");
            return new ChangeLog.Plan(() -> {
                if (cancelled || destroyed) return new Shell.Result(false,"已取消，未开始捕获");
                if (SystemClock.elapsedRealtime() > startDeadline) return new Shell.Result(false,"准备时间已过，未开始捕获");
                if (!publishStarting(token,new Status(true,token,length == 0 ? "正在截图并保存…" : "正在录屏，可以切换到其他应用",length,SystemClock.elapsedRealtime())))
                    return new Shell.Result(false,"本次捕获已被新的任务替换，未开始");
                return Shell.captureNow(getApplicationContext(),destination,length,token);
            },null);
        },result -> {
            if (!token.equals(currentToken)) return;
            working = false; handler.removeCallbacks(ticker);
            publish(token,new Status(false,token,result.ok ? result.output : "未确认完成："+result.output,length,0));
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
        });
    }

    private Notification notification() {
        Status current = state;
        Intent show = new Intent(this,ToolsActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent view = PendingIntent.getActivity(this,NOTIFICATION,show,PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = working && seconds > 0 ? "Modify 正在录屏" : "Modify 正在处理截图/录屏";
        String text = working ? current.message : "准备用户请求的捕获任务";
        if (working && seconds > 0 && current.started > 0) {
            long elapsed = Math.max(0,(SystemClock.elapsedRealtime()-current.started)/1000);
            text = cancelled ? "正在停止并保存…" : elapsed < seconds ? "已录制 " + elapsed + " 秒 / 最多 " + seconds + " 秒" : "正在封装并保存 MP4…";
        }
        Notification.Builder builder = new Notification.Builder(this,CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle(title).setContentText(text)
                .setContentIntent(view).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE);
        if (working && seconds > 0 && currentToken != null) {
            Intent stop = new Intent(this,CaptureService.class).setAction(STOP).putExtra("token",currentToken);
            PendingIntent action = PendingIntent.getService(this,NOTIFICATION,stop,PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(null,"停止录屏",action).build());
        }
        return builder.build();
    }

    private void requestStop() {
        if (!working || cancelled) return;
        cancelled = true;
        Status previous = state;
        publish(currentToken,new Status(true,currentToken,"正在停止并保存…",seconds,previous.started));
        final String token = currentToken;
        if (seconds > 0) new Thread(() -> Shell.stopCaptureNow(token),"modify-capture-stop").start();
    }

    @Override public void onTaskRemoved(Intent rootIntent) { requestStop(); super.onTaskRemoved(rootIntent); }
    @Override public void onDestroy() {
        destroyed = true;
        if (working) requestStop();
        working = false;
        if (currentToken != null && currentToken.equals(state.token) && state.active)
            publish(currentToken,new Status(false,currentToken,"捕获服务已结束；请在改动记录中检查本次结果。",seconds,0));
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
