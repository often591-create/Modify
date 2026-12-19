package com.often591.modify;

import static com.often591.modify.Desk.*;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.animation.ValueAnimator;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** One read at a time while the home screen is in front. The three tracks show actual values. */
final class DevicePanel extends LinearLayout {
    private final boolean slim;
    private final android.widget.ProgressBar[] bars=new android.widget.ProgressBar[3];
    private final TextView[] values=new TextView[3];
    private final Meter[] meters=new Meter[3];
    private final Paint contour=new Paint(Paint.ANTI_ALIAS_FLAG);
    private ScheduledExecutorService worker;
    private DeviceSnapshot last=new DeviceSnapshot();
    private final TrafficHistory history=new TrafficHistory();
    private final TextView[] speeds=new TextView[2];
    private TrafficPlot plot;
    private java.util.concurrent.ScheduledFuture<?> sampling;
    private Runnable sample;
    private void schedule(){
        if(worker==null)return;
        if(sampling!=null)sampling.cancel(false);
        sampling=worker.scheduleWithFixedDelay(sample,0,slim&&plot==null?3:1,TimeUnit.SECONDS);
    }
    View trafficDetail(){
        plot=new TrafficPlot(getContext());
        if(slim)schedule();
        return plot.content(this,history);
    }
    void dismissDetail(){plot=null;if(slim)schedule();}
    DevicePanel(Context c) {
        super(c);Motion.press(this);setOrientation(VERTICAL);setWillNotDraw(false);setClipToOutline(true);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff0a1830,Palette.mix(0xff101e38,Palette.hero(c),48),Palette.hero(c)});
        bg.setCornerRadius(dp(c,23));setBackground(bg);
        setForeground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),null,Ui.round(Color.WHITE,23,c)));
        contour.setStyle(Paint.Style.STROKE);contour.setColor(0x18a5ceff);contour.setStrokeWidth(dp(c,1));
        slim=PulseBoard.prefs(c).getBoolean("slim21",true);
        pad(this,slim?12:18,slim?11:17);
        LinearLayout top=line(c,true);addView(top,lp(-1,-2));
        ImageView phone=icon(c,R.drawable.desk_phone,0xffbad6ff);top.addView(phone,lp(dp(c,18),dp(c,18)));gap(top,7);
        TextView model=single(label(c,Build.MODEL,15,Color.WHITE,true));top.addView(model,flex());
        gap(top,6);top.addView(label(c,"Android "+Build.VERSION.RELEASE,12,0xffd7e5ff,true));
        gap(top,5);top.addView(icon(c,R.drawable.desk_chevron,0xffd7e5ff),lp(dp(c,14),dp(c,14)));
        if(slim)top.setVisibility(GONE);else gap(this,13);
        int[] names={R.string.desk_battery,R.string.desk_ram,R.string.desk_disk};
        int[] palette={0xff60edd0,0xff95caff,0xffd6b9ff};
        LinearLayout row=line(c,true);addView(row,lp(-1,-2));
        for(int i=0;i<3;i++){
            if(i>0)gap(row,7);
            LinearLayout cell=line(c,false);row.addView(cell,flex());
            FrameLayout ring=new FrameLayout(c);
            cell.addView(ring,lp(-1,dp(c,slim?32:80)));
            meters[i]=new Meter(c,palette[i]);ring.addView(meters[i],new FrameLayout.LayoutParams(-1,-1));
            if(slim)meters[i].setVisibility(GONE);
            values[i]=label(c,"—",19,Color.WHITE,true);values[i].setTypeface(Typeface.DEFAULT_BOLD);
            values[i].setAutoSizeTextTypeUniformWithConfiguration(10,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            values[i].setMaxLines(1);values[i].setGravity(Gravity.CENTER);pad(values[i],10,0);
            ring.addView(values[i],new FrameLayout.LayoutParams(-1,dp(c,slim?30:35),Gravity.CENTER));
            if(slim)values[i].setTextColor(palette[i]);
            TextView caption=label(c,c.getString(names[i]),12,0xffe1e9ff,false);
            caption.setGravity(Gravity.CENTER);cell.addView(caption,lp(-1,-2));
            if(slim){
                gap(cell,5);
                android.widget.ProgressBar track=new android.widget.ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);
                track.setProgressTintList(ColorStateList.valueOf(palette[i]));
                track.setProgressBackgroundTintList(ColorStateList.valueOf(0x36ffffff));
                track.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.addView(track,lp(-1,dp(c,5)));bars[i]=track;
            }
        }
        if(slim)return;
        gap(this,13);
        View divider=new View(c);divider.setBackgroundColor(0x2bffffff);addView(divider,lp(-1,dp(c,1)));
        gap(this,9);
        LinearLayout flow=line(c,true);addView(flow,lp(-1,-2));
        flow.addView(icon(c,R.drawable.desk_monitor,0xffa6c4ff),lp(dp(c,20),dp(c,20)));gap(flow,10);
        for(int i=0;i<2;i++){
            speeds[i]=label(c,"—",13,i==0?0xffa3f9e7:0xffd1e5ff,true);
            speeds[i].setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            speeds[i].setMaxLines(1);speeds[i].setGravity(Gravity.CENTER);
            flow.addView(speeds[i],new LinearLayout.LayoutParams(0,dp(c,26),1));
        }
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float d=getResources().getDisplayMetrics().density;
        for(int i=0;i<18;i++)canvas.drawCircle(getWidth()+50*d,-56*d,(92+8*i)*d,contour);
        for(int x=0;x<7;x++)for(int y=0;y<4;y++)canvas.drawPoint((7+x*8)*d,getHeight()-(14+y*8)*d,contour);
    }
    void start(){
        if(worker!=null)return;
        final Context app=getContext().getApplicationContext();
        final ScheduledExecutorService w=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"modify-home-metrics"));
        worker=w;history.breakLine();
        sample=new Runnable(){
            long nextSnapshot;
            @Override public void run(){
                long time=android.os.SystemClock.elapsedRealtime();
                DeviceSnapshot s=time>=nextSnapshot?DeviceSnapshot.read(app):null;
                if(s!=null)nextSnapshot=time+3000;
                long rx=-1,tx=-1;
                try{
                    rx=android.net.TrafficStats.getTotalRxBytes();
                    tx=android.net.TrafficStats.getTotalTxBytes();
                }catch(RuntimeException ignored){}
                long now=android.os.SystemClock.elapsedRealtime(),received=rx,sent=tx;
                post(()->{
                    if(worker!=w||!isAttachedToWindow())return;
                    if(s!=null){
                        last=s;show(0,s.battery);show(1,DeviceSnapshot.used(s.ram,s.available));show(2,DeviceSnapshot.used(s.disk,s.free));
                    }
                    history.add(now,received,sent);
                    Context c=getContext();
                    if(!slim)for(int i=0;i<2;i++){
                        String rate=TrafficPlot.rate(c,history.latest(i==0?history.down:history.up));
                        String label=c.getString(i==0?R.string.bench_down:R.string.bench_up,rate);
                        if(label.contentEquals(speeds[i].getText()))continue;
                        speeds[i].setText(label);
                        speeds[i].setContentDescription(c.getString(i==0?R.string.bench_rx:R.string.bench_tx)+" "+rate);
                    }
                    if(plot!=null)plot.update(DevicePanel.this);
                });
            }
        };
        schedule();
    }
    void stop(){if(worker!=null){worker.shutdownNow();worker=null;sampling=null;sample=null;}}
    @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
    private void show(int idx,int value){
        if(meters[idx].value==value)return;
        values[idx].setText(DeviceSnapshot.percent(value));if(slim){meters[idx].value=value;bars[idx].setProgress(Math.max(0,value));}else meters[idx].change(value);
    }
    String detail(){
        Context c=getContext();DeviceSnapshot s=last;
        return Build.MANUFACTURER+"  "+Build.MODEL+"\nAndroid "+Build.VERSION.RELEASE+"   ·   API "+Build.VERSION.SDK_INT+
                "\n\n"+c.getString(R.string.desk_battery)+"   "+DeviceSnapshot.percent(s.battery)+
                "\n\n"+c.getString(R.string.desk_ram)+"\n"+DeviceSnapshot.size(c,s.ram,s.available)+
                "\n\n"+c.getString(R.string.desk_disk)+"\n"+DeviceSnapshot.size(c,s.disk,s.free);
    }
    private static final class Meter extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final int color;int value=-1;
        float reading;
        ValueAnimator animator;
        Meter(Context c,int color){super(c);this.color=color;p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);}
        void change(int next){
            if(animator!=null)animator.cancel();
            value=next;
            int speed=Motion.speed(getContext());
            if(next<0||speed==0){reading=Math.max(0,next);invalidate();return;}
            animator=ValueAnimator.ofFloat(reading,next);
            animator.setDuration(speed==2?210:470);
            animator.addUpdateListener(a->{reading=(Float)a.getAnimatedValue();invalidate();});
            animator.start();
        }
        @Override protected void onDetachedFromWindow(){
            if(animator!=null)animator.cancel();
            reading=Math.max(0,value);
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas canvas){
            float d=getResources().getDisplayMetrics().density;
            float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)-5*d;
            if(r<=0)return;
            p.setStrokeWidth(5*d);p.setColor(0x40ffffff);
            canvas.drawArc(x-r,y-r,x+r,y+r,130,280,false,p);
            if(reading>0){
                p.setColor(color);
                canvas.drawArc(x-r,y-r,x+r,y+r,130,2.8f*reading,false,p);
                double end=Math.toRadians(130+2.8*reading);
                p.setStrokeWidth(d*1.6f);p.setColor(Color.WHITE);
                canvas.drawCircle(x+(float)Math.cos(end)*r,y+(float)Math.sin(end)*r,d,p);
            }
        }
    }
}
