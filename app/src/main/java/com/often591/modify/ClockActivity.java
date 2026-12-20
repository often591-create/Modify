package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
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

/** Full-screen digital clock with optional landscape lock. Works offline, sends nothing, keeps the screen on while open. */
public final class ClockActivity extends Activity {
    private static final String PREFS = "clock", KEY_24H = "h24", KEY_SECONDS = "seconds";
    private TextView time, date, world;
    private SessionClock session;
    private ClockStage stage;
    private ClockBackdrop backdrop;
    private Boolean adaptiveInk;
    private static final int PHOTO=1305, MOVIE=1306;
    private long now(){return android.os.SystemClock.elapsedRealtime();}
    private void redraw(){handler.removeCallbacks(tick);tick.run();}
    private void timer(){
        if(session==null){
            LinearLayout form=Desk.line(this,false);Desk.pad(form,18,4);
            android.widget.ScrollView fields=new android.widget.ScrollView(this);fields.addView(form);
            Ui.text(form,getString(R.string.session_help)+"\n"+getString(R.string.timer_range),14);
            android.widget.EditText minutes=durationInput(form,R.string.timer_min,25);
            android.widget.EditText seconds=durationInput(form,R.string.timer_sec,0);
            android.widget.EditText rounds=durationInput(form,R.string.depth_rounds,1);
            android.widget.EditText rest=durationInput(form,R.string.depth_rest,0);
            Ui.text(form,getString(R.string.depth_session_limit),13);
            TextView totalTime=Ui.text(form,"",15);
            Runnable updateTotal=()->{
                String value="—";
                try{
                    SessionClock draft=new SessionClock(number(minutes),number(seconds),number(rounds),number(rest));
                    if(draft.duration>0)value=SessionClock.label(draft.duration);
                }catch(IllegalArgumentException ignored){}
                totalTime.setText(getString(R.string.plan_total,value));
            };
            for(android.widget.EditText field:new android.widget.EditText[]{minutes,seconds,rounds,rest})
                field.addTextChangedListener(new android.text.TextWatcher(){
                    public void beforeTextChanged(CharSequence s,int i,int n,int a){}
                    public void onTextChanged(CharSequence s,int i,int old,int n){}
                    public void afterTextChanged(android.text.Editable s){updateTotal.run();}
                });
            updateTotal.run();
            LinearLayout presets=Desk.line(this,true);form.addView(presets);
            for(int total:new int[]{30,300,1500}){
                android.widget.Button b=Ui.button(presets,String.format(java.util.Locale.ROOT,"%02d:%02d",total/60,total%60),v->{
                    minutes.setText(String.valueOf(total/60));seconds.setText(String.valueOf(total%60));
                    seconds.setError(null);
                });
                Desk.secondary(b);b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            }
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.session_time)
                .setView(fields).setNeutralButton(R.string.session_watch,(d,i)->startTimer(0,0))
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.session_start,null).show();
            dialog.getButton(-1).setOnClickListener(v->{
                try{
                    int m=number(minutes),s=number(seconds);
                    if(m==0&&s==0)throw new IllegalArgumentException();
                    session=new SessionClock(m,s,number(rounds),number(rest));
                    session.toggle(now());redraw();Motion.reveal(time,8,0);dialog.dismiss();
                }catch(IllegalArgumentException invalid){seconds.setError(getString(R.string.timer_range)+"\n"+getString(R.string.depth_session_limit));}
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
            session=session.reset();control.dismiss();redraw();
        }));
        Desk.secondary(Ui.button(sheet,getString(R.string.session_back),v->{
            session=null;control.dismiss();applyLook();Motion.reveal(time,6,0);
        }));
        if(!session.history.isEmpty()){
            String[] labels=getResources().getStringArray(R.array.lap_details);
            String summary=labels[0]+"  "+SessionClock.label(session.fastest)+"\n"+labels[1]+"  "+SessionClock.label(session.slowest)
                +"\n"+labels[2]+"  "+SessionClock.label(session.previous/session.laps)+"  ·  n "+session.laps;
            summary+="\nP50  "+session.percentile(50)+" ms  ·  P90  "+session.percentile(90)+" ms  ·  n "+session.splits.size();
            if(session.laps>1)summary+="\n"+labels[3]+"  "+(session.delta>0?"+":"")+session.delta+" ms";
            Ui.text(sheet,summary,15);
            for(int n:new int[]{3,5}){
                long[] best=session.bestWindow(n);
                if(best!=null)Ui.text(sheet,getString(R.string.timer_window,best[0],best[0]+n-1,SessionClock.label(best[1])),14);
            }
            Desk.secondary(Ui.button(sheet,getString(R.string.lap_csv),v->Desk.copyReport(this,getString(R.string.session_laps),session.csv())));
            Ui.text(sheet,getString(R.string.session_laps),14);
            Ui.text(sheet,String.join("\n",session.history),14).setTextIsSelectable(true);
        }
        control.show();Motion.rows(sheet);
    }
    private android.widget.EditText durationInput(LinearLayout parent,int label,int value){
        android.widget.EditText input=new android.widget.EditText(this);
        Ui.text(parent,getString(label),14);
        input.setContentDescription(getString(label));input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(value));input.setSelectAllOnFocus(true);parent.addView(input);return input;
    }
    private static int number(android.widget.EditText input){
        String s=input.getText().toString().trim();return s.isEmpty()?0:Integer.parseInt(s);
    }
    private void startTimer(int minutes,int seconds){
        session=new SessionClock(minutes,seconds);session.toggle(now());redraw();Motion.reveal(time,8,0);
    }
    private java.text.SimpleDateFormat foreign;
    private Locale clockLocale(){return getResources().getConfiguration().getLocales().get(0);}
    private void selectZone(String id){
        lastMinute=-1;
        foreign=null;
        if(!id.isEmpty()){
            foreign=new java.text.SimpleDateFormat(h24?"EEE HH:mm":"EEE hh:mm a",clockLocale());
            foreign.setTimeZone(java.util.TimeZone.getTimeZone(id));
        }
        world.setVisibility(foreign==null?View.GONE:View.VISIBLE);
    }
    private boolean h24, seconds;
    private boolean showDate,stayAwake,shift,landscape,light;
    private int palette;
    private static final int[] COLORS={Color.WHITE,0xff95ceff,0xff7cebc0,0xffffc760,0xffb04d47};
    private SimpleDateFormat format;
    private DateFormat calendar;
    private int lastDay=-1, lastMinute=-1;
    private boolean shifted;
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
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if(getLastNonConfigurationInstance() instanceof SessionClock)session=(SessionClock)getLastNonConfigurationInstance();
        setTitle(R.string.mod_clock_t);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        light=p.getBoolean("light",false);
        landscape=p.getBoolean("landscape",false);
        if(landscape)setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        h24 = p.getBoolean(KEY_24H, true);
        seconds = p.getBoolean(KEY_SECONDS, true);
        showDate=p.getBoolean("date",true);stayAwake=p.getBoolean("awake",true);
        shift=p.getBoolean("shift",false);palette=p.getInt("palette",0);
        if(palette<0||palette>=COLORS.length)palette=0;
        stage=new ClockStage(this);
        backdrop=new ClockBackdrop(this,stage.getBackgroundLayer());
        time=new ClockDigits(this);
        time.setTypeface(android.graphics.Typeface.SANS_SERIF);
        date=new ClockDigits(this,Ui.dp(this,44));
        world=new ClockDigits(this,Ui.dp(this,44));
        LinearLayout box=stage.face(time,date,world);
        selectZone(p.getString("zone",""));
        box.setOnClickListener(v->stage.reveal());
        box.setOnLongClickListener(v->{
            if(session==null)toggle(KEY_SECONDS);else{session.lap(now());redraw();}
            return true;
        });
        stage.corner(R.drawable.desk_settings,R.string.desk_options,"clock.settings",Gravity.TOP|Gravity.END)
                .setOnClickListener(v->options());
        stage.corner(R.drawable.desk_search,R.string.field_actions,ToolFinder.TAG,Gravity.BOTTOM|Gravity.START)
                .setOnClickListener(v->ToolFinder.open(this));
        stage.corner(R.drawable.clock_timer,R.string.session_time,"clock.timer",Gravity.BOTTOM|Gravity.END)
                .setOnClickListener(v->timer());
        View globe=stage.corner(R.drawable.clock_world,R.string.clock_zones,"clock.world",Gravity.TOP|Gravity.START);
        globe.setOnClickListener(v->{
            globe.setEnabled(false);
            boolean use24=h24;
            Locale locale=getResources().getConfiguration().getLocales().get(0);
            Shell.background(()->{
                java.util.List<WorldZone> zones=WorldZone.list(System.currentTimeMillis(),locale,use24);
                java.util.List<String> names=new java.util.ArrayList<>();
                for(WorldZone zone:zones)names.add(zone.label);
                Shell.ui(()->{
                    if(isDestroyed()||isFinishing())return;
                    globe.setEnabled(true);
                    if(!hasWindowFocus())return;
                    names.add(0,getString(R.string.clock_local));
                    SearchPicker.show(this,R.string.clock_zones,names,index->{
                        String id=index==0?"":zones.get(index-1).id;
                        getSharedPreferences(PREFS,0).edit().putString("zone",id).apply();
                        selectZone(id);render();
                    });
                });
            });
        });
        stage.shortcuts(()->plain(!light),()->{
            showDate=!showDate;
            getSharedPreferences(PREFS,0).edit().putBoolean("date",showDate).apply();
            applyLook();
        },()->toggle(KEY_24H));
        stage.plain(light);
        setContentView(stage);
        applyLook();
    }

    private static final int[] DARK_COLORS={0xff101418,0xff082f59,0xff073e30,0xff542e00,0xff600c16};
    private Boolean dateInk,worldInk;
    private void plain(boolean value){
        light=value;
        getSharedPreferences(PREFS,0).edit().putBoolean("light",light).apply();
        if(light)backdrop.pause();
        stage.plain(light);
        ink(null);
        if(!light&&foreground)backdrop.resume();
    }
    void ink(Boolean dark){inks(dark,dark,dark);}
    void inks(Boolean main,Boolean day,Boolean zone){
        adaptiveInk=main;dateInk=day;worldInk=zone;
        paintDigits(time,main);paintDigits(date,day);paintDigits(world,zone);
        date.setAlpha(1f);
    }
    private void paintDigits(TextView view,Boolean dark){
        int color=light||Boolean.TRUE.equals(dark)?DARK_COLORS[palette]:COLORS[palette];
        if(light&&palette==0)color=0xff484848;
        if(Boolean.FALSE.equals(dark)&&palette==4)color=0xffffa6a0;
        view.setTextColor(color);
        if(dark==null)view.setShadowLayer(0,0,0,Color.TRANSPARENT);
        else view.setShadowLayer(Ui.dp(this,3),0,Ui.dp(this,1),dark?0xd0ffffff:0xe0000000);
    }
    void choosePalette(int index){
        palette=index;
        getSharedPreferences(PREFS,MODE_PRIVATE).edit().putInt("palette",index).apply();
        inks(adaptiveInk,dateInk,worldInk);
    }

    private void appearance(){
        boolean pro=getSharedPreferences("home",0).getBoolean("pro",false);
        String[] choices=getResources().getStringArray(R.array.clock_backdrops);
        if(!pro)choices=java.util.Arrays.copyOf(choices,choices.length-1);
        new android.app.AlertDialog.Builder(this).setTitle(R.string.clock_display)
            .setItems(choices,(d,i)->{
                if(i==0){backdrop.clear();plain(false);return;}
                if(i==1||i==2){
                    android.content.Intent pick=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                        .setType(i==1?"image/*":"video/*");
                    try{startActivityForResult(pick,i==1?PHOTO:MOVIE);}
                    catch(android.content.ActivityNotFoundException e){
                        android.widget.Toast.makeText(this,R.string.clock_media_error,android.widget.Toast.LENGTH_LONG).show();
                    }
                }else if(i==3){
                    new android.app.AlertDialog.Builder(this).setTitle(R.string.clock_palette)
                        .setSingleChoiceItems(getResources().getStringArray(R.array.clock_colors),palette,(dialog,index)->{
                            choosePalette(index);dialog.dismiss();
                        }).setNegativeButton(android.R.string.cancel,null).show();
                }else if(pro)startActivity(new android.content.Intent(this,DeveloperToolsActivity.class).putExtra("time",true));
            }).setNegativeButton(android.R.string.cancel,null).show();
    }

    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if((request==PHOTO||request==MOVIE)&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            if(light)plain(false);
            backdrop.load(data.getData(),request==MOVIE);
        }
    }

    private void options(){
        boolean[] flags={h24,seconds,showDate,stayAwake,shift,landscape};
        new android.app.AlertDialog.Builder(this).setTitle(R.string.mod_clock_t)
                .setMultiChoiceItems(getResources().getStringArray(R.array.clock_opts),flags,(d,i,value)->flags[i]=value)
                .setNeutralButton(R.string.clock_display,(d,w)->{
                    saveFlags(flags);appearance();
                }).setPositiveButton(android.R.string.ok,(d,w)->saveFlags(flags))
                .setNegativeButton(android.R.string.cancel,null).show();
    }
    private void saveFlags(boolean[] flags){
        h24=flags[0];seconds=flags[1];showDate=flags[2];stayAwake=flags[3];shift=flags[4];
        getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(KEY_24H,h24).putBoolean(KEY_SECONDS,seconds)
                .putBoolean("date",showDate).putBoolean("awake",stayAwake).putBoolean("shift",shift)
                .putBoolean("landscape",flags[5]).apply();
        if(landscape!=flags[5]){
            landscape=flags[5];
            setRequestedOrientation(landscape?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
        applyLook();
    }
    private boolean foreground;
    private void applyLook(){
        if(foreign!=null)foreign.applyPattern(h24?"EEE HH:mm":"EEE hh:mm a");
        if(stayAwake)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        inks(adaptiveInk,dateInk,worldInk);
        date.setVisibility(showDate?View.VISIBLE:View.GONE);
        format=new SimpleDateFormat((h24?"HH:mm":"hh:mm")+(seconds?":ss":"")+(h24?"":" a"),clockLocale());
        if(showDate&&calendar==null)calendar=new SimpleDateFormat(
            "zh".equals(clockLocale().getLanguage())?"y年M月d日EEE":
            android.text.format.DateFormat.getBestDateTimePattern(clockLocale(),"yMMMEd"),clockLocale());
        lastDay=-1;lastMinute=-1;
        if(foreground)redraw();
    }

    private void toggle(String key) {
        if (KEY_24H.equals(key)) h24 = !h24; else seconds = !seconds;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_24H, h24).putBoolean(KEY_SECONDS, seconds).apply();
        applyLook();
    }

    private static void showDateLine(TextView view,CharSequence text){
        if(!text.equals(view.getText()))view.setText(text);
    }

    private void render() {
        if(session!=null){
            long left=session.shown(now());
            boolean done=session.duration>0&&left==0;
            world.setVisibility(View.GONE);date.setVisibility(View.VISIBLE);
            long elapsed=session.duration-left;
            showDateLine(time,SessionClock.label(session.rounds>1?session.phaseLeft(elapsed):left));
            if(done)showDateLine(date,getString(R.string.session_done));
            else if(session.rounds>1)showDateLine(date,(session.running?"":getString(R.string.session_paused)+" · ")
                +getString(session.resting(elapsed)?R.string.depth_break:R.string.depth_active)+"  "+session.round(elapsed)
                +" / "+session.rounds+"  ·  ↓ "+SessionClock.label(left));
            else if(!session.running)showDateLine(date,getString(R.string.session_paused));
            else if(!session.history.isEmpty())showDateLine(date,session.history.getFirst());
            else showDateLine(date,session.duration==0?getString(R.string.session_watch):"↓ "+SessionClock.label(session.duration));
            return;
        }
        world.setVisibility(foreign==null?View.GONE:View.VISIBLE);
        Date now = new Date();
        java.util.TimeZone zone=java.util.TimeZone.getDefault();
        format.setTimeZone(zone);
        showDateLine(time,format.format(now));
        if(showDate){
            java.util.Calendar local=format.getCalendar();
            int day=local.get(java.util.Calendar.YEAR)*400+local.get(java.util.Calendar.DAY_OF_YEAR);
            if(day!=lastDay){
                calendar.setTimeZone(zone);
                showDateLine(date,calendar.format(now));
                lastDay=day;
            }
        }
        int minute=(int)(now.getTime()/60000L);
        if(minute==lastMinute)return;
        lastMinute=minute;
        if(foreign!=null)showDateLine(world,getString(R.string.session_world,foreign.getTimeZone().getID(),foreign.format(now)));
        if(shift||shifted){
            int x=shift?Ui.dp(this,minute%9)-Ui.dp(this,4):0;
            int y=shift?Ui.dp(this,(minute/9)%7)-Ui.dp(this,3):0;
            for(TextView view:new TextView[]{time,date,world}){
                view.setTranslationX(x);view.setTranslationY(y);
            }
            shifted=shift;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        stage.immersive();
        if(light)stage.plain(true);else backdrop.resume();
        foreground=true;
        lastMinute=-1;
        redraw();
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused&&stage!=null)stage.immersive();
    }
    @Override protected void onPause() {
        foreground=false;
        stage.rest();
        backdrop.pause();
        handler.removeCallbacks(tick);
        super.onPause();
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(session==null||session.splits.isEmpty())return;
        java.util.List<Long> samples=new java.util.ArrayList<>();
        for(long[] lap:session.splits)samples.add(lap[2]);
        p.add(R.string.field_laps,session.laps);p.add(R.string.field_spread,session.slowest-session.fastest," ms");
        p.distribution("Δ",samples," ms");
    }
}
