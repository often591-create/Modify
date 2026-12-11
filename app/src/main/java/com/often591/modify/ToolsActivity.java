package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Display;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public class ToolsActivity extends Activity {
    private static final int SAVE = 42, NOTIFICATIONS = 43;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView captureStatus,inputStatus;
    private ProgressBar progress;
    private Button screenshot,record,stop;
    private int pendingSeconds = -1;
    private boolean foreground,inputPending;
    private volatile int inputGeneration;
    private final Runnable poll = new Runnable() {
        @Override public void run() { if (foreground) { renderCapture(); handler.postDelayed(this,500); } }
    };
    private Runnable delayedInput;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("截图、录屏与操作");
        if (saved != null) pendingSeconds = saved.getInt("capture_seconds",-1);
        LinearLayout box = Ui.page(this);
        Ui.text(box,"截图与录屏",22);
        Ui.text(box,"选择保存位置后有 3 秒准备时间。录屏可切换到其他应用，并通过通知或此页停止；最长 180 秒，不录制音频。系统保护的窗口可能为空白。",14);
        screenshot = Ui.button(box,"保存 PNG 截图",v -> chooseDestination(0));
        record = Ui.button(box,"录制 MP4",v -> recordingOptions());
        captureStatus = Ui.text(box,"",15);
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); box.addView(progress);
        stop = Ui.button(box,"停止录屏并保存",v -> stopRecording());
        Ui.button(box,"录屏通知设置",v -> notificationSettings());
        Ui.text(box,"模拟点击与滑动",22);
        Ui.text(box,"使用当前主屏幕的坐标。确认后倒计时 3 秒，可切换到目标画面；仅执行一次，不循环。坐标或屏幕方向变化时会拒绝执行。",14);
        Ui.button(box,"单次点击",v -> input(false));
        Ui.button(box,"单次滑动",v -> input(true));
        Ui.button(box,"取消尚未执行的操作",v -> cancelInput());
        inputStatus = Ui.text(box,"",15);
    }

    @Override protected void onResume() { super.onResume(); foreground = true; Shell.connect(); handler.post(poll); }
    @Override protected void onPause() { foreground = false; handler.removeCallbacks(poll); super.onPause(); }
    @Override protected void onDestroy() { cancelInput(); handler.removeCallbacksAndMessages(null); super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle saved) { saved.putInt("capture_seconds",pendingSeconds); super.onSaveInstanceState(saved); }
    @Override public void onBackPressed() { cancelInput(); super.onBackPressed(); }

    private void renderCapture() {
        CaptureService.Status state = CaptureService.status();
        captureStatus.setText(state.message);
        screenshot.setEnabled(!state.active); record.setEnabled(!state.active);
        stop.setEnabled(state.active && state.seconds > 0);
        progress.setVisibility(state.active ? View.VISIBLE : View.GONE);
        if (state.active && state.seconds > 0 && state.started > 0) {
            long elapsed = Math.max(0,(SystemClock.elapsedRealtime()-state.started)/1000);
            progress.setIndeterminate(elapsed >= state.seconds);
            progress.setMax(state.seconds); progress.setProgress((int)Math.min(elapsed,state.seconds));
            if (elapsed < state.seconds && !state.message.contains("停止"))
                captureStatus.setText(state.message + "\n已录制约 " + elapsed + " / " + state.seconds + " 秒");
        } else progress.setIndeterminate(true);
    }

    private boolean connected() {
        if (!ChangeLog.primaryUser()) { message("不支持当前用户","此功能仅支持主用户（用户 0）。"); return false; }
        if (!Shell.ready()) { message("Shizuku 未就绪","请先在首页启动并授权 Shizuku。"); return false; }
        return true;
    }

    private void recordingOptions() {
        if (!connected()) return;
        EditText seconds = number("1–180 秒",30);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("录屏时长")
                .setMessage("选择保存位置并确认开始后录制，达到时长自动停止；也可提前停止。")
                .setView(seconds).setPositiveButton("选择保存位置",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int duration = integer(seconds);
            if (!CapturePolicy.seconds(duration)) { seconds.setError("请输入 1–180 秒"); return; }
            dialog.dismiss(); chooseDestination(duration);
        })); dialog.show();
    }

    private void chooseDestination(int seconds) {
        if (!connected() || CaptureService.status().active) return;
        pendingSeconds = seconds;
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(seconds == 0 ? "image/png" : "video/mp4")
                .putExtra(Intent.EXTRA_TITLE,"Modify-"+stamp+(seconds == 0 ? ".png" : ".mp4"));
        try { startActivityForResult(intent,SAVE); }
        catch (RuntimeException e) { pendingSeconds=-1; message("无法选择保存位置",String.valueOf(e.getMessage())); }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != SAVE) return;
        final int seconds = pendingSeconds; pendingSeconds = -1;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (seconds != 0 && !CapturePolicy.seconds(seconds)) { message("请重新选择","页面重建后捕获参数已失效。"); return; }
        final Uri destination = data.getData();
        if (!"content".equals(destination.getScheme())) { message("无效目标","请选择系统文档保存器中的位置。"); return; }
        new AlertDialog.Builder(this).setTitle(seconds == 0 ? "开始截图？" : "开始录屏？")
                .setMessage("开始后有 3 秒准备时间，可切换到其他应用。"
                        + (seconds == 0 ? "截图将保存到刚才选择的位置。" : "最多录制 "+seconds+" 秒；回此页或用通知停止。"))
                .setPositiveButton("开始",(d,w) -> startCapture(destination,seconds))
                .setNegativeButton("取消",null).show();
    }

    private void startCapture(Uri destination,int seconds) {
        if (!connected() || CaptureService.status().active) return;
        String token = UUID.randomUUID().toString().replace("-","");
        Intent intent = new Intent(this,CaptureService.class).setAction(CaptureService.START).setData(destination)
                .putExtra("seconds",seconds).putExtra("token",token);
        try {
            startForegroundService(intent);
            captureStatus.setText("正在准备，3 秒后开始…");
            if (seconds > 0 && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                captureStatus.append("\n通知未开启，请回此页停止或等待定时结束。");
        } catch (RuntimeException e) { message("无法开始捕获",String.valueOf(e.getMessage())); }
    }

    private void stopRecording() {
        CaptureService.Status status = CaptureService.status();
        if (!status.active || status.seconds <= 0) return;
        try { startService(new Intent(this,CaptureService.class).setAction(CaptureService.STOP).putExtra("token",status.token)); }
        catch (RuntimeException e) { message("停止请求失败",String.valueOf(e.getMessage())); }
    }

    private void notificationSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},NOTIFICATIONS);
            else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        } catch (RuntimeException e) { message("无法打开通知设置",String.valueOf(e.getMessage())); }
    }

    private void input(boolean swipe) {
        if (!connected() || inputPending) return;
        if (CaptureService.status().active) { message("请先结束捕获","截图/录屏正在执行，请结束后再模拟操作。"); return; }
        final Point screen;
        final int rotation;
        try { screen = displaySize(getApplicationContext()); rotation = displayRotation(getApplicationContext()); }
        catch (RuntimeException e) { message("无法读取屏幕",String.valueOf(e.getMessage())); return; }
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        Ui.text(form,"当前坐标范围：X 0–"+(screen.x-1)+"，Y 0–"+(screen.y-1),14);
        EditText x1 = number("起点 X",screen.x/2), y1 = number("起点 Y",screen.y/2);
        form.addView(x1); form.addView(y1);
        EditText x2 = number("终点 X",screen.x/2), y2 = number("终点 Y",screen.y/3), duration = number("滑动时长（50–10000 毫秒）",300);
        if (swipe) { form.addView(x2); form.addView(y2); form.addView(duration); }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(swipe ? "单次滑动" : "单次点击")
                .setView(form).setMessage("确认后等待 3 秒执行一次。请自行切换到目标画面，避免在支付、授权等敏感界面误操作。")
                .setPositiveButton("确认，3 秒后执行",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int sx=integer(x1),sy=integer(y1),ex=integer(x2),ey=integer(y2),ms=integer(duration);
            if (!CapturePolicy.coordinate(sx,screen.x) || !CapturePolicy.coordinate(sy,screen.y)) { x1.setError("起点坐标超出范围"); return; }
            if (swipe && (!CapturePolicy.coordinate(ex,screen.x) || !CapturePolicy.coordinate(ey,screen.y)
                    || !CapturePolicy.swipeDuration(ms))) { x2.setError("终点坐标或滑动时长超出范围"); return; }
            dialog.dismiss(); inputPending=true; inputStatus.setText("3 秒后执行一次，可点击取消。");
            final int token = ++inputGeneration;
            final long deadline = SystemClock.elapsedRealtime()+8000;
            delayedInput = () -> {
                delayedInput=null;
                Context context = getApplicationContext();
                ChangeLog.apply(context,swipe ? "单次滑动" : "单次点击","@tool:input",() -> {
                    if (token != inputGeneration || SystemClock.elapsedRealtime()>deadline) throw new IllegalStateException("操作已取消或等待过久，未发送点击/滑动");
                    Point now = displaySize(context);
                    if (now.x != screen.x || now.y != screen.y || displayRotation(context) != rotation)
                        throw new IllegalStateException("屏幕尺寸或方向已变化，已取消");
                    String[] command = swipe ? new String[]{"input","touchscreen","swipe",String.valueOf(sx),String.valueOf(sy),String.valueOf(ex),String.valueOf(ey),String.valueOf(ms)}
                            : new String[]{"input","touchscreen","tap",String.valueOf(sx),String.valueOf(sy)};
                    return new ChangeLog.Plan(() -> {
                        if (token != inputGeneration || SystemClock.elapsedRealtime()>deadline)
                            return new Shell.Result(false,"操作已取消或等待过久，未执行");
                        return Shell.runNow(command);
                    },null);
                },result -> {
                    if (!isFinishing() && !isDestroyed() && token == inputGeneration) {
                        inputPending=false;
                        inputStatus.setText(result.ok ? "已执行一次；操作结果不可自动撤销。" : "未确认完成："+result.output);
                    }
                });
            };
            handler.postDelayed(delayedInput,3000);
        })); dialog.show();
    }

    private static Point displaySize(Context context) {
        DisplayManager manager = (DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) throw new IllegalStateException("主屏幕不可用");
        Point point = new Point(); display.getRealSize(point);
        if (!CapturePolicy.coordinate(0,point.x) || !CapturePolicy.coordinate(0,point.y)) throw new IllegalStateException("屏幕尺寸不受支持");
        return point;
    }
    private static int displayRotation(Context context) {
        DisplayManager manager = (DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) throw new IllegalStateException("主屏幕不可用");
        return display.getRotation();
    }
    private EditText number(String hint,int value) {
        EditText edit = new EditText(this); edit.setSingleLine(); edit.setInputType(InputType.TYPE_CLASS_NUMBER);
        edit.setHint(hint); edit.setText(String.valueOf(value)); edit.setSelectAllOnFocus(true); return edit;
    }
    private static int integer(EditText value) {
        try { return Integer.parseInt(value.getText().toString()); } catch (NumberFormatException e) { return -1; }
    }
    private void cancelInput() {
        ++inputGeneration;
        if (delayedInput != null) handler.removeCallbacks(delayedInput);
        delayedInput=null;
        if (inputPending && inputStatus != null) inputStatus.setText("待执行操作已取消。");
        inputPending=false;
    }
    private void message(String title,String text) {
        if (isDestroyed() || isFinishing()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("知道了",null).show();
    }
}
