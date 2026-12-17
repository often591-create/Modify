package com.often591.modify;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Draw only the visible preview. Both sides share one bitmap and one transform. */
final class PhotoFocus extends View {
    private final Bitmap image;
    private final Paint plain=new Paint(Paint.FILTER_BITMAP_FLAG),graded=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint rule=new Paint();
    private final RectF target=new RectF();
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;
    private float zoom=1,dx,dy,boundary=.5f;
    private android.animation.ValueAnimator animation;
    private PhotoFocus(Activity a,Bitmap source,ColorFilter filter){
        super(a);
        image=source;graded.setColorFilter(filter);
        setBackgroundColor(Color.BLACK);
        rule.setColor(Color.WHITE);rule.setStrokeWidth(Ui.dp(a,2));
        setContentDescription(a.getString(R.string.focus_tip));
        pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                setZoom(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY());
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        gestures=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onScroll(MotionEvent first,MotionEvent e,float x,float y){
                if(!pinch.isInProgress()&&e.getPointerCount()==1){dx-=x;dy-=y;layoutImage();}
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){animateZoom(1,e.getX(),e.getY());return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){return performClick();}
        });
        setOnClickListener(v->animateZoom(zoom>1?1:2,getWidth()/2f,getHeight()/2f));
    }
    private void setZoom(float value,float x,float y){
        float next=Math.max(1,Math.min(8,value));
        dx=(dx+getWidth()/2f-x)*next/zoom+x-getWidth()/2f;
        dy=(dy+getHeight()/2f-y)*next/zoom+y-getHeight()/2f;
        zoom=next;layoutImage();
    }
    private void animateZoom(float end,float x,float y){
        if(animation!=null)animation.cancel();
        int speed=Motion.speed(getContext());
        if(speed==0){setZoom(end,x,y);return;}
        animation=android.animation.ValueAnimator.ofFloat(zoom,end);
        animation.setDuration(speed==2?110:210);
        animation.addUpdateListener(anim->setZoom((float)anim.getAnimatedValue(),x,y));
        animation.start();
    }
    @Override protected void onDetachedFromWindow(){
        if(animation!=null)animation.cancel();
        super.onDetachedFromWindow();
    }
    @Override public boolean performClick(){return super.performClick();}
    @Override public boolean onTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&animation!=null)animation.cancel();
        pinch.onTouchEvent(event);gestures.onTouchEvent(event);return true;
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){layoutImage();}
    private void layoutImage(){
        float scale=zoom*Math.min((float)getWidth()/image.getWidth(),(float)getHeight()/image.getHeight());
        float w=image.getWidth()*scale,h=image.getHeight()*scale;
        float mx=Math.max(0,(w-getWidth())/2),my=Math.max(0,(h-getHeight())/2);
        dx=Math.max(-mx,Math.min(mx,dx));dy=Math.max(-my,Math.min(my,dy));
        float left=(getWidth()-w)/2+dx,top=(getHeight()-h)/2+dy;
        target.set(left,top,left+w,top+h);invalidate();
    }
    @Override protected void onDraw(Canvas c){
        float x=getWidth()*boundary;
        c.save();c.clipRect(0,0,x,getHeight());c.drawBitmap(image,null,target,plain);c.restore();
        c.save();c.clipRect(x,0,getWidth(),getHeight());c.drawBitmap(image,null,target,graded);c.restore();
        if(boundary>0&&boundary<1)c.drawLine(x,0,x,getHeight(),rule);
    }
    static Dialog show(Activity a,Bitmap image,ColorFilter filter){
        Dialog dialog=new Dialog(a,android.R.style.Theme_DeviceDefault_NoActionBar);
        LinearLayout box=Desk.line(a,false);box.setBackgroundColor(Color.BLACK);Desk.pad(box,8,8);
        box.setFitsSystemWindows(true);
        PhotoFocus view=new PhotoFocus(a,image,filter);
        box.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        TextView hint=Ui.text(box,a.getString(R.string.focus_tip),13);hint.setTextColor(Color.WHITE);
        SeekBar slider=new SeekBar(dialog.getContext());slider.setMax(100);slider.setProgress(50);
        slider.setContentDescription(a.getString(R.string.grade_balance));box.addView(slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){view.boundary=n/100f;view.invalidate();}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
        LinearLayout row=Desk.line(a,true);box.addView(row);
        for(float z:new float[]{1,2,4}){
            Button key=Ui.button(row,z==1?a.getString(R.string.focus_fit):(int)z+"×",
                    v->view.animateZoom(z,view.getWidth()/2f,view.getHeight()/2f));
            key.setLayoutParams(Desk.flex());
        }
        Ui.button(row,a.getString(R.string.focus_close),v->dialog.dismiss()).setLayoutParams(Desk.flex());
        dialog.setContentView(box);dialog.show();
        dialog.getWindow().setLayout(-1,-1);
        Motion.enter(view,2);
        return dialog;
    }
}
