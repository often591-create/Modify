package com.often591.modify;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** User-started, non-sticky session. Never inspects another app's window or input. */
public final class FloatingMonitor extends Service {
    static final String STOP="com.often591.modify.STOP_PULSE";
    static final int ID=21831;
    static volatile boolean running;
    static int measuredMask;
    static FrameSession session;
    static final FrameTail tail=new FrameTail(60);
    private static final BatteryWindow discharge=new BatteryWindow();
    static void clearTrace(){TraceReview.overlay.clear();tail.clear();if(session!=null)session.clear();discharge.clear();if(!running)measuredMask=0;}
    private final GameFrames frames=new GameFrames();
    private String target="";
    private boolean probing;
    private long nextProbe;
    private String gameLine="";
    private int groups;
    private java.util.List<Integer> order;
    private final String[] lines=new String[5];
    private void paint(){
        lines[4]=gameLine;
        StringBuilder line=new StringBuilder();
        for(int id:order)if((groups&(1<<id))!=0&&lines[id]!=null&&!lines[id].isEmpty()){
            if(line.length()>0)line.append('\n');
            line.append(lines[id].trim());
        }
        if(!android.text.TextUtils.equals(line,text.getText()))text.setText(line);
    }
    private static java.lang.ref.WeakReference<StudioActivity> observer=new java.lang.ref.WeakReference<>(null);
    static void listen(StudioActivity a){observer=new java.lang.ref.WeakReference<>(a);}
    static void unlisten(StudioActivity a){if(observer.get()==a)observer.clear();}
    private static void update(boolean value){
        running=value;
        StudioActivity active=observer.get();
        if(active!=null)active.refreshOverlay();
    }
    static void offer(Activity a){
        Intent service=new Intent(a,FloatingMonitor.class);
        if(running){a.stopService(service);return;}
        boolean allowed=Settings.canDrawOverlays(a);
        String game=MeterSetup.target;
        if(!game.isEmpty()&&(!PulseBoard.prefs(a).getBoolean("pro",false)||!Shell.ready())){
            Toast.makeText(a,R.string.meter_shell,Toast.LENGTH_LONG).show();Shell.connect();return;
        }
        String detail=(game.isEmpty()?"":"\nFPS · "+game)+(MeterSetup.power?"\n"+a.getString(R.string.meter_energy):"");
        new AlertDialog.Builder(a).setTitle(R.string.field_overlay).setMessage(a.getString(R.string.field_outside)+"\n"+a.getString(R.string.trace_retention)+detail)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(allowed?R.string.field_start:R.string.field_grant,(d,w)->{
                try{
                    if(allowed)a.startForegroundService(service);
                    else a.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.getPackageName())));
                }catch(RuntimeException e){Toast.makeText(a,R.string.studio_unavailable,Toast.LENGTH_LONG).show();}
            }).show();
    }
    final Handler ui=new Handler(Looper.getMainLooper());
    final AtomicBoolean stopped=new AtomicBoolean();
    private Intent battery;
    private long ramTenths=Long.MIN_VALUE;
    private String ramText="—",batteryText;
    private final Runnable poll=this::read;
    final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))stopSelf();
            else if(Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())){
                battery=i;batteryText=null;
                if(!BatteryWindow.discharging(i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED,-1),
                    i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS,-1)))discharge.interrupt();
            }
        }
    };
    WindowManager manager;
    WindowManager.LayoutParams params;
    LinearLayout panel;
    TextView text;
    boolean registered,pending;
    MonitorData.Cpu previous;
    Object source;
    double system=Double.NaN;
    long expires;

    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null||STOP.equals(intent.getAction())||!Settings.canDrawOverlays(this)){
            stopSelf();return START_NOT_STICKY;
        }
        if(running)return START_NOT_STICKY;
        try{
            String channel="floating_monitor";
            String title=getString(R.string.field_metrics);
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(channel,title,NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,ID,new Intent(this,FloatingMonitor.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,channel).setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setOngoing(true).setContentTitle(title).setContentText(getString(R.string.field_stop)).setContentIntent(stop)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,getString(R.string.field_stop),stop).build()).build();
            if(Build.VERSION.SDK_INT>=34)startForeground(ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID,n);
            IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_BATTERY_CHANGED);
            battery=Build.VERSION.SDK_INT>=33?registerReceiver(screen,filter,RECEIVER_NOT_EXPORTED):registerReceiver(screen,filter);
            registered=true;
            attach();
            clearTrace();
            target=MeterSetup.target;
            session=target.isEmpty()?null:new FrameSession();
            measuredMask=(MeterSetup.power?PulseBoard.POWER|PulseBoard.ENERGY:0)|(target.isEmpty()?0:PulseBoard.GAME);
            update(true);expires=SystemClock.elapsedRealtime()+1800000;
            read();
        }catch(RuntimeException unavailable){
            Toast.makeText(this,R.string.studio_unavailable,Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }
    private void attach(){
        manager=getSystemService(WindowManager.class);
        params=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.START;
        params.x=Ui.dp(this,12);params.y=Ui.dp(this,96);params.setTitle("Modify Pulse");
        panel=Desk.line(this,true);panel.setBackground(Ui.round(0xec15203a,18,this));
        SharedPreferences prefs=PulseBoard.prefs(this);
        groups=prefs.getInt("hudGroups",31)|1;
        order=HudOptions.order(prefs.getString("hudOrder",""));
        text=Desk.label(this,"RAM  —",prefs.getInt("hudSize",12),0xffb9f8ea,true);Desk.pad(text,12,8);
        panel.addView(text);
        TextView cancel=Desk.label(this,"×",23,Color.WHITE,true);
        cancel.setContentDescription(getString(R.string.field_stop));cancel.setGravity(Gravity.CENTER);
        panel.addView(cancel,Desk.lp(Ui.dp(this,48),Ui.dp(this,48)));
        cancel.setOnClickListener(v->stopSelf());
        text.setOnClickListener(v->{
            params.x=Ui.dp(this,12);params.y=Ui.dp(this,96);
            try{manager.updateViewLayout(panel,params);}catch(RuntimeException bad){stopSelf();}
        });
        text.setOnTouchListener(new View.OnTouchListener(){
            int left,top;boolean dragged;float initialX,initialY;
            public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        initialX=e.getRawX();initialY=e.getRawY();dragged=false;
                        left=params.x-(panel.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1)*(int)e.getRawX();top=params.y-(int)e.getRawY();return true;
                    case MotionEvent.ACTION_MOVE:
                        if(!dragged&&Math.hypot(e.getRawX()-initialX,e.getRawY()-initialY)<ViewConfiguration.get(v.getContext()).getScaledTouchSlop())return true;
                        dragged=true;
                        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
                        params.x=Math.max(0,Math.min(metrics.widthPixels-panel.getWidth(),left+(panel.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1)*(int)e.getRawX()));
                        params.y=Math.max(0,Math.min(metrics.heightPixels-panel.getHeight(),top+(int)e.getRawY()));
                        try{manager.updateViewLayout(panel,params);}catch(RuntimeException bad){stopSelf();}
                        return true;
                    case MotionEvent.ACTION_UP:if(!dragged)v.performClick();return true;
                    default:return true;
                }
            }
        });
        manager.addView(panel,params);
    }
    void read(){
        if(stopped.get())return;
        try{
            if(!Settings.canDrawOverlays(this)||SystemClock.elapsedRealtime()>=expires||
               getSystemService(KeyguardManager.class).isKeyguardLocked()){stopSelf();return;}
            int period=target.isEmpty()?Math.max(2000,PulseBoard.period(this)):1000;
            double[] d=PulseBoard.device(this,14|measuredMask,discharge,period,battery);
            TraceReview.overlay.add(System.currentTimeMillis(),d);
            if(!target.isEmpty())tail.add(null);
            long rounded=Double.isFinite(d[1])?Math.round(d[1]*10):-1;
            if(rounded!=ramTenths){
                ramTenths=rounded;
                ramText=rounded<0?"—":(rounded/10)+"."+(rounded%10)+"%";
            }
            if((groups&2)!=0&&batteryText==null)batteryText=PulseBoard.value(2,d[2])+"   "+PulseBoard.value(3,d[3]);
            lines[0]="RAM  "+ramText;
            lines[1]=batteryText;lines[3]=null;
            if((groups&4)!=0&&(measuredMask&PulseBoard.POWER)!=0){
                lines[2]=Trust.source(this,14)+"\n"+PulseBoard.value(14,d[14])+"   "+PulseBoard.value(15,d[15]);
            }
            Object identity=Shell.connectionIdentity();
            if(!target.isEmpty())probe(identity,d);
            if(identity!=source){previous=null;source=identity;system=Double.NaN;}
            if((groups&8)!=0&&identity!=null&&PulseBoard.prefs(this).getBoolean("pro",false)){
                lines[3]="CPU  "+PulseBoard.value(8,system);
                if(!pending&&SystemClock.elapsedRealtime()>=nextProbe){
                    nextProbe=SystemClock.elapsedRealtime()+Math.max(1900,PulseBoard.period(this)-100);
                    pending=true;
                    Shell.background(()->{
                        MonitorLoop.Sample sample;
                        try{sample=new MonitorReader(this).read(MonitorLoop.Topic.CPU,stopped);}
                        catch(RuntimeException e){sample=null;}
                        MonitorLoop.Sample result=sample;
                        ui.post(()->{
                            pending=false;system=Double.NaN;
                            if(stopped.get()||result==null||identity!=Shell.connectionIdentity())return;
                            Double cpu=result.systemCpuPercent!=null?result.systemCpuPercent:MonitorData.usage(previous,result.cpu);
                            previous=result.cpu;system=cpu==null?Double.NaN:cpu;
                            if(PulseBoard.prefs(this).getBoolean("pro",false))d[8]=system;
                        });
                    });
                }
            }
            paint();
            ui.postDelayed(poll,period);
        }catch(RuntimeException e){stopSelf();}
    }
    private void probe(Object identity,double[] row){
        if(gameLine.isEmpty())gameLine="\nFPS  —";
        if(identity==null||!PulseBoard.prefs(this).getBoolean("pro",false)){
            gameLine="\n"+getString(R.string.meter_shell);return;
        }
        if(probing){gameLine="\nFPS  —";return;}
        probing=true;
        String pkg=target;
        long started=SystemClock.elapsedRealtime();
        Shell.background(()->{
            GameFrames.Sample reading=null;
            try{
                if(!stopped.get()&&identity==Shell.connectionIdentity()&&PulseBoard.prefs(this).getBoolean("pro",false))
                    reading=frames.readGame(pkg);
            }catch(RuntimeException ignored){}
            GameFrames.Sample s=reading;
            ui.post(()->{
                probing=false;
                if(stopped.get())return;
                if(identity!=Shell.connectionIdentity()||!PulseBoard.prefs(this).getBoolean("pro",false)
                        ||s==null||SystemClock.elapsedRealtime()-started>1000||!TraceReview.overlay.latest(row)){
                    gameLine="\nFPS  —";paint();return;
                }
                tail.replaceLatest(s.durations);
                session.add(s.durations);
                row[18]=s.fps;row[19]=s.p95;row[20]=s.slow;row[21]=s.intervals;
                row[23]=s.p99;row[24]=s.worst;row[25]=s.slowPercent;row[26]=s.seconds;
                gameLine="\n"+Trust.source(this,18)+"\n"+PulseBoard.number(s.fps)+" FPS   P95 "+PulseBoard.value(19,s.p95);
                paint();
            });
        });
    }
    @Override public void onDestroy(){
        update(false);stopped.set(true);ui.removeCallbacksAndMessages(null);
        if(registered)unregisterReceiver(screen);
        if(panel!=null&&panel.isAttachedToWindow())try{manager.removeViewImmediate(panel);}catch(RuntimeException ignored){}
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
