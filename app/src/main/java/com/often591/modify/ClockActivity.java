package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Full-screen landscape digital clock. Works offline, sends nothing, keeps the screen on while open. */
public final class ClockActivity extends Activity {
    private static final String PREFS = "clock", KEY_24H = "h24", KEY_SECONDS = "seconds";
    private TextView time, date;
    private boolean h24, seconds;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 1000 - System.currentTimeMillis() % 1000);
        }
    };

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.mod_clock_t);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        h24 = p.getBoolean(KEY_24H, true);
        seconds = p.getBoolean(KEY_SECONDS, true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(24, 24, 24, 24);
        box.setBackgroundColor(0xFF0A0A0A);
        time = new TextView(this);
        time.setTextColor(Color.WHITE);
        time.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        time.setFontFeatureSettings("tnum");
        time.setGravity(Gravity.CENTER);
        time.setIncludeFontPadding(false);
        time.setMaxLines(1);
        time.setAutoSizeTextTypeUniformWithConfiguration(24, 600, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
        date = new TextView(this);
        date.setTextColor(Color.WHITE);
        date.setGravity(Gravity.CENTER);
        date.setIncludeFontPadding(false);
        date.setMaxLines(1);
        date.setAutoSizeTextTypeUniformWithConfiguration(12, 200, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
        // the digits take the whole width of the screen, the date sits below them
        box.addView(time, new LinearLayout.LayoutParams(-1, 0, 3f));
        box.addView(date, new LinearLayout.LayoutParams(-1, 0, 1f));
        box.setOnClickListener(v -> toggle(KEY_24H));
        box.setOnLongClickListener(v -> { toggle(KEY_SECONDS); return true; });
        setContentView(box);
        render();
    }

    private void toggle(String key) {
        if (KEY_24H.equals(key)) h24 = !h24; else seconds = !seconds;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_24H, h24).putBoolean(KEY_SECONDS, seconds).apply();
        render();
    }

    private void render() {
        String pattern = (h24 ? "HH:mm" : "hh:mm") + (seconds ? ":ss" : "") + (h24 ? "" : " a");
        Date now = new Date();
        time.setText(new SimpleDateFormat(pattern, Locale.getDefault()).format(now));
        date.setText(DateFormat.getDateInstance(DateFormat.FULL, Locale.getDefault()).format(now));
    }

    @Override protected void onResume() {
        super.onResume();
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        handler.post(tick);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
