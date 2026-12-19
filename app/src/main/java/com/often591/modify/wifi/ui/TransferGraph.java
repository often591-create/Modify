package com.often591.modify.wifi.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Fmt;
import com.often591.modify.wifi.service.TransferTrace;

/** In-memory chart. Samples contain neither links nor file names. */
final class TransferGraph extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trace=new Path();
    private TransferTrace.Window window;
    private double peak;
    private String caption="";
    private long left=-1,right=-1;
    void highlight(int first,int last){
        left=0;
        for(int i=0;i<first;i++)left+=window.samples[i].nanos;
        right=left;
        for(int i=first;i<=last;i++)right+=window.samples[i].nanos;
        invalidate();
    }
    TransferGraph(Context c){
        super(c);
        pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor(c.getColor(R.color.wd_accent));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    String show(TransferTrace.Window data){
        // Intervals are immutable. Repeated service updates need no second sort or redraw.
        if(window!=null&&java.util.Arrays.equals(window.samples,data.samples))return caption;
        window=data;
        left=right=-1;
        double[] values=new double[data.samples.length];
        peak=0;
        for(int i=0;i<values.length;i++){
            values[i]=data.samples[i].rate();peak=Math.max(peak,values[i]);
        }
        invalidate();
        if(values.length==0)return caption="";
        double[] sorted=values;
        java.util.Arrays.sort(sorted);
        int zero=0;
        while(zero<sorted.length&&sorted[zero]==0)zero++;
        int mid=sorted.length/2;
        double median=(sorted[mid]+sorted[(sorted.length-1)/2])/2;
        return caption=getContext().getString(R.string.speed_stats,Fmt.rate(peak),Fmt.rate(data.mean))
            +"\n"+getContext().getString(R.string.sample_distribution,Fmt.rate(median),
                Fmt.rate(sorted[(sorted.length-1)/10]),zero,sorted.length);
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float gap=Ui.dp(getContext(),5),w=getWidth()-2*gap,h=getHeight()-2*gap;
        if(w<=0||h<=0||window==null||window.duration==0)return;
        if(left>=0){
            float a=gap+w*left/window.duration,b=gap+w*right/window.duration;
            pen.setStyle(Paint.Style.FILL);pen.setAlpha(38);
            canvas.drawRect(a,gap,b,gap+h,pen);
            pen.setAlpha(180);pen.setStrokeWidth(Ui.dp(getContext(),1));
            canvas.drawLine(a,gap,a,gap+h,pen);canvas.drawLine(b,gap,b,gap+h,pen);
        }
        pen.setStyle(Paint.Style.STROKE);
        pen.setAlpha(42);pen.setStrokeWidth(1f);
        for(int i=0;i<4;i++)canvas.drawLine(gap,gap+h*i/3,gap+w,gap+h*i/3,pen);
        trace.reset();
        long elapsed=0;
        int previous=-1;
        for(TransferTrace.Interval row:window.samples){
            float start=gap+w*elapsed/window.duration;
            elapsed+=row.nanos;
            float x=gap+w*elapsed/window.duration;
            float y=gap+h*(1f-(float)(row.rate()/Math.max(1,peak)));
            if(previous!=row.attempt){
                if(previous!=-1)canvas.drawLine(start,gap,start,gap+h,pen);
                trace.moveTo(start,y);
            }else trace.lineTo(start,y);
            trace.lineTo(x,y);previous=row.attempt;
        }
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(Ui.dp(getContext(),2));pen.setAlpha(255);
        canvas.drawPath(trace,pen);
    }
}
