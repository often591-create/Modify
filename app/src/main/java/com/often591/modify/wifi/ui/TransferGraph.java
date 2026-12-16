package com.often591.modify.wifi.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Fmt;

/** In-memory chart. Samples contain neither links nor file names. */
final class TransferGraph extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trace=new Path();
    private double[] samples=new double[0];
    private double peak;
    TransferGraph(Context c){
        super(c);
        pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor(c.getColor(R.color.wd_accent));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    String show(double[] values){
        samples=values;
        double sum=0;peak=0;
        for(double value:values){peak=Math.max(peak,value);sum+=value;}
        invalidate();
        if(values.length==0)return "";
        double[] sorted=values.clone();
        java.util.Arrays.sort(sorted);
        int zero=0;
        while(zero<sorted.length&&sorted[zero]==0)zero++;
        int mid=sorted.length/2;
        double median=(sorted[mid]+sorted[(sorted.length-1)/2])/2;
        return getContext().getString(R.string.speed_stats,Fmt.rate(peak),Fmt.rate(sum/values.length))
            +"\n"+getContext().getString(R.string.sample_distribution,Fmt.rate(median),
                Fmt.rate(sorted[(sorted.length-1)/10]),zero,sorted.length);
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float gap=Ui.dp(getContext(),5),w=getWidth()-2*gap,h=getHeight()-2*gap;
        if(w<=0||h<=0||samples.length<2)return;
        pen.setAlpha(42);pen.setStrokeWidth(1f);
        for(int i=0;i<4;i++)canvas.drawLine(gap,gap+h*i/3,gap+w,gap+h*i/3,pen);
        trace.reset();
        for(int i=0;i<samples.length;i++){
            float x=gap+w*i/(samples.length-1);
            float y=gap+h*(1f-(float)(samples[i]/Math.max(1,peak)));
            if(i==0)trace.moveTo(x,y);else trace.lineTo(x,y);
        }
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(Ui.dp(getContext(),2));pen.setAlpha(255);
        canvas.drawPath(trace,pen);
        trace.lineTo(gap+w,gap+h);trace.lineTo(gap,gap+h);trace.close();
        pen.setStyle(Paint.Style.FILL);pen.setAlpha(32);canvas.drawPath(trace,pen);
    }
}
