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
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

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
        super.onCreate(saved); setTitle(S.get(R.string.tools_0));
        if (saved != null) pendingSeconds = saved.getInt("capture_seconds",-1);
        LinearLayout box = Ui.page(this);
        Ui.text(box,S.get(R.string.tools_1),22);
        Ui.text(box,S.get(R.string.tools_2),14);
        screenshot = Ui.button(box,S.get(R.string.tools_3),v -> chooseDestination(0));
        record = Ui.button(box,S.get(R.string.tools_4),v -> recordingOptions());
        captureStatus = Ui.text(box,"",15);
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); box.addView(progress);
        stop = Ui.button(box,S.get(R.string.tools_5),v -> stopRecording());
        Ui.button(box,S.get(R.string.tools_6),v -> notificationSettings());
        Ui.text(box,S.get(R.string.tools_7),22);
        Ui.text(box,S.get(R.string.tools_8),14);
        Ui.button(box,S.get(R.string.tools_9),v -> input(false));
        Ui.button(box,S.get(R.string.tools_10),v -> input(true));
        Ui.button(box,S.get(R.string.tools_11),v -> cancelInput());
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
                captureStatus.setText(S.get(R.string.tools_12, state.message, elapsed, state.seconds));
        } else progress.setIndeterminate(true);
    }

    private boolean connected() {
        if (!ChangeLog.primaryUser()) { message(S.get(R.string.tools_13),S.get(R.string.tools_14)); return false; }
        if (!Shell.ready()) { message(S.get(R.string.tools_15),S.get(R.string.tools_16)); return false; }
        return true;
    }

    private void recordingOptions() {
        if (!connected()) return;
        EditText seconds = number(S.get(R.string.tools_17),30);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(S.get(R.string.tools_18))
                .setMessage(S.get(R.string.tools_19))
                .setView(seconds).setPositiveButton(S.get(R.string.tools_20),null).setNegativeButton(S.get(R.string.tools_21),null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int duration = integer(seconds);
            if (!CapturePolicy.seconds(duration)) { seconds.setError(S.get(R.string.tools_22)); return; }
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
        catch (RuntimeException e) { pendingSeconds=-1; message(S.get(R.string.tools_23),String.valueOf(e.getMessage())); }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != SAVE) return;
        final int seconds = pendingSeconds; pendingSeconds = -1;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (seconds != 0 && !CapturePolicy.seconds(seconds)) { message(S.get(R.string.tools_24),S.get(R.string.tools_25)); return; }
        final Uri destination = data.getData();
        if (!"content".equals(destination.getScheme())) { message(S.get(R.string.tools_26),S.get(R.string.tools_27)); return; }
        new AlertDialog.Builder(this).setTitle(seconds == 0 ? S.get(R.string.tools_28) : S.get(R.string.tools_29))
                .setMessage(S.get(R.string.tools_30, (seconds == 0 ? S.get(R.string.tools_31) : S.get(R.string.tools_32, seconds))))
                .setPositiveButton(S.get(R.string.tools_33),(d,w) -> startCapture(destination,seconds))
                .setNegativeButton(S.get(R.string.tools_21),null).show();
    }

    private void startCapture(Uri destination,int seconds) {
        if (!connected() || CaptureService.status().active) return;
        String token = UUID.randomUUID().toString().replace("-","");
        Intent intent = new Intent(this,CaptureService.class).setAction(CaptureService.START).setData(destination)
                .putExtra("seconds",seconds).putExtra("token",token);
        try {
            startForegroundService(intent);
            captureStatus.setText(S.get(R.string.tools_34));
            if (seconds > 0 && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                captureStatus.append(S.get(R.string.tools_35));
        } catch (RuntimeException e) { message(S.get(R.string.tools_36),String.valueOf(e.getMessage())); }
    }

    private void stopRecording() {
        CaptureService.Status status = CaptureService.status();
        if (!status.active || status.seconds <= 0) return;
        try { startService(new Intent(this,CaptureService.class).setAction(CaptureService.STOP).putExtra("token",status.token)); }
        catch (RuntimeException e) { message(S.get(R.string.tools_37),String.valueOf(e.getMessage())); }
    }

    private void notificationSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},NOTIFICATIONS);
            else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        } catch (RuntimeException e) { message(S.get(R.string.tools_38),String.valueOf(e.getMessage())); }
    }

    private void input(boolean swipe) {
        if (!connected() || inputPending) return;
        if (CaptureService.status().active) { message(S.get(R.string.tools_39),S.get(R.string.tools_40)); return; }
        final Point screen;
        final int rotation;
        try { screen = displaySize(getApplicationContext()); rotation = displayRotation(getApplicationContext()); }
        catch (RuntimeException e) { message(S.get(R.string.tools_41),String.valueOf(e.getMessage())); return; }
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        Ui.text(form,S.get(R.string.tools_42, (screen.x-1), (screen.y-1)),14);
        EditText x1 = number(S.get(R.string.tools_43),screen.x/2), y1 = number(S.get(R.string.tools_44),screen.y/2);
        form.addView(x1); form.addView(y1);
        EditText x2 = number(S.get(R.string.tools_45),screen.x/2), y2 = number(S.get(R.string.tools_46),screen.y/3), duration = number(S.get(R.string.tools_47),300);
        if (swipe) { form.addView(x2); form.addView(y2); form.addView(duration); }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(swipe ? S.get(R.string.tools_10) : S.get(R.string.tools_9))
                .setView(form).setMessage(S.get(R.string.tools_48))
                .setPositiveButton(S.get(R.string.tools_49),null).setNegativeButton(S.get(R.string.tools_21),null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int sx=integer(x1),sy=integer(y1),ex=integer(x2),ey=integer(y2),ms=integer(duration);
            if (!CapturePolicy.coordinate(sx,screen.x) || !CapturePolicy.coordinate(sy,screen.y)) { x1.setError(S.get(R.string.tools_50)); return; }
            if (swipe && (!CapturePolicy.coordinate(ex,screen.x) || !CapturePolicy.coordinate(ey,screen.y)
                    || !CapturePolicy.swipeDuration(ms))) { x2.setError(S.get(R.string.tools_51)); return; }
            dialog.dismiss(); inputPending=true; inputStatus.setText(S.get(R.string.tools_52));
            final int token = ++inputGeneration;
            final long deadline = SystemClock.elapsedRealtime()+8000;
            delayedInput = () -> {
                delayedInput=null;
                Context context = getApplicationContext();
                ChangeLog.apply(context,swipe ? S.get(R.string.tools_10) : S.get(R.string.tools_9),"@tool:input",() -> {
                    if (token != inputGeneration || SystemClock.elapsedRealtime()>deadline) throw new IllegalStateException(S.get(R.string.tools_53));
                    Point now = displaySize(context);
                    if (now.x != screen.x || now.y != screen.y || displayRotation(context) != rotation)
                        throw new IllegalStateException(S.get(R.string.tools_54));
                    String[] command = swipe ? new String[]{"input","touchscreen","swipe",String.valueOf(sx),String.valueOf(sy),String.valueOf(ex),String.valueOf(ey),String.valueOf(ms)}
                            : new String[]{"input","touchscreen","tap",String.valueOf(sx),String.valueOf(sy)};
                    return new ChangeLog.Plan(() -> {
                        if (token != inputGeneration || SystemClock.elapsedRealtime()>deadline)
                            return new Shell.Result(false,S.get(R.string.tools_55));
                        return Shell.runNow(command);
                    },null);
                },result -> {
                    if (!isFinishing() && !isDestroyed() && token == inputGeneration) {
                        inputPending=false;
                        inputStatus.setText(result.ok ? S.get(R.string.tools_56) : S.get(R.string.tools_57, result.output));
                    }
                });
            };
            handler.postDelayed(delayedInput,3000);
        })); dialog.show();
    }

    private static Point displaySize(Context context) {
        DisplayManager manager = (DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) throw new IllegalStateException(S.get(R.string.tools_58));
        Point point = new Point(); display.getRealSize(point);
        if (!CapturePolicy.coordinate(0,point.x) || !CapturePolicy.coordinate(0,point.y)) throw new IllegalStateException(S.get(R.string.tools_59));
        return point;
    }
    private static int displayRotation(Context context) {
        DisplayManager manager = (DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) throw new IllegalStateException(S.get(R.string.tools_58));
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
        if (inputPending && inputStatus != null) inputStatus.setText(S.get(R.string.tools_60));
        inputPending=false;
    }
    private void message(String title,String text) {
        if (isDestroyed() || isFinishing()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton(S.get(R.string.tools_61),null).show();
    }
}
