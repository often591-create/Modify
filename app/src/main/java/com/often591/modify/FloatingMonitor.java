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
    static void offer(Activity a){
        Intent service=new Intent(a,FloatingMonitor.class);
        if(running){a.stopService(service);return;}
        boolean allowed=Settings.canDrawOverlays(a);
        new AlertDialog.Builder(a).setTitle(R.string.field_overlay).setMessage(R.string.field_outside)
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
    final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){stopSelf();}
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
            String title=getString(R.string.field_overlay);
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
            if(Build.VERSION.SDK_INT>=33)registerReceiver(screen,filter,RECEIVER_NOT_EXPORTED);else registerReceiver(screen,filter);
            registered=true;
            attach();
            running=true;expires=SystemClock.elapsedRealtime()+1800000;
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
        params.gravity=Gravity.TOP|Gravity.LEFT;
        params.x=Ui.dp(this,12);params.y=Ui.dp(this,96);params.setTitle("Modify Pulse");
        panel=Desk.line(this,true);panel.setBackground(Ui.round(0xec15203a,18,this));
        text=Desk.label(this,"RAM  —",12,0xffb9f8ea,true);Desk.pad(text,12,8);
        panel.addView(text);
        TextView cancel=Desk.label(this,"×",23,Color.WHITE,true);
        cancel.setContentDescription(getString(R.string.field_stop));cancel.setGravity(Gravity.CENTER);
        panel.addView(cancel,Desk.lp(Ui.dp(this,48),Ui.dp(this,48)));
        cancel.setOnClickListener(v->stopSelf());
        text.setOnTouchListener(new View.OnTouchListener(){
            int left,top;
            public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        left=params.x-(int)e.getRawX();top=params.y-(int)e.getRawY();return true;
                    case MotionEvent.ACTION_MOVE:
                        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
                        params.x=Math.max(0,Math.min(metrics.widthPixels-panel.getWidth(),left+(int)e.getRawX()));
                        params.y=Math.max(0,Math.min(metrics.heightPixels-panel.getHeight(),top+(int)e.getRawY()));
                        try{manager.updateViewLayout(panel,params);}catch(RuntimeException bad){stopSelf();}
                        return true;
                    case MotionEvent.ACTION_UP:v.performClick();return true;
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
            double[] d=PulseBoard.device(this);
            String line="RAM  "+PulseBoard.value(1,d[1])+"\n"+PulseBoard.value(2,d[2])+"   "+PulseBoard.value(3,d[3]);
            Object identity=Shell.connectionIdentity();
            if(identity!=source){previous=null;source=identity;system=Double.NaN;}
            if(identity!=null&&PulseBoard.prefs(this).getBoolean("pro",false)){
                line+="\nCPU  "+PulseBoard.value(8,system);
                if(!pending){
                    pending=true;system=Double.NaN;
                    Shell.background(()->{
                        MonitorLoop.Sample sample;
                        try{sample=new MonitorReader(this).read(MonitorLoop.Topic.CPU,stopped);}
                        catch(RuntimeException e){sample=null;}
                        MonitorLoop.Sample result=sample;
                        ui.post(()->{
                            pending=false;
                            if(stopped.get()||result==null||identity!=Shell.connectionIdentity())return;
                            Double cpu=result.systemCpuPercent!=null?result.systemCpuPercent:MonitorData.usage(previous,result.cpu);
                            previous=result.cpu;system=cpu==null?Double.NaN:cpu;
                        });
                    });
                }
            }
            if(!line.contentEquals(text.getText()))text.setText(line);
            ui.postDelayed(this::read,Math.max(2000,PulseBoard.period(this)));
        }catch(RuntimeException e){stopSelf();}
    }
    @Override public void onDestroy(){
        running=false;stopped.set(true);ui.removeCallbacksAndMessages(null);
        if(registered)unregisterReceiver(screen);
        if(panel!=null&&panel.isAttachedToWindow())try{manager.removeViewImmediate(panel);}catch(RuntimeException ignored){}
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
