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
    private TextView time, date, world;
    private SessionClock session;
    private long now(){return android.os.SystemClock.elapsedRealtime();}
    private void redraw(){handler.removeCallbacks(tick);tick.run();}
    private void timer(){
        if(session==null){
            android.widget.EditText minutes=new android.widget.EditText(this);
            minutes.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            minutes.setText(String.valueOf(25));minutes.selectAll();minutes.setHint(R.string.session_minutes);
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.session_time)
                .setMessage(getString(R.string.session_help)+"\n"+getString(R.string.session_minutes)).setView(minutes)
                .setNeutralButton(R.string.session_watch,(d,i)->startTimer(0))
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.session_start,null).show();
            dialog.getButton(-1).setOnClickListener(v->{
                int n=0;
                try{n=Integer.parseInt(minutes.getText().toString());}catch(NumberFormatException ignored){}
                if(n<1||n>1440){minutes.setError(getString(R.string.session_minutes));return;}
                dialog.dismiss();startTimer(n);
            });return;
        }
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout sheet=Desk.line(this,false);scroll.addView(sheet);Desk.pad(sheet,16,6);
        android.app.AlertDialog control=new android.app.AlertDialog.Builder(this).setTitle(R.string.session_time)
            .setView(scroll).setNegativeButton(android.R.string.cancel,null).create();
        session.passed(now());
        if(session.duration==0||session.base<session.duration)
            Ui.button(sheet,getString(session.running?R.string.session_stop:R.string.session_start),v->{
                session.toggle(now());control.dismiss();redraw();
            });
        if(session.duration==0&&session.running)Ui.button(sheet,getString(R.string.session_lap),v->{
            session.lap(now());control.dismiss();redraw();Motion.reveal(date,4,0);
        });
        Desk.secondary(Ui.button(sheet,getString(R.string.session_reset),v->{
            session=new SessionClock((int)(session.duration/60000));control.dismiss();redraw();
        }));
        Desk.secondary(Ui.button(sheet,getString(R.string.session_back),v->{
            session=null;lastDay="";control.dismiss();applyLook();Motion.reveal(time,6,0);
        }));
        if(!session.history.isEmpty()){
            String[] labels=getResources().getStringArray(R.array.lap_details);
            String summary=labels[0]+"  "+SessionClock.label(session.fastest)+"\n"+labels[1]+"  "+SessionClock.label(session.slowest)
                +"\n"+labels[2]+"  "+SessionClock.label(session.previous/session.laps)+"  ·  n "+session.laps;
            if(session.laps>1)summary+="\n"+labels[3]+"  "+(session.delta>0?"+":"")+session.delta+" ms";
            Ui.text(sheet,summary,15);
            Desk.secondary(Ui.button(sheet,getString(R.string.lap_csv),v->Desk.copyReport(this,getString(R.string.session_laps),session.csv())));
            Ui.text(sheet,getString(R.string.session_laps),14);
            Ui.text(sheet,String.join("\n",session.history),14).setTextIsSelectable(true);
        }
        control.show();Motion.rows(sheet);
    }
    private void startTimer(int minutes){
        session=new SessionClock(minutes);session.toggle(now());redraw();Motion.reveal(time,8,0);
    }
    private java.text.SimpleDateFormat foreign;
    private void selectZone(String id){
        foreign=null;
        if(!id.isEmpty()){
            foreign=new java.text.SimpleDateFormat("EEE HH:mm",java.util.Locale.getDefault());
            foreign.setTimeZone(java.util.TimeZone.getTimeZone(id));
        }
        world.setVisibility(foreign==null?View.GONE:View.VISIBLE);
    }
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
            if(session!=null){if(session.running)handler.postDelayed(this,100-now()%100);return;}
            long period=seconds?1000L:60000L;
            handler.postDelayed(this, period - System.currentTimeMillis() % period);
        }
    };

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    @Override public Object onRetainNonConfigurationInstance(){return session;}
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if(getLastNonConfigurationInstance() instanceof SessionClock)session=(SessionClock)getLastNonConfigurationInstance();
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
        world=new TextView(this);
        world.setGravity(Gravity.CENTER);world.setMaxLines(1);
        world.setAutoSizeTextTypeUniformWithConfiguration(10,80,2,android.util.TypedValue.COMPLEX_UNIT_SP);
        box.addView(world,new LinearLayout.LayoutParams(-1,0,.8f));
        selectZone(p.getString("zone",""));
        box.setOnClickListener(v -> {if(session==null)toggle(KEY_24H);else timer();});
        box.setOnLongClickListener(v -> {if(session==null)toggle(KEY_SECONDS);else{session.lap(now());redraw();}return true;});
        android.widget.FrameLayout root=new android.widget.FrameLayout(this);
        root.addView(box);
        android.widget.ImageButton options=new android.widget.ImageButton(this);
        options.setImageResource(R.drawable.desk_settings);options.setColorFilter(0xffa3a6b2);
        options.setContentDescription(getString(R.string.desk_options));options.setTag("clock.settings");
        Desk.surface(options,Color.TRANSPARENT,24,false);Motion.press(options);
        options.setOnClickListener(v->options());
        int side=Ui.dp(this,48);
        root.addView(options,new android.widget.FrameLayout.LayoutParams(side,side,Gravity.TOP|Gravity.END));
        TextView globe=new TextView(this);
        globe.setGravity(Gravity.CENTER);globe.setText("🌐");globe.setTextSize(20);
        globe.setContentDescription(getString(R.string.clock_zones));Motion.press(globe);
        globe.setOnClickListener(v->{
            String[] zones=java.util.TimeZone.getAvailableIDs();
            java.util.Arrays.sort(zones);
            java.util.List<String> names=new java.util.ArrayList<>(java.util.Arrays.asList(zones));
            names.add(0,getString(R.string.clock_local));
            SearchPicker.show(this,R.string.clock_zones,names,index->{
                String id=index==0?"":zones[index-1];
                getSharedPreferences(PREFS,0).edit().putString("zone",id).apply();
                selectZone(id);render();
            });
        });
        root.addView(globe,new android.widget.FrameLayout.LayoutParams(side,side,Gravity.TOP|Gravity.START));
        TextView timer=new TextView(this);timer.setGravity(Gravity.CENTER);timer.setText("⏱");timer.setTextSize(22);
        timer.setTextColor(Color.WHITE);timer.setContentDescription(getString(R.string.session_time));timer.setTag("clock.timer");
        Motion.press(timer);timer.setOnClickListener(v->timer());
        root.addView(timer,new android.widget.FrameLayout.LayoutParams(side,side,Gravity.BOTTOM|Gravity.END));
        if(getSharedPreferences("home",0).getBoolean("pro",false)){
            TextView stamp=new TextView(this);stamp.setText(R.string.unix_label);stamp.setTextColor(Color.WHITE);
            stamp.setGravity(Gravity.CENTER);stamp.setContentDescription(getString(R.string.dev_title));
            Motion.press(stamp);stamp.setOnClickListener(v->startActivity(new android.content.Intent(this,DeveloperToolsActivity.class).putExtra("time",true)));
            root.addView(stamp,new android.widget.FrameLayout.LayoutParams(side,side,Gravity.BOTTOM|Gravity.START));
        }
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
        world.setTextColor(COLORS[palette]);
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
        if(session!=null){
            long left=session.shown(now());
            boolean done=session.duration>0&&left==0;
            world.setVisibility(View.GONE);date.setVisibility(View.VISIBLE);
            time.setText(SessionClock.label(left));
            if(done)date.setText(R.string.session_done);
            else if(!session.running)date.setText(R.string.session_paused);
            else if(!session.history.isEmpty())date.setText(session.history.getFirst());
            else date.setText(session.duration==0?getString(R.string.session_watch):"↓ "+SessionClock.label(session.duration));
            return;
        }
        world.setVisibility(foreign==null?View.GONE:View.VISIBLE);
        Date now = new Date();
        java.util.TimeZone zone=java.util.TimeZone.getDefault();
        format.setTimeZone(zone);calendar.setTimeZone(zone);
        time.setText(format.format(now));
        String today=calendar.format(now);
        if(!today.equals(lastDay)){date.setText(today);lastDay=today;}
        int minute=(int)(now.getTime()/60000L);
        if(foreign!=null)world.setText(getString(R.string.session_world,foreign.getTimeZone().getID(),foreign.format(now)));
        for(TextView view:new TextView[]{time,date,world}){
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
