package com.often591.modify;

import static org.junit.Assert.*;
import android.content.*;
import android.graphics.*;
import android.media.MediaPlayer;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import org.junit.Test;

/** Explicit isolated-emulator checks. Create private test media and delete only the test rows. */
public final class DeskMediaTest {
    private final android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    private final Context app=inst.getTargetContext();
    private final File wallpaper=new File(app.getNoBackupFilesDir(),"desk-clock-media");

    private Uri fixture(boolean video) throws Exception {
        ContentResolver resolver=app.getContentResolver();
        ContentValues values=new ContentValues();
        values.put("_display_name","Modify-clock-test-"+System.nanoTime()+(video?".mp4":".png"));
        values.put("mime_type",video?"video/mp4":"image/png");
        Uri uri=resolver.insert(video?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        assertNotNull(uri);
        try(OutputStream out=resolver.openOutputStream(uri)){
            if(video){
                try(InputStream in=inst.getContext().getAssets().open("public-samples/rabbit320.mp4")){
                    byte[] buf=new byte[65536];int n;
                    while((n=in.read(buf))>0)out.write(buf,0,n);
                }
            }else{
                Bitmap white=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);
                white.eraseColor(0xfff4f5ed);
                assertTrue(white.compress(Bitmap.CompressFormat.PNG,100,out));
                white.recycle();
            }
        }catch(Exception e){resolver.delete(uri,null,null);throw e;}
        return uri;
    }
    private void shot(String name) throws Exception {
        Bitmap bitmap=inst.getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        int top=bitmap.getPixel(bitmap.getWidth()/2,3);
        if(name.equals("clock-black"))assertTrue(Color.red(top)<10);
        if(name.equals("clock-photo"))assertTrue(Color.red(top)>225);
        try(OutputStream out=new FileOutputStream(new File(app.getExternalFilesDir(null),name+".png"))){
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
        }finally{bitmap.recycle();}
    }
    private static Object field(Object obj,String name){
        try{
            java.lang.reflect.Field f=obj.getClass().getDeclaredField(name);
            f.setAccessible(true);return f.get(obj);
        }catch(Exception e){throw new AssertionError(e);}
    }
    private static MediaPlayer player(ClockActivity a){
        return (MediaPlayer)field(field(a,"backdrop"),"player");
    }
    private static TextView digits(ClockActivity a){
        return a.getWindow().getDecorView().findViewWithTag("clock.time");
    }
    private void waitFor(ActivityScenario<ClockActivity> s,java.util.function.Predicate<ClockActivity> ready) throws Exception {
        boolean[] done={false};
        for(int i=0;i<100;i++){
            s.onActivity(a->done[0]=ready.test(a));
            if(done[0])return;
            Thread.sleep(150);
        }
        fail("Clock state did not settle");
    }
    @Test public void followDisplayAndKeepDateNearDigits() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        SharedPreferences prefs=app.getSharedPreferences("clock",0);
        assertFalse("Use a clean device with the default orientation",prefs.contains("landscape"));
        try(ActivityScenario<ClockActivity> scene=ActivityScenario.launch(ClockActivity.class)){
            Thread.sleep(900);
            scene.onActivity(a->{
                assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,a.getRequestedOrientation());
                View root=a.getWindow().getDecorView();
                TextView t=digits(a),date=root.findViewWithTag("clock.date");
                assertTrue(t.getLayout().getLineWidth(0)>t.getWidth()*.85);
                assertEquals(0,t.getLayout().getEllipsisCount(0));
                assertTrue(date.isShown()&&date.getTop()>=t.getBottom());
                assertTrue(date.getLayout().getLineWidth(0)<=date.getWidth()-date.getPaddingLeft()-date.getPaddingRight()+1);
                assertTrue("Digit region too tall in portrait",t.getHeight()<=root.getWidth());
                assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);
            });
            shot("clock-auto");
        }
    }

    @Test public void imageMovieAndLifecycle() throws Exception {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=30&&
                "true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        assertFalse("Use a clean test device",wallpaper.exists());
        Uri photo=fixture(false),movie=null;
        SharedPreferences prefs=app.getSharedPreferences("clock",0);
        boolean had=prefs.contains("landscape"),previous=prefs.getBoolean("landscape",false);
        try{
            prefs.edit().putBoolean("landscape",true).apply();
            movie=fixture(true);
            final Uri video=movie;
            try(ActivityScenario<ClockActivity> s=ActivityScenario.launch(ClockActivity.class)){
                s.onActivity(a->{
                    View root=a.getWindow().getDecorView();
                    for(String tag:new String[]{"clock.settings","clock.timer","clock.world",ToolFinder.TAG}){
                        View button=root.findViewWithTag(tag);
                        assertEquals(.31f,button.getAlpha(),.01f);
                    }
                });
                Thread.sleep(3800);
                shot("clock-black");
                s.onActivity(a->{
                    TextView v=digits(a);
                    View root=a.getWindow().getDecorView();
                    assertTrue(root.getWidth()>root.getHeight());
                    assertNull(a.getActionBar());
                    int[] xy=new int[2];
                    ((ClockStage)field(a,"stage")).getLocationOnScreen(xy);
                    assertEquals(0,xy[1]);
                    assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);
                    assertFalse(root.getRootWindowInsets().isVisible(WindowInsets.Type.statusBars()));
                    assertFalse(root.getRootWindowInsets().isVisible(WindowInsets.Type.navigationBars()));
                    assertTrue(v.getLayout().getEllipsisCount(0)==0);
                    assertTrue(v.getLayout().getLineWidth(0)>v.getWidth()*.85);
                    TextView date=root.findViewWithTag("clock.date");
                    assertTrue(date.isShown()&&date.getTop()>=v.getBottom());
                    assertEquals(0,date.getLayout().getEllipsisCount(0));
                    assertTrue(date.getLayout().getLineWidth(0)<root.getWidth()*.8f);
                    assertTrue(root.findViewWithTag("clock.settings").getAlpha()<.5f);
                    ((View)v.getParent()).performClick();
                });
                Thread.sleep(500);
                shot("clock-controls");
                s.onActivity(a->{
                    assertTrue(a.getWindow().getDecorView().findViewWithTag("clock.settings").getAlpha()>.9f);
                    View root=a.getWindow().getDecorView();
                    View light=root.findViewWithTag("clock.theme"),calendar=root.findViewWithTag("clock.calendar"),
                        format=root.findViewWithTag("clock.format");
                    assertTrue(light.isShown()&&light.performClick());
                    assertEquals(0xff484848,digits(a).getCurrentTextColor());
                    assertTrue(calendar.performClick());
                    assertFalse(root.findViewWithTag("clock.date").isShown());
                    assertTrue(calendar.performClick());
                    assertTrue(root.findViewWithTag("clock.date").isShown());
                    boolean old=(Boolean)field(a,"h24");
                    assertTrue(format.performClick());
                    assertNotEquals(old,field(a,"h24"));
                    assertTrue(format.performClick());
                });
                Thread.sleep(3600);
                shot("clock-light");
                s.onActivity(a->{
                    View root=a.getWindow().getDecorView();
                    assertFalse(root.findViewWithTag("clock.theme").isShown());
                    assertTrue(((View)digits(a).getParent()).performClick());
                    assertTrue(root.findViewWithTag("clock.theme").performClick());
                    assertEquals(Color.WHITE,digits(a).getCurrentTextColor());
                    a.onActivityResult(1305,-1,new Intent().setData(photo));
                });
                waitFor(s,a->digits(a).getCurrentTextColor()==0xff101418);
                Thread.sleep(750);
                shot("clock-photo");
                s.onActivity(a->{
                    a.choosePalette(1);
                    assertTrue(wallpaper.exists());
                    assertEquals(0xff082f59,digits(a).getCurrentTextColor());
                    a.choosePalette(0);
                });
                s.recreate();
                waitFor(s,a->digits(a).getCurrentTextColor()==0xff101418);
                s.onActivity(a->a.onActivityResult(1306,-1,new Intent().setData(video)));
                waitFor(s,a->player(a)!=null&&player(a).isPlaying());
                Thread.sleep(1000);
                s.onActivity(a->{assertNotNull(field(a,"adaptiveInk"));assertTrue(player(a).isLooping());});
                CostListener.Reading cost=new CostListener.Reading();
                Thread.sleep(6000);
                cost.finish("live.movie");
                shot("clock-movie");
                s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                s.onActivity(a->assertNull(player(a)));
                CostListener.Reading paused=new CostListener.Reading();
                Thread.sleep(4000);
                paused.finish("paused.movie");
                s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                waitFor(s,a->player(a)!=null&&player(a).isPlaying());
                s.onActivity(a->((ClockBackdrop)field(a,"backdrop")).clear());
                waitFor(s,a->player(a)==null&&!wallpaper.exists());
            }
        }finally{
            if(had)prefs.edit().putBoolean("landscape",previous).apply();
            else prefs.edit().remove("landscape").apply();
            app.getContentResolver().delete(photo,null,null);
            if(movie!=null)app.getContentResolver().delete(movie,null,null);
            if(wallpaper.exists())assertTrue(wallpaper.delete());
        }
    }
}
