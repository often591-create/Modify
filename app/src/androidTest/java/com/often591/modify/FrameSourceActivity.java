package com.often591.modify;

import android.app.Activity;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;

/** A separate test-only process presents a moving disc on a SurfaceView for at most 12s. */
public class FrameSourceActivity extends Activity implements Choreographer.FrameCallback {
    private SurfaceView view;
    private long start,previous;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        view=new SurfaceView(this);setContentView(view);
        view.getHolder().setFixedSize(480,320);
        paint.setColor(0xff70e1cf);
    }
    @Override protected void onResume(){super.onResume();Choreographer.getInstance().postFrameCallback(this);}
    @Override protected void onPause(){Choreographer.getInstance().removeFrameCallback(this);super.onPause();}
    @Override public void doFrame(long nanos){
        if(start==0)start=nanos;
        if(nanos-start>12000000000L){finish();return;}
        // Cap the producer independently of the display refresh rate.
        if(nanos-previous>=32000000L&&view.getHolder().getSurface().isValid()){
            previous=nanos;
            Canvas canvas=view.getHolder().lockCanvas();
            if(canvas!=null)try{
                canvas.drawColor(0xff132a40);
                canvas.drawCircle(240+180*(float)Math.sin((nanos-start)/300000000d),160,30,paint);
            }finally{view.getHolder().unlockCanvasAndPost(canvas);}
        }
        Choreographer.getInstance().postFrameCallback(this);
    }
}
