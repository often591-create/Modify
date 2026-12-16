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
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** One read at a time while the home screen is in front. The three tracks show actual values. */
final class DevicePanel extends LinearLayout {
    private final TextView[] values=new TextView[3];
    private final Meter[] meters=new Meter[3];
    private final Paint contour=new Paint(Paint.ANTI_ALIAS_FLAG);
    private ScheduledExecutorService worker;
    private DeviceSnapshot last=new DeviceSnapshot();
    DevicePanel(Context c) {
        super(c);setOrientation(VERTICAL);setWillNotDraw(false);setClipToOutline(true);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff11234a,0xff1c3983,0xff2b55bf});
        bg.setCornerRadius(dp(c,23));setBackground(bg);
        setForeground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),null,Ui.round(Color.WHITE,23,c)));
        contour.setStyle(Paint.Style.STROKE);contour.setColor(0x18a5ceff);contour.setStrokeWidth(dp(c,1));
        pad(this,18,17);
        LinearLayout top=line(c,true);addView(top,lp(-1,-2));
        ImageView phone=icon(c,R.drawable.desk_phone,0xffbad6ff);top.addView(phone,lp(dp(c,18),dp(c,18)));gap(top,7);
        TextView model=single(label(c,Build.MODEL,15,Color.WHITE,true));top.addView(model,flex());
        gap(top,6);top.addView(label(c,"Android "+Build.VERSION.RELEASE,12,0xffd7e5ff,true));
        gap(top,5);top.addView(icon(c,R.drawable.desk_chevron,0xffd7e5ff),lp(dp(c,14),dp(c,14)));
        gap(this,18);
        int[] names={R.string.desk_battery,R.string.desk_ram,R.string.desk_disk};
        int[] palette={0xff60edd0,0xff95caff,0xffd6b9ff};
        LinearLayout row=line(c,true);addView(row,lp(-1,-2));
        for(int i=0;i<3;i++){
            if(i>0)gap(row,16);
            LinearLayout cell=line(c,false);row.addView(cell,flex());
            values[i]=label(c,"—",25,Color.WHITE,true);values[i].setTypeface(Typeface.DEFAULT_BOLD);
            values[i].setAutoSizeTextTypeUniformWithConfiguration(13,25,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            values[i].setMaxLines(1);
            cell.addView(values[i],lp(-1,dp(c,34)));gap(cell,2);
            TextView caption=label(c,c.getString(names[i]),12,0xffdce7ff,false);
            caption.setMinLines(c.getResources().getConfiguration().fontScale>1.25f?2:1);
            cell.addView(caption);gap(cell,10);
            meters[i]=new Meter(c,palette[i]);cell.addView(meters[i],lp(-1,dp(c,5)));
        }
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float d=getResources().getDisplayMetrics().density;
        for(int i=0;i<15;i++)canvas.drawCircle(getWidth()+38*d,-62*d,(93+8*i)*d,contour);
    }
    void start(){
        if(worker!=null)return;
        final Context app=getContext().getApplicationContext();
        final ScheduledExecutorService w=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"modify-home-metrics"));
        worker=w;
        w.scheduleWithFixedDelay(()->{
            DeviceSnapshot s=DeviceSnapshot.read(app);
            post(()->{
                if(worker!=w||!isAttachedToWindow())return;
                last=s;show(0,s.battery);show(1,DeviceSnapshot.used(s.ram,s.available));show(2,DeviceSnapshot.used(s.disk,s.free));
            });
        },0,3,TimeUnit.SECONDS);
    }
    void stop(){if(worker!=null){worker.shutdownNow();worker=null;}}
    @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
    private void show(int idx,int value){
        if(meters[idx].value==value)return;
        values[idx].setText(DeviceSnapshot.percent(value));meters[idx].value=value;meters[idx].invalidate();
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
        Meter(Context c,int color){super(c);this.color=color;}
        @Override protected void onDraw(Canvas canvas){
            int w=getWidth(),h=getHeight();
            p.setColor(0x3bffffff);canvas.drawRoundRect(0,0,w,h,h,h,p);
            if(value>0){p.setColor(color);canvas.drawRoundRect(0,0,w*value/100f,h,h,h,p);}
        }
    }
}
