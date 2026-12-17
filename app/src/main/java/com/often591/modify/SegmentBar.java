package com.often591.modify;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;

/** Use actual child bounds, including RTL and unequal widths after rounding. */
final class SegmentBar extends LinearLayout {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int rail,fill,inset,radius;
    private int selected=-1;
    private float position;
    private ValueAnimator slide;
    SegmentBar(Context c){
        super(c);
        rail=Palette.mix(Desk.canvas(c),Desk.blue(c),Ui.dark(c)?10:7);
        fill=Desk.paper(c);
        inset=Ui.dp(c,3);radius=Ui.dp(c,15);
        setWillNotDraw(false);setBaselineAligned(false);
    }
    void select(int index){
        if(index==selected||index<0||index>=getChildCount())return;
        int speed=Motion.speed(getContext());
        boolean move=selected>=0&&isLaidOut()&&isShown()&&speed!=0;
        selected=index;
        if(slide!=null)slide.cancel();
        if(!move){position=index;invalidate();return;}
        slide=ValueAnimator.ofFloat(position,index);
        slide.setDuration(speed==2?115:235);
        slide.setInterpolator(new PathInterpolator(.2f,.8f,.18f,1f));
        slide.addUpdateListener(a->{position=(float)a.getAnimatedValue();invalidate();});
        slide.start();
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        if(selected<0||selected>=getChildCount())return;
        int i=(int)position;
        View a=getChildAt(i),b=getChildAt(Math.min(i+1,getChildCount()-1));
        float fraction=position-i;
        float x=a.getLeft()+fraction*(b.getLeft()-a.getLeft());
        float end=a.getRight()+fraction*(b.getRight()-a.getRight());
        paint.setColor(rail);
        c.drawRoundRect(0,inset,getWidth(),getHeight()-inset,radius,radius,paint);
        paint.setColor(fill);
        c.drawRoundRect(x+inset,2*inset,end-inset,getHeight()-2*inset,radius-inset,radius-inset,paint);
    }
    @Override protected void onDetachedFromWindow(){
        if(slide!=null)slide.cancel();
        position=Math.max(0,selected);
        super.onDetachedFromWindow();
    }
}
