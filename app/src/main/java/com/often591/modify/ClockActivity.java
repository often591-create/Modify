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
    private boolean showDate,stayAwake,shift;
    private int palette;
    private static final int[] COLORS={Color.WHITE,0xff95ceff,0xff7cebc0,0xffffc760,0xffb04d47};
    private SimpleDateFormat format;
    private DateFormat calendar;
    private String lastDay="";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            long period=seconds?1000L:60000L;
            handler.postDelayed(this, period - System.currentTimeMillis() % period);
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
        showDate=p.getBoolean("date",true);stayAwake=p.getBoolean("awake",true);
        shift=p.getBoolean("shift",false);palette=p.getInt("palette",0);
        if(palette<0||palette>=COLORS.length)palette=0;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Desk.pad(box,26,16);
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
        android.widget.FrameLayout root=new android.widget.FrameLayout(this);
        root.addView(box);
        android.widget.ImageButton options=new android.widget.ImageButton(this);
        options.setImageResource(R.drawable.desk_settings);options.setColorFilter(0xffa3a6b2);
        options.setContentDescription(getString(R.string.desk_options));options.setTag("clock.settings");
        Desk.surface(options,Color.TRANSPARENT,24,false);Motion.press(options);
        options.setOnClickListener(v->options());
        int side=Ui.dp(this,48);
        root.addView(options,new android.widget.FrameLayout.LayoutParams(side,side,Gravity.TOP|Gravity.END));
        setContentView(root);
        applyLook();
    }
    private void options(){
        boolean[] flags={h24,seconds,showDate,stayAwake,shift};
        new android.app.AlertDialog.Builder(this).setTitle(R.string.mod_clock_t)
                .setMultiChoiceItems(getResources().getStringArray(R.array.clock_opts),flags,(d,i,value)->flags[i]=value)
                .setNeutralButton(R.string.clock_palette,(d,w)->{
                    saveFlags(flags);
                    new android.app.AlertDialog.Builder(this).setTitle(R.string.clock_palette)
                            .setSingleChoiceItems(getResources().getStringArray(R.array.clock_colors),palette,(dialog,index)->{
                                palette=index;getSharedPreferences(PREFS,MODE_PRIVATE).edit().putInt("palette",index).apply();
                                applyLook();dialog.dismiss();
                            }).setNegativeButton(android.R.string.cancel,null).show();
                }).setPositiveButton(android.R.string.ok,(d,w)->saveFlags(flags))
                .setNegativeButton(android.R.string.cancel,null).show();
    }
    private void saveFlags(boolean[] flags){
        h24=flags[0];seconds=flags[1];showDate=flags[2];stayAwake=flags[3];shift=flags[4];
        getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(KEY_24H,h24).putBoolean(KEY_SECONDS,seconds)
                .putBoolean("date",showDate).putBoolean("awake",stayAwake).putBoolean("shift",shift).apply();
        applyLook();
    }
    private void applyLook(){
        if(stayAwake)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        time.setTextColor(COLORS[palette]);date.setTextColor(COLORS[palette]);date.setAlpha(.76f);
        date.setVisibility(showDate?View.VISIBLE:View.GONE);
        format=new SimpleDateFormat((h24?"HH:mm":"hh:mm")+(seconds?":ss":"")+(h24?"":" a"),Locale.getDefault());
        calendar=DateFormat.getDateInstance(DateFormat.FULL,Locale.getDefault());
        handler.removeCallbacks(tick);tick.run();
    }

    private void toggle(String key) {
        if (KEY_24H.equals(key)) h24 = !h24; else seconds = !seconds;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_24H, h24).putBoolean(KEY_SECONDS, seconds).apply();
        applyLook();
    }

    private void render() {
        Date now = new Date();
        java.util.TimeZone zone=java.util.TimeZone.getDefault();
        format.setTimeZone(zone);calendar.setTimeZone(zone);
        time.setText(format.format(now));
        String today=calendar.format(now);
        if(!today.equals(lastDay)){date.setText(today);lastDay=today;}
        int minute=(int)(now.getTime()/60000L);
        for(TextView view:new TextView[]{time,date}){
            view.setTranslationX(shift?Ui.dp(this,minute%9)-Ui.dp(this,4):0);
            view.setTranslationY(shift?Ui.dp(this,(minute/9)%7)-Ui.dp(this,3):0);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        handler.removeCallbacks(tick);handler.post(tick);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
