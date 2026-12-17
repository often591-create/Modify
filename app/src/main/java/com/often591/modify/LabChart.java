package com.often591.modify;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import static com.often591.modify.Desk.*;

final class LabChart extends View {
    private LabRun data;
    private int metric;
    private double limit;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float scale;
    LabChart(Context c){super(c);scale=c.getResources().getDisplayMetrics().density;}
    private LabRun.Stats stats;
    boolean hasValues(){return stats!=null&&stats.count>0;}
    private int selected=-1;
    private LabRanges ranges;
    void highlight(LabRanges value){ranges=value;invalidate();}
    java.util.function.IntConsumer seek;
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onTouchEvent(android.view.MotionEvent event){
        if(selected<0||data==null||data.rows.isEmpty()||seek==null)return false;
        int action=event.getActionMasked();
        if(action==android.view.MotionEvent.ACTION_CANCEL)return true;
        long end=data.rows.get(data.rows.size()-1).ms;
        long time=Math.round((event.getX()-4*scale)*end/Math.max(1,getWidth()-8*scale));
        int lo=0,hi=data.rows.size()-1;
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            if(data.rows.get(mid).ms<time)lo=mid+1;else hi=mid;
        }
        if(lo>0&&time-data.rows.get(lo-1).ms<data.rows.get(lo).ms-time)lo--;
        if(lo!=selected)seek.accept(lo);
        if(action==android.view.MotionEvent.ACTION_UP)performClick();
        return true;
    }
    void cursor(int index){selected=index;invalidate();}
    void display(LabRun run,int column,double threshold){
        data=run;metric=column;limit=threshold;
        stats=run==null?null:new LabRun.Stats(run.rows,column,-1,threshold);
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if(data==null||data.rows.isEmpty())return;
        LabRun.Stats s=stats;
        double lo=s.count==0?0:s.min,hi=s.count==0?1:s.max;
        if(hi==lo){lo--;hi++;}
        float top=16*scale,h=getHeight()-36*scale,w=getWidth()-8*scale;
        long end=Math.max(1,data.rows.get(data.rows.size()-1).ms);
        if(ranges!=null){
            for(int side=0;side<2;side++){
                float start=4*scale+w*data.rows.get(ranges.at(2*side)).ms/end;
                float stop=4*scale+w*data.rows.get(ranges.at(2*side+1)).ms/end;
                paint.setColor(side==0?blue(getContext()):0xffe29425);
                paint.setAlpha(54);
                canvas.drawRect(start,top,Math.max(start+2*scale,stop),top+h,paint);
                paint.setAlpha(255);
            }
        }
        if(s.count==0)return;
        paint.setStrokeWidth(scale);paint.setColor(edge(getContext()));
        for(int i=0;i<=4;i++)canvas.drawLine(0,top+i*h/4,w,top+i*h/4,paint);
        paint.setColor(Ui.muted(getContext()));paint.setTextSize(11*scale);
        canvas.drawText(LabRun.fmt(hi),0,12*scale,paint);
        canvas.drawText(LabRun.fmt(lo),0,getHeight()-4*scale,paint);
        String elapsed=LabRun.fmt(end/1000d)+" s";
        canvas.drawText(elapsed,w-paint.measureText(elapsed),getHeight()-4*scale,paint);
        if(limit>=lo&&limit<=hi){
            paint.setColor(Ui.dark(getContext())?0xffffb84a:0xffb75a13);
            float y=top+h*(float)((hi-limit)/(hi-lo));
            for(float x=0;x<w;x+=9*scale)canvas.drawLine(x,y,x+5*scale,y,paint);
        }
        float px=0,py=0;long last=-1;int phase=-1,source=-1;
        paint.setStrokeWidth(1.8f*scale);
        for(LabRun.Row row:data.rows){
            double value=row.values[metric];
            float x=4*scale+w*row.ms/end;
            paint.setColor(row.phase==0?blue(getContext()):Ui.dark(getContext())?0xff63dfbf:0xff00816c);
            if(row.phase!=phase){
                if(row.phase==1)canvas.drawLine(x,top,x,top+h,paint);
                phase=row.phase;last=-1;
            }
            if(!Double.isFinite(value)){last=-1;continue;}
            float y=top+h*(float)((hi-value)/(hi-lo));
            if(last>=0&&row.ms-last<=data.interval*2L&&(metric!=0||source==row.source))canvas.drawLine(px,py,x,y,paint);
            source=row.source;
            canvas.drawCircle(x,y,1.8f*scale,paint);px=x;py=y;last=row.ms;
        }
        if(selected>=0&&selected<data.rows.size()){
            LabRun.Row point=data.rows.get(selected);
            float x=4*scale+w*point.ms/end;
            paint.setColor(ink(getContext()));paint.setStrokeWidth(scale);
            canvas.drawLine(x,top,x,top+h,paint);
            double value=point.values[metric];
            if(Double.isFinite(value))canvas.drawCircle(x,top+h*(float)((hi-value)/(hi-lo)),4*scale,paint);
        }
    }
}
