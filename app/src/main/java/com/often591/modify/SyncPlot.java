package com.often591.modify;

import android.app.AlertDialog;
import android.graphics.*;
import android.view.View;
import android.widget.*;
import java.util.*;

/** Separate scales, common wall-clock axis. Gaps are not interpolated. */
final class SyncPlot extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Long> times;
    private final List<double[]> rows;
    private final List<Integer> ids=new ArrayList<>();
    private final java.text.DateFormat clock=java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM);
    private int point;
    private final int[] colors={0xff57e5c0,0xffffb369,0xff95baff,0xffff8aaa,0xffcda3ff};
    static void show(StudioActivity a,List<Long> times,List<double[]> rows,int mask){
        LinearLayout box=Desk.line(a,false);
        SyncPlot view=new SyncPlot(a,times,rows,mask);
        box.addView(view,Desk.lp(-1,Ui.dp(a,48+view.ids.size()*75)));
        TextView values=Ui.text(box,"",14);
        int[] ref={-1};
        Runnable update=()->{
            StringBuilder detail=new StringBuilder();
            int n=view.point;
            if(ref[0]>=0)detail.append(view.clock.format(new Date(times.get(ref[0])))).append(" → ");
            detail.append(view.clock.format(new Date(times.get(n))));
            for(int id:view.ids){
                double v=rows.get(n)[id];
                detail.append("\n").append(PulseBoard.LABEL[id]).append("   ").append(PulseBoard.value(id,v));
                if(ref[0]>=0)detail.append("   (").append(MetricReport.change(id,v-rows.get(ref[0])[id])).append(")");
            }
            values.setText(detail);
        };
        update.run();
        SeekBar scrub=new SeekBar(a);
        scrub.setContentDescription(a.getString(R.string.sync_plot));
        scrub.setMax(rows.size()-1);
        scrub.setProgress(view.point);
        scrub.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
            public void onProgressChanged(SeekBar bar,int n,boolean user){
                view.point=n;view.invalidate();update.run();
            }
        });
        box.addView(scrub);
        Ui.button(box,a.getString(R.string.sync_anchor),v->{ref[0]=view.point;update.run();});
        if(view.ids.contains(24))Ui.text(box,a.getString(R.string.sync_slow)+"   "+
            PulseBoard.value(24,rows.get(view.point)[24]),14);
        Ui.text(box,a.getString(R.string.sync_hint2),14);
        Ui.text(box,a.getString(R.string.sync_hint),14);
        ScrollView scroll=new ScrollView(a);scroll.addView(box);
        SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(R.string.sync_plot).setView(scroll)
            .setPositiveButton(android.R.string.ok,null).create(),false);
    }
    SyncPlot(StudioActivity a,List<Long> times,List<double[]> rows,int mask){
        super(a);this.times=times;this.rows=rows;point=rows.size()-1;
        setBackgroundColor(0xff122037);
        for(int id:new int[]{18,24,4,14,3,8,0,1,2,9,10,11,5,6,7})
            if((mask&(1<<id))!=0&&ids.size()<5)ids.add(id);
        if(ids.isEmpty())for(int k=0;k<PulseBoard.LABEL.length;k++)if((mask&(1<<k))!=0)ids.add(k);
        double worst=0;
        if(ids.contains(24))for(int i=0;i<rows.size();i++){
            double ms=rows.get(i)[24];
            if(ms>worst){point=i;worst=ms;}
        }
    }
    private float x(int i){
        long span=times.get(times.size()-1)-times.get(0);
        float fraction=span>0?(times.get(i)-times.get(0))/(float)span:0;
        return getWidth()*(.05f+.90f*Math.max(0,Math.min(1,fraction)));
    }
    @Override protected void onDraw(Canvas c){
        float unit=getHeight()/(48f+75*ids.size());
        p.setTextSize(Math.min(14*unit,getWidth()/23f));p.setColor(Color.WHITE);
        c.drawText(clock.format(new Date(times.get(point)))+"    "+(point+1)+" / "+rows.size(),getWidth()*.05f,24*unit,p);
        p.setStrokeWidth(unit);
        c.drawLine(x(point),32*unit,x(point),getHeight(),p);
        int lane=0;
        for(int id:ids){
            float top=(35+75*lane)*unit;
            p.setColor(colors[lane++%colors.length]);
            c.drawText(PulseBoard.LABEL[id]+"   "+PulseBoard.value(id,rows.get(point)[id]),getWidth()*.05f,top+14*unit,p);
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            for(double[] row:rows)if(Double.isFinite(row[id])){lo=Math.min(lo,row[id]);hi=Math.max(hi,row[id]);}
            float prev=Float.NaN;
            for(int i=0;i<rows.size();i++){
                double v=rows.get(i)[id];
                if(!Double.isFinite(v)){prev=Float.NaN;continue;}
                float y=top+unit*(60-(hi>lo?(float)((v-lo)/(hi-lo))*34:17));
                p.setStrokeWidth(2*unit);
                if(Float.isFinite(prev)&&times.get(i)>times.get(i-1))c.drawLine(x(i-1),prev,x(i),y,p);
                c.drawCircle(x(i),y,(i==point?4:1.2f)*unit,p);prev=y;
            }
        }
    }
}
