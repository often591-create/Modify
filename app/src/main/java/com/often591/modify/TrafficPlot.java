package com.often591.modify;

import static com.often591.modify.Desk.*;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Attached to the device detail dialog. Pausing freezes a snapshot without stopping home updates. */
final class TrafficPlot extends View {
    private TrafficHistory history;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final int[] colors;
    private final TextView[] metrics=new TextView[2],peaks=new TextView[2];
    private final TextView info,details;
    private boolean paused;
    private final long[][] samples=new long[3][TrafficHistory.N];
    private int length;
    private long max;
    public TrafficPlot(Context c){
        super(c);
        colors=new int[]{blue(c),Ui.dark(c)?0xff62e3cc:0xff007662};
        for(int i=0;i<2;i++){
            metrics[i]=label(c,"—",17,colors[i],true);
            peaks[i]=label(c,"",12,Ui.muted(c),false);
        }
        info=label(c,"",13,Ui.muted(c),false);
        details=label(c,"",14,ink(c),false);
    }
    static String rate(Context c,long n){
        return n<0?"—":c.getString(R.string.bench_rate,Formatter.formatShortFileSize(c,n));
    }
    ScrollView content(DevicePanel device,TrafficHistory history){
        this.history=history;
        Context c=getContext();
        ScrollView scroller=new ScrollView(c);
        LinearLayout root=line(c,false);pad(root,22,14);scroller.addView(root);
        root.addView(label(c,c.getString(R.string.bench_traffic),17,ink(c),true));
        gap(root,4);root.addView(info);gap(root,12);
        LinearLayout numbers=line(c,true);root.addView(numbers,lp(-1,-2));
        for(int i=0;i<2;i++){
            LinearLayout cell=line(c,false);numbers.addView(cell,flex());
            cell.addView(label(c,c.getString(i==0?R.string.bench_rx:R.string.bench_tx),13,colors[i],true));
            cell.addView(metrics[i]);cell.addView(peaks[i]);
        }
        gap(root,10);root.addView(this,lp(-1,dp(c,114)));gap(root,8);
        Button hold=Ui.button(root,c.getString(R.string.bench_hold),v->{
            paused=!paused;((Button)v).setText(paused?R.string.bench_resume:R.string.bench_hold);
            update(device);
        });secondary(hold);
        gap(root,12);root.addView(details);
        update(device);
        return scroller;
    }
    void update(DevicePanel device){
        if(paused)return;
        Context c=getContext();length=history.count;max=1;
        System.arraycopy(history.time,0,samples[0],0,length);
        for(int i=0;i<2;i++){
            long[] data=i==0?history.down:history.up;
            System.arraycopy(data,0,samples[i+1],0,length);
            long peak=history.peak(data);max=Math.max(max,peak);
            metrics[i].setText(rate(c,history.latest(data)));
            peaks[i].setText(c.getString(R.string.bench_peak,rate(c,peak)));
        }
        info.setText(length<2?R.string.bench_wait:history.peak(history.down)<0&&history.peak(history.up)<0
                ?R.string.bench_missing:R.string.bench_window);
        details.setText(device.detail());
        invalidate();
    }
    @Override protected void onDraw(Canvas c){
        float d=getResources().getDisplayMetrics().density;
        float w=getWidth()-8*d,h=getHeight()-12*d;
        paint.setColor(edge(getContext()));paint.setStrokeWidth(d);
        for(int i=0;i<5;i++)c.drawLine(4*d,6*d+h*i/4,4*d+w,6*d+h*i/4,paint);
        if(length==0)return;
        long now=samples[0][length-1];
        for(int j=0;j<2;j++){
            paint.setColor(colors[j]);paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.3f*d);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            boolean join=false;path.reset();
            for(int n=0;n<length;n++){
                long value=samples[j+1][n];
                if(value<0){join=false;continue;}
                float x=4*d+w*(1f-(float)(now-samples[0][n])/TrafficHistory.WINDOW);
                float y=6*d+h*(1f-(float)value/max);
                if(join)path.lineTo(x,y);else path.moveTo(x,y);
                if(n==length-1||!join)c.drawCircle(x,y,1.7f*d,paint);
                join=true;
            }
            c.drawPath(path,paint);
        }
    }
}
