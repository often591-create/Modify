package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.ImageView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.*;
import java.io.*;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ClockLatencyTest {
    private static long now(){ return SystemClock.elapsedRealtimeNanos(); }
    private static Object field(Object o,String name){
        try {
            java.lang.reflect.Field f=o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch(Exception e){throw new AssertionError(e);}
    }

    @Test public void pair() throws Exception {
        String bg=InstrumentationRegistry.getArguments().getString("clockPair");
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT>=29 && bg!=null);
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context app=inst.getTargetContext();
        assertEquals("1",android.os.Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk") || Build.HARDWARE.startsWith("ranchu")?"1":"0");
        File file=new File(app.getNoBackupFilesDir(),"desk-clock-media");
        if(bg.equals("black")) assertTrue(!file.exists()||file.delete());
        else try(FileOutputStream out=new FileOutputStream(file)){
            if(bg.equals("photo")){
                Bitmap b=Bitmap.createBitmap(1080,2400,Bitmap.Config.ARGB_8888);
                int[] row=new int[1080];
                for(int y=0;y<2400;y++){
                    for(int x=0;x<1080;x++)row[x]=android.graphics.Color.rgb(x/5,y/10,(x+y)/14);
                    b.setPixels(row,0,1080,0,y,1080,1);
                }
                assertTrue(b.compress(Bitmap.CompressFormat.JPEG,92,out));
                b.recycle();
            }else try(InputStream in=inst.getContext().getAssets().open("public-samples/rabbit320.mp4")){
                int n;byte[] buf=new byte[65536];
                while((n=in.read(buf))>0)out.write(buf,0,n);
            }
        }
        app.getSharedPreferences("home",0).edit().putBoolean("pro",true).putBoolean("remember",false).commit();
        ActivityLifecycleMonitor monitor=ActivityLifecycleMonitorRegistry.getInstance();
        try(ActivityScenario<MainActivity> home=ActivityScenario.launch(MainActivity.class)){
            for(String kind:new String[]{"cold","warm"}){
                Thread.sleep(900);
                home.onActivity(a->{
                    View v=a.getWindow().getDecorView().findViewWithTag("tool.CLOCK");
                    v.requestRectangleOnScreen(new android.graphics.Rect(0,0,v.getWidth(),v.getHeight()),true);
                });
                inst.waitForIdleSync();
                Thread.sleep(400);
                long[] t=new long[7];
                Activity[] target=new Activity[1];
                CountDownLatch done=new CountDownLatch(1);
                ActivityLifecycleCallback cb=(a,s)->{
                    if(!(a instanceof ClockActivity))return;
                    if(s==Stage.PRE_ON_CREATE)t[1]=now();
                    if(s==Stage.RESUMED)t[3]=now();
                    if(s!=Stage.CREATED)return;
                    t[2]=now();
                    target[0]=a;
                    View v=a.findViewById(android.R.id.content);
                    v.getViewTreeObserver().addOnPreDrawListener(()->{
                        if(t[5]==0&&v.isShown()&&v.getAlpha()>0&&v.getTransitionAlpha()>0&&v.getWidth()>0&&v.getHeight()>0){
                            long draw=now();
                            v.getViewTreeObserver().registerFrameCommitCallback(()->{
                                if(t[5]==0&&target[0]==a){ t[4]=draw;t[5]=now();done.countDown(); }
                            });
                        }
                        return true;
                    });
                };
                inst.runOnMainSync(()->monitor.addLifecycleCallback(cb));
                try {
                    home.onActivity(a->{
                        View v=a.getWindow().getDecorView().findViewWithTag("tool.CLOCK");
                        t[0]=now();assertTrue(v.performClick());
                    });
                    assertTrue(done.await(10,TimeUnit.SECONDS));
                    if(bg.equals("black"))t[6]=t[5];
                    else {
                        CountDownLatch ready=new CountDownLatch(1);
                        inst.runOnMainSync(new Runnable(){
                            public void run(){
                                ViewGroup layer=(ViewGroup)field(field(target[0],"backdrop"),"layer");
                                View child=layer.getChildAt(0);
                                if(bg.equals("photo")?child instanceof ImageView && ((ImageView)child).getDrawable()!=null:
                                    child instanceof TextureView && ((TextureView)child).isAvailable() && field(target[0],"adaptiveInk")!=null){
                                    t[6]=now();ready.countDown();
                                }else layer.postDelayed(this,16);
                            }
                        });
                        assertTrue(ready.await(8,TimeUnit.SECONDS));
                    }
                    Bundle b=new Bundle();
                    String row=bg+","+kind+","+android.os.Process.myPid()+","+file.length();
                    for(int i=1;i<t.length;i++)row+=","+((t[i]-t[0])/1000);
                    b.putString("clockTiming",row);
                    inst.sendStatus(2,b);
                    Thread.sleep(850);
                    inst.runOnMainSync(()->{
                        if(bg.equals("black")){
                            View root=target[0].findViewById(android.R.id.content);
                            assertEquals(android.graphics.Color.BLACK,
                                ((android.graphics.drawable.ColorDrawable)root.getBackground()).getColor());
                        }
                        target[0].finish();
                    });
                    inst.waitForIdleSync();
                }finally{inst.runOnMainSync(()->monitor.removeLifecycleCallback(cb));}
            }
        }
    }
}
