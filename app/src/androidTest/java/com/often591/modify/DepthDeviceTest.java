package com.often591.modify;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.often591.modify.wifi.data.Store;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.Assert.*;

/** Android integration tests using isolated inputs. Never issue remote commands or transmit IR. */
@RunWith(AndroidJUnit4.class)
public final class DepthDeviceTest {
    private final Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    private static View welcomeWindow(MainActivity a){
        android.app.AlertDialog dialog=get(a,"popup");
        assertNotNull(dialog);assertTrue(dialog.isShowing());
        View decor=dialog.getWindow().getDecorView();
        assertTrue(decor.isAttachedToWindow());assertTrue(decor.isShown());
        return decor;
    }
    @org.junit.Before public void existingHome(){
        android.content.SharedPreferences home=inst.getTargetContext().getSharedPreferences("home",0);
        home.edit().putBoolean("pro",false).apply();
    }
    private static Field field(Object target,String name){
        try{
            Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f;
        }catch(Exception ex){throw new AssertionError(ex);}
    }
    @SuppressWarnings("unchecked") private static <T> T get(Object target,String name){
        try{return (T)field(target,name).get(target);}catch(Exception ex){throw new AssertionError(ex);}
    }
    private static void set(Object target,String name,Object value){
        try{field(target,name).set(target,value);}catch(Exception ex){throw new AssertionError(ex);}
    }
    private static void call(Object target,String name,Class<?>[] types,Object... args){
        try{
            Method m=target.getClass().getDeclaredMethod(name,types);
            m.setAccessible(true);m.invoke(target,args);
        }catch(Exception ex){throw new AssertionError(ex);}
    }
    private static void call(Object target,String name){call(target,name,new Class<?>[0]);}

    // API 26 has no public WindowInspector. This compatibility path is confined to the test APK.
    @SuppressWarnings("unchecked") private static List<View> roots(){
        if(Build.VERSION.SDK_INT>=29)return android.view.inspector.WindowInspector.getGlobalWindowViews();
        try{
            Class<?> cls=Class.forName("android.view.WindowManagerGlobal");
            Object manager=cls.getMethod("getInstance").invoke(null);
            return new ArrayList<>((List<View>)get(manager,"mViews"));
        }catch(Exception ex){throw new AssertionError(ex);}
    }
    private static View top(){
        List<View> all=roots();
        for(int i=all.size()-1;i>=0;i--)if(all.get(i).getVisibility()==View.VISIBLE)return all.get(i);
        throw new AssertionError("Missing active window");
    }
    private static <T extends View> void collect(View v,Class<T> type,List<T> result){
        if(type.isInstance(v))result.add(type.cast(v));
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)collect(group.getChildAt(i),type,result);
        }
    }
    private static <T extends View> List<T> all(Class<T> type){
        List<T> result=new ArrayList<>();collect(top(),type,result);return result;
    }
    private static String texts(){
        StringBuilder text=new StringBuilder();
        for(TextView t:all(TextView.class))text.append(t.getText()).append('\n');
        return text.toString();
    }
    private static void click(Activity a,int label){
        String title=a.getString(label);
        for(Button b:all(Button.class))if(b.getText().toString().startsWith(title)&&b.isEnabled()){
            assertTrue(b.performClick());return;
        }
        throw new AssertionError("No enabled button "+title);
    }
    private static void ok(){View v=top().findViewById(android.R.id.button1);assertNotNull(v);assertTrue(v.performClick());}
    private static ListView table(){
        List<ListView> lists=all(ListView.class);assertFalse(lists.isEmpty());return lists.get(0);
    }
    private static void select(int n){
        ListView v=table();int pos=n+v.getHeaderViewsCount();
        assertTrue(v.getCount()>pos);assertTrue(v.performItemClick(v.getChildAt(pos),pos,v.getItemIdAtPosition(pos)));
    }
    private void settle(){
        inst.waitForIdleSync();
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        Shell.background(()->Shell.ui(done::countDown));
        try{assertTrue(done.await(15,java.util.concurrent.TimeUnit.SECONDS));}
        catch(InterruptedException e){throw new AssertionError(e);}
        inst.waitForIdleSync();
    }
    @SafeVarargs private final <T extends Activity> void screen(Class<T> type,ActivityScenario.ActivityAction<T>... steps){
        try(ActivityScenario<T> scenario=ActivityScenario.launch(new Intent(inst.getTargetContext(),type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            settle();
            for(ActivityScenario.ActivityAction<T> step:steps){scenario.onActivity(step);settle();}
            // Route Back through Android so the IME and predictive Back dispatcher participate.
            View[] page=new View[1];
            scenario.onActivity(a->page[0]=a.getWindow().getDecorView());
            for(int attempt=0;attempt<=8;attempt++){
                View[] focused={null};
                // A dialog enters the window list before the system routes input to it.
                // During dismissal the reverse can happen. Never send Back in either gap.
                for(int tick=0;tick<120&&focused[0]==null;tick++){
                    inst.runOnMainSync(()->{
                        List<View> windows=roots();
                        for(int i=windows.size()-1;i>=0;i--){
                            View root=windows.get(i);
                            if(root.getVisibility()!=View.VISIBLE||!root.isAttachedToWindow())continue;
                            if(root.hasWindowFocus())focused[0]=root;
                            break;
                        }
                    });
                    if(focused[0]==null)android.os.SystemClock.sleep(50);
                }
                assertNotNull("No focused window in "+type.getSimpleName(),focused[0]);
                if(focused[0]==page[0])break;
                assertTrue("Modal still open in "+type.getSimpleName(),attempt<8);
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                android.os.SystemClock.sleep(350);
                settle();
            }
            scenario.onActivity(a->assertSame(page[0],top()));
        }
    }
    @Test public void cardOpensVisibleToolAndReturnsToSameBounds(){
        android.content.SharedPreferences p=inst.getTargetContext().getSharedPreferences("home",0);
        String recent=p.getString("recent",null);
        Instrumentation.ActivityMonitor monitor=inst.addMonitor(ConvertActivity.class.getName(),null,false);
        final int[][] from={null};
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            settle();
            scenario.onActivity(a->{
                View card=a.getWindow().getDecorView().findViewWithTag("tool.CONVERT");
                assertNotNull(card);
                card.requestRectangleOnScreen(new android.graphics.Rect(0,0,card.getWidth(),card.getHeight()),true);
            });
            settle();
            scenario.onActivity(a->{
                View card=a.getWindow().getDecorView().findViewWithTag("tool.CONVERT");
                from[0]=Origin.capture(a,card);assertNotNull(from[0]);
                assertTrue(card.performClick());
            });
            Activity tool=inst.waitForMonitorWithTimeout(monitor,10000);
            assertNotNull(tool);
            try{
                settle();
                android.os.SystemClock.sleep(900);
                inst.runOnMainSync(()->{
                    View page=tool.findViewById(android.R.id.content);
                    assertTrue(page.isShown());
                    assertEquals(1f,page.getAlpha(),.001f);
                    assertEquals(1f,page.getScaleX(),.001f);
                    assertEquals(0f,page.getTranslationY(),.001f);
                    if(Motion.speed(tool)>0&&p.getBoolean("origin",true)){
                        assertTrue(Origin.active(tool));
                        android.graphics.drawable.Drawable background=tool.getWindow().getDecorView().getBackground();
                        assertNotNull(background);
                        assertTrue(background.getAlpha()>0);
                    }
                });
                if(android.os.Build.VERSION.SDK_INT>=34&&Motion.speed(tool)>0&&p.getBoolean("origin",true)){
                    android.graphics.drawable.Drawable[] background=new android.graphics.drawable.Drawable[1];
                    inst.runOnMainSync(()->{
                        background[0]=((View)tool.findViewById(android.R.id.content).getParent()).getBackground();
                        GestureCheck.cancel(tool);
                    });
                    android.os.SystemClock.sleep(450);
                    inst.runOnMainSync(()->{
                        View page=tool.findViewById(android.R.id.content);
                        assertSame(background[0],((View)page.getParent()).getBackground());
                        assertEquals(1f,page.getScaleX(),.001f);
                        assertEquals(1f,page.getAlpha(),.001f);
                        assertEquals(0f,page.getTranslationY(),.001f);
                    });
                }
            }finally{inst.runOnMainSync(tool::finishAfterTransition);}
            for(int n=0;n<100&&!tool.isDestroyed();n++)android.os.SystemClock.sleep(60);
            settle();
            scenario.onActivity(a->{
                View card=a.getWindow().getDecorView().findViewWithTag("tool.CONVERT");
                assertArrayEquals(from[0],Origin.capture(a,card));
                assertEquals(1f,a.findViewById(android.R.id.content).getAlpha(),.001f);
            });
        }finally{inst.removeMonitor(monitor);p.edit().putString("recent",recent).apply();}
    }
    @Test public void originUsesVisibleCardNotItsRow(){
        screen(MainActivity.class,a->{
            View decor=a.getWindow().getDecorView();
            View card=decor.findViewWithTag("tool.WORKBENCH");
            assertNotNull(card);
            card.requestRectangleOnScreen(new android.graphics.Rect(0,0,card.getWidth(),card.getHeight()),true);
            int[] bounds=Origin.capture(a,card);
            assertTrue(Origin.valid(bounds));
            android.graphics.Rect actual=new android.graphics.Rect();
            assertTrue(card.getGlobalVisibleRect(actual));
            assertEquals(actual,new android.graphics.Rect(bounds[0],bounds[1],bounds[2],bounds[3]));
            assertNull(Origin.capture(a,new View(a)));
            assertFalse(Origin.valid(new int[]{2,1,1,5,8,8}));
            assertFalse(Origin.valid(new int[]{0,1,12,8,8,8}));
            assertFalse(Origin.valid(new int[]{1,2}));
            assertTrue(a.getWindow().hasFeature(Window.FEATURE_ACTIVITY_TRANSITIONS));
        });
    }
    @Test public void phoneZoomPreservesThePageForWideAndNarrowSources(){
        assertEquals(.12f,Origin.startScale(1000,90,1000,2000),.001f);
        assertEquals(.18f,Origin.startScale(460,360,1000,2000),.001f);
        assertEquals(.2f,Origin.startScale(400,800,2000,1000),.001f);
        assertEquals(.35f,Origin.startScale(900,1200,1000,2000),.001f);
        assertEquals(0,Origin.duration(0,false));
        assertTrue(Origin.duration(1,false)<Origin.duration(1,true));
        assertTrue(Origin.duration(2,true)<Origin.duration(1,true));
    }
    @Test public void originAnimationReturnsToSameCenterAndResets(){
        screen(MainActivity.class,a->{
            ViewGroup decor=(ViewGroup)a.getWindow().getDecorView();
            ViewGroup page=a.findViewById(android.R.id.content);
            int w=decor.getWidth(),h=decor.getHeight();
            int[] bounds={w/2,h/2,3*w/4,3*h/4,w,h};
            ViewOutlineProvider outline=page.getOutlineProvider();
            boolean clip=page.getClipToOutline();
            Origin origin=new Origin(bounds,1);
            if(android.animation.ValueAnimator.areAnimatorsEnabled())page.setAlpha(0f);
            android.animation.ValueAnimator enter=(android.animation.ValueAnimator)origin.onAppear(decor,page,null,null);
            if(!android.animation.ValueAnimator.areAnimatorsEnabled()){assertNull(enter);return;}
            assertNotNull(enter);
            assertEquals(page.getScaleX(),page.getScaleY(),0f);
            assertEquals(.25f,page.getScaleX(),.02f);
            float x=page.getTranslationX(),y=page.getTranslationY();
            assertTrue(x>0&&y>0);
            enter.start();
            float last=0;
            for(int i=1;i<=9;i++){
                enter.setCurrentPlayTime(enter.getDuration()*i/10);
                assertEquals(page.getScaleX(),page.getScaleY(),.0001f);
                assertTrue(page.getScaleX()>=last);
                last=page.getScaleX();
                assertSame(outline,page.getOutlineProvider());
                assertEquals(clip,page.getClipToOutline());
            }
            enter.end();assertEquals(1,page.getAlpha(),0f);
            assertEquals(1,page.getScaleX(),0f);
            android.animation.ValueAnimator exit=(android.animation.ValueAnimator)origin.onDisappear(decor,page,null,null);
            exit.start();exit.setCurrentPlayTime(exit.getDuration()-1);
            assertEquals(x,page.getTranslationX(),2f);assertEquals(y,page.getTranslationY(),2f);
            exit.cancel();
            assertEquals(0,page.getTranslationX(),0f);assertEquals(0,page.getTranslationY(),0f);
            assertEquals(1,page.getAlpha(),0f);assertEquals(1,page.getScaleX(),0f);
            bounds[4]++;
            assertNull(origin.onDisappear(decor,page,null,null));
        });
    }
    @Test public void recentOrderStaysUntilTabIsReopened(){
        android.content.SharedPreferences p=inst.getTargetContext().getSharedPreferences("home",0);
        String before=p.getString("recent",null);
        try{
            p.edit().putString("recent","CONVERT,INSTALL").apply();
            screen(MainActivity.class,a->{
                View root=a.getWindow().getDecorView();
                root.findViewWithTag("home.more").performClick();
                root.findViewWithTag("home.tab.2").performClick();
                assertEquals("CONVERT,INSTALL",get(a,"recentSnapshot"));
                p.edit().putString("recent","INSTALL,CONVERT").apply();
                call(a,"render");
                assertEquals("CONVERT,INSTALL",get(a,"recentSnapshot"));
                root.findViewWithTag("home.tab.2").performClick();
                assertEquals("INSTALL,CONVERT",get(a,"recentSnapshot"));
            });
        }finally{p.edit().putString("recent",before).apply();}
    }
    @Test public void zoomSelectorPreviewsWithoutSaving(){
        screen(MainActivity.class,a->call(a,"experience"),a->{
            int before=ZoomMotion.current(a);
            CheckBox enabled=top().findViewWithTag("motion.origin");
            enabled.setChecked(true);
            Spinner styles=top().findViewWithTag("zoom.styles");
            assertEquals(5,styles.getCount());
            assertEquals(before,styles.getSelectedItemPosition());
            View stage=top().findViewWithTag("zoom.stage");
            for(int i=0;i<5;i++){
                styles.setSelection(i);
                assertTrue(stage.performClick());
                assertEquals(before,ZoomMotion.current(a));
            }
            enabled.setChecked(false);assertFalse(stage.isShown());
            top().findViewById(android.R.id.button2).performClick();
            assertEquals(before,ZoomMotion.current(a));
        });
    }
    @Test public void zoomModesCancelCleanlyAndPreserveScale(){
        screen(MainActivity.class,a->{
            assertEquals(ZoomMotion.SOFT,ZoomMotion.safe(77));
            assertEquals(1f,ZoomMotion.spring(1),0);
            assertTrue(ZoomMotion.spring(.47f)>1);
            ViewGroup page=a.findViewById(android.R.id.content);
            ViewOutlineProvider outline=page.getOutlineProvider();
            boolean clip=page.getClipToOutline();
            View home=new View(a);
            android.graphics.Rect anchor=new android.graphics.Rect(20,50,92,122);
            for(int mode=0;mode<=4;mode++){
                for(int speed=0;speed<=2;speed++)for(int percent:new int[]{60,100,150}){
                    int open=Math.round(ZoomMotion.duration(mode,speed,true)*(percent/100f));
                    assertTrue(Origin.backgroundMillis(mode,speed,percent,true)>=open);
                    if(speed==0)assertEquals(0,Origin.backgroundMillis(mode,speed,percent,true));
                    assertEquals(Math.round(ZoomMotion.duration(mode,speed,false)*(percent/100f)),
                        Origin.backgroundMillis(mode,speed,percent,false));
                }
                assertTrue(ZoomMotion.duration(mode,2,true)<ZoomMotion.duration(mode,1,true));
                assertNull(ZoomMotion.create(page,home,anchor,null,mode,0,true));
                for(boolean opening:new boolean[]{true,false}){
                    android.animation.ValueAnimator animator=ZoomMotion.create(page,home,anchor,
                            Module.CONVERT,mode,1,opening);
                    if(!android.animation.ValueAnimator.areAnimatorsEnabled()){assertNull(animator);continue;}
                    animator.start();animator.setCurrentPlayTime(animator.getDuration()/3);
                    assertEquals(page.getScaleX(),page.getScaleY(),.0001f);
                    if(mode>0){assertTrue(home.getScaleX()<1);assertTrue(home.getAlpha()<1);}
                    animator.cancel();
                    assertSame(outline,page.getOutlineProvider());assertEquals(clip,page.getClipToOutline());
                    for(View v:new View[]{page,home}){
                        assertEquals(1f,v.getAlpha(),0);assertEquals(1f,v.getScaleX(),0);
                        assertEquals(1f,v.getScaleY(),0);assertEquals(0f,v.getTranslationX(),0);
                        assertEquals(0f,v.getTranslationY(),0);
                    }
                }
            }
        });
    }
    @Test public void toolZoomOverrideAndReset(){
        android.content.Context c=inst.getTargetContext();
        android.content.SharedPreferences prefs=c.getSharedPreferences("home",0);
        String key="tool.CONVERT."+ZoomMotion.KEY;
        int old=prefs.getInt(key,-1);
        int global=ZoomMotion.current(c);
        int distinct=(global+1)%5;
        Intent i=new Intent(c,ConvertActivity.class);
        try{
            prefs.edit().putInt(key,distinct).apply();
            assertEquals(distinct,ToolProfiles.destinationChoice(c,i,ZoomMotion.KEY,ZoomMotion.SOFT));
            assertEquals(global,ZoomMotion.current(c));
            prefs.edit().remove(key).apply();
            assertEquals(global,ToolProfiles.destinationChoice(c,i,ZoomMotion.KEY,ZoomMotion.SOFT));
        }finally{
            if(old==-1)prefs.edit().remove(key).apply();else prefs.edit().putInt(key,old).apply();
        }
    }
    @Test public void palettePreviewLeavesSavedThemeUntouchedOnCancel(){
        int initial=Palette.choice(inst.getTargetContext());
        int next=(initial+1)%4;
        screen(MainActivity.class,a->call(a,"experience"),a->{
            RadioButton swatch=top().findViewWithTag("palette."+next);
            assertNotNull(swatch);swatch.performClick();
            TextView preview=top().findViewWithTag("palette.preview");
            assertTrue(preview.getText().toString().contains(swatch.getText()));
            assertEquals(initial,Palette.choice(a));
            top().findViewById(android.R.id.button2).performClick();
        },a->assertEquals(initial,Palette.choice(a)));
    }
    @Test public void paletteCommitSurvivesRecreation(){
        android.content.SharedPreferences p=inst.getTargetContext().getSharedPreferences("home",0);
        int initial=Palette.choice(inst.getTargetContext());
        int next=(initial+2)%4;
        Map<String,?> before=p.getAll();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                android.widget.LinearLayout row=new android.widget.LinearLayout(a);
                Ui.button(row,"Test",v->{});
                Desk.action(row,R.drawable.desk_back,"Back",v->{});
                for(int i=0;i<2;i++){
                    View item=row.getChildAt(i);
                    assertNull(item.getStateListAnimator());
                    item.setPressed(true);
                    assertTrue(item.isPressed());
                    if(Motion.speed(a)!=0)assertNotNull(item.getStateListAnimator());
                    item.setPressed(false);
                    assertFalse(item.isPressed());
                }
                call(a,"experience");
            });settle();
            scenario.onActivity(a->{
                top().findViewWithTag("palette."+next).performClick();
                ((Spinner)top().findViewWithTag("zoom.styles")).setSelection(2);ok();
            });
            settle();
            scenario.onActivity(a->{
                assertEquals(next,Palette.choice(a));assertEquals(2,ZoomMotion.current(a));
                android.util.TypedValue value=new android.util.TypedValue();
                assertTrue(a.getTheme().resolveAttribute(android.R.attr.colorAccent,value,true));
                assertEquals(Desk.blue(a),value.data);
                assertEquals(Desk.blue(a),com.often591.modify.wifi.ui.Ui.color(a,R.color.wd_accent));
            });
        }finally{
            android.content.SharedPreferences.Editor e=p.edit();
            for(String key:new String[]{"palette","style","layout","motion","compact","touchFeedback","origin",ZoomMotion.KEY}){
                Object v=before.get(key);
                if(v instanceof Integer)e.putInt(key,(Integer)v);
                else if(v instanceof Boolean)e.putBoolean(key,(Boolean)v);
                else e.remove(key);
            }
            e.apply();
        }
    }
    @Test public void disabledMotionSettlesTabsAndDisclosureImmediately(){
        android.content.SharedPreferences p=inst.getTargetContext().getSharedPreferences("home",0);
        int old=p.getInt("motion",-1);
        p.edit().putInt("motion",0).apply();
        try{
            screen(MainActivity.class,a->{
                assertEquals(0,Motion.speed(a));
                View root=a.getWindow().getDecorView();
                root.findViewWithTag("home.more").performClick();
                for(int n:new int[]{2,1,0,2}){
                    View tab=root.findViewWithTag("home.tab."+n);tab.performClick();
                    assertTrue(tab.isSelected());
                    assertNull(tab.getStateListAnimator());
                    assertEquals((float)n,(Float)get(tab.getParent(),"position"),0f);
                }
                View arrow=new View(a);Motion.turn(arrow,false);Motion.turn(arrow,true);
                assertEquals(180,arrow.getRotation(),0f);
                Motion.pop(arrow);assertNull(arrow.getAnimation());
                android.util.TypedValue value=new android.util.TypedValue();
                assertTrue(a.getTheme().resolveAttribute(android.R.attr.alertDialogTheme,value,true));
                assertEquals(R.style.DialogStill,value.resourceId);
            });
        }finally{
            if(old==-1)p.edit().remove("motion").apply();else p.edit().putInt("motion",old).apply();
        }
    }
    @Test public void paletteContrastInBothAppearances(){
        android.content.Context base=inst.getTargetContext();
        for(int mode:new int[]{16,32}){
            android.content.res.Configuration config=new android.content.res.Configuration(base.getResources().getConfiguration());
            config.uiMode=(config.uiMode&~48)|mode;
            android.content.Context c=base.createConfigurationContext(config);
            for(int i=0;i<4;i++){
                int accent=Palette.accent(c,i);
                int tint=Palette.mix(Desk.paper(c),accent,mode==32?20:10);
                assertTrue(contrast(accent,tint)>=4.5);
                assertTrue(contrast(android.graphics.Color.WHITE,Palette.solidAt(i))>=4.5);
            }
        }
    }
    private static double contrast(int a,int b){
        double x=android.graphics.Color.luminance(a),y=android.graphics.Color.luminance(b);
        return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
    }

    @Test public void compareAcrossFiltersKeepsOriginalIndex(){
        int[] picked={-1};
        screen(MainActivity.class,a->SearchPicker.show(a,R.string.depth_changes,
            Arrays.asList("duplicate","duplicate","last"),Arrays.asList("one","two","three"),i->picked[0]=i),
            a->{
                ListView v=table();
                assertTrue(v.getOnItemLongClickListener().onItemLongClick(v,null,1,1));
                all(EditText.class).get(0).setText("three");
                assertEquals(1,v.getCount());
                assertTrue(v.getOnItemLongClickListener().onItemLongClick(v,null,0,0));
            },a->{
                assertEquals(-1,picked[0]);
                assertTrue(texts().contains("A #2"));
                assertTrue(texts().contains("B #3"));
                assertTrue(texts().contains("two"));assertTrue(texts().contains("three"));
                ok();
            },a->select(0),a->assertEquals(2,picked[0]));
    }
    @Test public void noReverseBounceOrDriftOnDismiss(){
        screen(MainActivity.class,a->{
            if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
            ViewGroup page=a.findViewById(android.R.id.content);
            for(int mode=1;mode<=4;mode++){
                android.graphics.Rect anchor=new android.graphics.Rect(22,62,94,134);
                android.animation.ValueAnimator anim=ZoomMotion.create(page,null,anchor,null,mode,1,false);
                assertNotNull(anim);anim.start();
                float last=1;
                for(int n=0;n<=20;n++){
                    anim.setCurrentPlayTime(anim.getDuration()*n/20);
                    assertTrue(page.getScaleX()<=last+.0001f);
                    last=page.getScaleX();
                    assertEquals(last,page.getScaleY(),0);
                }
                assertEquals(anchor.exactCenterX(),page.getWidth()*.5f+page.getTranslationX(),.1f);
                assertEquals(anchor.exactCenterY(),page.getHeight()*.5f+page.getTranslationY(),.1f);
                anim.cancel();
            }
        });
    }
    @Test public void studioPickerKeepsOrderRejectsFilesAndSurvivesRotation(){
        try(ActivityScenario<StudioActivity> scenario=ActivityScenario.launch(StudioActivity.class)){
            settle();
            scenario.onActivity(a->{
                assertTrue(a.getWindow().getDecorView().findViewWithTag("studio.new").performClick());
                android.content.ClipData files=android.content.ClipData.newRawUri("a",ConvertOutputProvider.GOOD);
                files.addItem(new android.content.ClipData.Item(ConvertOutputProvider.INPUT));
                files.addItem(new android.content.ClipData.Item(ConvertOutputProvider.GOOD));
                a.flows.name.setText("Batch A");
                a.flows.title="Batch A";
                Intent payload=new Intent();payload.setClipData(files);a.flows.receive(payload);
                assertEquals(2,a.flows.docs.size());
                a.flows.receive(new Intent().setData(Uri.parse("file:///bad")));
                assertEquals(2,a.flows.docs.size());
            });
            scenario.recreate();settle();
            scenario.onActivity(a->{
                assertTrue(a.flows.editing);assertEquals("Batch A",a.flows.name.getText().toString());
                assertEquals(ConvertOutputProvider.GOOD.toString(),a.flows.docs.get(0));
                assertEquals(ConvertOutputProvider.INPUT.toString(),a.flows.docs.get(1));
            });
        }
    }
    @Test public void studioPlansScheduleReadRecheckAndRemove()throws Exception{
        android.content.Context c=inst.getTargetContext();
        int slot=PlanService.LIMIT-1;
        assertFalse(PlanService.get(c,slot).has("docs"));
        List<String> docs=Arrays.asList(ConvertOutputProvider.INPUT.toString(),"content://com.often591.modify.convertfixture/missing.txt");
        try{
            assertFalse(PlanService.save(c,slot,"test",docs,15,2,true));
            assertFalse(PlanService.save(c,slot,"test",Arrays.asList("file:///a"),15,1,true));
            assertTrue(PlanService.save(c,slot,"test",docs,15,6,true));
            android.app.job.JobInfo job=PlanService.scheduler(c).getPendingJob(PlanService.BASE+slot);
            assertNotNull(job);assertTrue(job.isPersisted());assertTrue(job.isRequireCharging());
            assertEquals(21600000L,job.getIntervalMillis());
            assertEquals(1080000L,job.getFlexMillis());
            assertTrue(PlanService.save(c,slot,"test",docs,15,0,false));
            assertNull(PlanService.scheduler(c).getPendingJob(PlanService.BASE+slot));
            for(int n=0;n<2;n++){
                java.util.concurrent.CountDownLatch finished=new java.util.concurrent.CountDownLatch(1);
                assertNotNull(PlanService.start(c,slot,finished::countDown));
                assertTrue(finished.await(20,java.util.concurrent.TimeUnit.SECONDS));
                JSONObject p=PlanService.get(c,slot);
                assertEquals("PARTIAL",p.getString("state"));
                List<BatchFlow.Row> rows=PlanService.read(p);assertEquals(2,rows.size());
                assertEquals(n==0?"NEW":"SAME",rows.get(0).status);assertEquals("READ",rows.get(1).status);
                assertEquals(ConvertOutputProvider.SOURCE.length,rows.get(0).bytes);
                assertEquals(1,WorkflowView.eligible(p.getJSONArray("docs"),rows,true,false).size());
                assertEquals(n==0?1:0,WorkflowView.eligible(p.getJSONArray("docs"),rows,true,true).size());
                assertEquals(n+1,p.getJSONArray("history").length());
            }
        }finally{PlanService.remove(c,slot);}
        assertFalse(PlanService.get(c,slot).has("docs"));
    }
    @Test public void studioHistoryCapsAtThirtyAndFailuresKeepLastGoodHash()throws Exception{
        JSONObject p=new JSONObject();
        BatchFlow.Row row=new BatchFlow.Row();row.sha="good";row.status="NEW";
        PlanService.record(p,Collections.singletonList(row),1);
        row.sha="";row.status="ACCESS";
        for(int n=2;n<=60;n++)PlanService.record(p,Collections.singletonList(row),n);
        assertEquals(30,p.getJSONArray("history").length());
        assertEquals(31,p.getJSONArray("history").getJSONArray(29).getLong(0));
        assertEquals("good",p.getJSONArray("baseline").getString(0));
    }
    @Test public void studioProfileIsBoundedScopedAndReversible()throws Exception{
        android.content.SharedPreferences p=inst.getTargetContext().getSharedPreferences("test-profile2",0);
        p.edit().clear().putBoolean("pro",true).putString("secret","hidden").putInt("duration2",100)
            .putString("pin2","CONVERT").putStringSet("stars",Collections.singleton("INSTALL")).commit();
        try{
            String saved=StudioProfile.encode(p);
            assertFalse(saved.contains("hidden"));assertFalse(saved.contains("\"pro\""));
            p.edit().putInt("duration2",80).remove("pin2").commit();
            assertTrue(StudioProfile.apply(p,saved));assertEquals(100,p.getInt("duration2",0));
            assertTrue(p.getBoolean("pro",false));assertEquals("CONVERT",p.getString("pin2",""));
            assertTrue(StudioProfile.apply(p,p.getString(StudioProfile.UNDO,"")));
            assertEquals(80,p.getInt("duration2",0));assertFalse(p.contains("pin2"));
            for(String bad:new String[]{saved+"!",saved.replace("100","-1"),saved.replace("duration2","pro"),saved.replace("CONVERT","BAD")}){
                try{StudioProfile.apply(p,bad);fail("bad profile accepted");}catch(JSONException expected){}
                assertEquals(80,p.getInt("duration2",0));
            }
            assertEquals("MONITOR",HomeStrip.suggest(p,true,9,500,1000).name());
            assertEquals("WORKBENCH",HomeStrip.suggest(p,false,60,1,1000).name());
        }finally{p.edit().clear().commit();}
    }
    @Test public void hudCollectsFramesOnlyWhenSelected(){
        android.content.SharedPreferences prefs=PulseBoard.prefs(inst.getTargetContext());
        boolean hadHud=prefs.contains("float2"),oldHud=prefs.getBoolean("float2",false);
        boolean hadMask=prefs.contains("metrics2");
        int oldMask=prefs.getInt("metrics2",PulseBoard.DEFAULT);
        prefs.edit().putBoolean("float2",true).putInt("metrics2",17).apply();
        try{
            screen(IntegrityActivity.class,a->{
                PulseBoard board=PulseBoard.boards.get(a);
                assertNotNull(board);assertFalse(board.attached);
                assertTrue(board.hud.performClick());
                assertEquals(4,board.index);assertTrue(board.attached);
                assertTrue(board.hud.performClick());
                assertEquals(0,board.index);assertFalse(board.attached);
            });
        }finally{
            android.content.SharedPreferences.Editor e=prefs.edit();
            if(hadHud)e.putBoolean("float2",oldHud);else e.remove("float2");
            if(hadMask)e.putInt("metrics2",oldMask);else e.remove("metrics2");
            e.apply();
        }
    }

    @Test public void studioNavigationAndLivePanel(){
        screen(StudioActivity.class,a->{
            assertTrue(a.getWindow().getDecorView().findViewWithTag("studio.tab.1").performClick());
            assertTrue(a.watching());
            a.sample(new double[]{10,20,55,39,52,3,11,2,60});
            assertTrue(a.getWindow().getDecorView().findViewWithTag("metric.5").performClick());
            assertTrue(texts().contains("3.0ms"));
            click(a,R.string.studio_baseline);
            a.sample(new double[]{10,20,55,39,52,6,11,2,60});
            assertTrue(texts().contains("Δ 3.0"));
            assertTrue(a.getWindow().getDecorView().findViewWithTag("studio.tab.2").performClick());
            assertNotNull(a.getWindow().getDecorView().findViewWithTag("studio.backup"));
            a.guide();
        },a->assertEquals(19,table().getCount()));
    }
    private static void clickDevices(Activity a){
        // On API 26 transient toast windows can be the last visible window.
        List<Button> buttons=new ArrayList<>();
        collect(a.getWindow().getDecorView(),Button.class,buttons);
        for(Button b:buttons)if(a.getString(R.string.studio_devices).contentEquals(b.getText())){
            assertTrue(b.isEnabled());assertTrue(b.performClick());return;
        }
        throw new AssertionError("Missing device selector");
    }
    @Test public void studioTargetsSaveAndFillWithoutConnecting(){
        android.content.SharedPreferences p=inst.getTargetContext().getSharedPreferences("adbTargets",0);
        assertTrue(p.getAll().isEmpty());
        try{
            screen(AdbHostActivity.class,a->{
                DepthDeviceTest.<EditText>get(a,"hostInput").setText("192.168.1.23");
                DepthDeviceTest.<EditText>get(a,"portInput").setText("5555");clickDevices(a);
            },a->{all(EditText.class).get(0).setText("Tablet");ok();},
            a->{assertEquals(1,p.getAll().size());DepthDeviceTest.<EditText>get(a,"hostInput").setText("");clickDevices(a);},
            a->{assertEquals(1,table().getCount());select(0);},a->ok(),
            a->{assertNull(get(a,"client"));assertEquals("192.168.1.23",DepthDeviceTest.<EditText>get(a,"hostInput").getText().toString());});
        }finally{p.edit().clear().commit();}
    }
    @Test public void workbenchChangesOnlySelection(){
        screen(WorkbenchActivity.class,a->{
            BenchSession s=get(a,"session");
            for(int i=0;i<2;i++){
                Uri u=Uri.parse("content://test/"+i);
                BenchSession.Item item=new BenchSession.Item(u);item.name=i==0?"long-file-name":"x";
                item.exactName=true;item.digest=new FileIntegrity.Result(1,repeat("1",64),repeat("2",128));
                s.items.put(u,item);s.picked.add(u);
            }
            call(a,"render");click(a,R.string.depth_keep);
        },a->{assertEquals(2,all(RadioButton.class).size());click(a,R.string.keep_short);assertTrue(all(RadioButton.class).get(1).isChecked());
            click(a,R.string.keep_first);assertTrue(all(RadioButton.class).get(0).isChecked());
            click(a,R.string.keep_short);ok();},
        a->{BenchSession s=get(a,"session");assertEquals(2,s.items.size());assertEquals(Collections.singleton(Uri.parse("content://test/1")),s.picked);});
    }
    private static String repeat(String s,int n){return String.join("",Collections.nCopies(n,s));}
    @Test public void installLineMapsToExactPastedRange()throws Exception{
        File apk=new File(inst.getTargetContext().getApplicationInfo().sourceDir);
        ReviewedApk digest=ReviewedApk.capture(apk,()->false,n->{});
        ArchiveReader.InstallSet set=new ArchiveReader.InstallSet("com.often591.modify");
        set.parts.add(new ArchiveReader.Part(apk,ApkManifest.read(apk),digest));
        screen(InstallActivity.class,a->PackageHashes.show(a,Collections.singletonList(set)),a->{
            EditText input=top().findViewWithTag("install.hash.input");input.setText("bad\n"+digest.sha256);
            assertTrue(top().findViewWithTag("install.hash.check").performClick());
        },a->click(a,R.string.depth_part_detail),a->{assertEquals(2,table().getCount());select(1);},a->{
            EditText input=top().findViewWithTag("install.hash.input");assertEquals(4,input.getSelectionStart());assertEquals(68,input.getSelectionEnd());
        });
    }
    @Test public void convertPreviewCanBeCancelled(){
        screen(ConvertActivity.class,a->{
            assertEquals("Modify-"+a.getString(R.string.field_output_file)+".html",a.suggestedName(ConvertPolicy.Mode.TEXT_HTML));
            assertEquals("Modify-"+a.getString(R.string.field_output_image)+".png",a.suggestedName(ConvertPolicy.Mode.PNG));
            List<Uri> sources=get(a,"sources");List<String> names=get(a,"sourceNames");
            for(int i=1;i<=3;i++){sources.add(Uri.parse("content://test/"+i));names.add("item"+i);}
            call(a,"arrangeInputs");
        },a->click(a,R.string.depth_order),a->{all(EditText.class).get(0).setText("3-1");ok();},
        a->{String preview=texts();assertTrue(preview.contains("item1"));assertTrue(preview.indexOf("item3")<preview.indexOf("item1"));
            assertEquals("content://test/1",DepthDeviceTest.<List<Uri>>get(a,"sources").get(0).toString());});
    }
    @Test public void integrityShowsConflictingAlgorithms(){
        String hash=repeat("a",64),other=repeat("b",128);
        FileIntegrity.Result f=new FileIntegrity.Result(4,hash,other);
        FileIntegrity.Review r=FileIntegrity.review(f,hash+"  same\n"+other+"  same\n"+hash+"  partial\n"+repeat("c",128)+"  partial");
        screen(IntegrityActivity.class,a->call(a,"audit",new Class<?>[]{FileIntegrity.Review.class,FileIntegrity.Result.class},r,f),
            a->click(a,R.string.depth_both),a->{assertEquals(2,table().getCount());
                assertTrue(table().getItemAtPosition(0).toString().contains(a.getString(R.string.depth_dual)));
                assertTrue(table().getItemAtPosition(1).toString().contains(a.getString(R.string.depth_mismatch)));
                all(EditText.class).get(0).setText(repeat("c",128));
                assertEquals(1,table().getCount());assertTrue(table().getItemAtPosition(0).toString().contains("partial"));});
    }
    @Test public void photoCenterAndResetChangePopulation(){
        Bitmap image=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);image.eraseColor(0xff112233);
        screen(PhotoGradeActivity.class,a->ToneReview.show(a,image,null),a->click(a,R.string.depth_roi),a->{
            assertTrue(texts().contains("σ "));assertTrue(texts().contains("n 256"));click(a,R.string.depth_roi_center);
            assertTrue(texts().contains("n 64"));click(a,R.string.depth_roi_reset);assertTrue(texts().contains("n 256"));
        });
    }
    @Test public void networkCoverageLinksConcurrentSessions(){
        Store.Session x=new Store.Session(),y=new Store.Session();
        x.started=1000;x.ended=4000;x.kind=Store.WIFI;x.title="wifi";x.id=1;
        y.started=2000;y.ended=5000;y.kind=Store.SPEED;y.title="speed";y.id=2;
        screen(com.often591.modify.wifi.ui.HistoryActivity.class,
            a->call(a,"showCoverage",new Class<?>[]{List.class},Arrays.asList(x,y)),
            a->{assertEquals(4,table().getCount());assertTrue(texts().contains("50.00%"));select(0);},a->assertEquals(2,table().getCount()));
    }
    @Test public void bluetoothChangesAndUnavailableReadStaySeparate(){
        screen(BluetoothAudioActivity.class,a->{
            AudioTimeline t=get(a,"timeline");t.clear();
            t.add(10,new AudioSnapshot("A","SBC"));t.add(210,new AudioSnapshot("B","SBC"));t.add(220,null);
            click(a,R.string.depth_audio);
        },a->{assertTrue(table().getCount()>=2);boolean found=false;
            for(int i=0;i<table().getCount();i++)found|=table().getItemAtPosition(i).toString().contains("Δt̄ 200 ms");
            assertTrue(found);});
    }
    @Test public void incidentEvidenceKeepsSourceOffsets(){
        List<IncidentIndex.Event> rows=new ArrayList<>();
        for(int i=0;i<2;i++)for(int k=0;k<2;k++){
            int n=2*i+k;
            rows.add(new IncidentIndex.Event(k,n+1,n*100,"2026-01-01 12:0"+i+":07","org.example.app:worker"));
        }
        IncidentWindows windows=new IncidentWindows(rows,60,true);
        List<IncidentWindows.Pair> result=IncidentWindows.recurring(windows.buckets);
        assertEquals(1,result.size());assertEquals(2,result.get(0).hits.size());
        assertEquals(300,result.get(0).hits.get(1).events.get(1).offset);
        assertTrue(IncidentWindows.recurring(new IncidentWindows(rows,300,true).buckets).isEmpty());
    }
    @Test public void tvOfflinePulseDetailsWithoutEmitter(){
        screen(com.often591.modify.tv.MainActivity.class,a->click(a,R.string.depth_ir),
            a->{assertTrue(table().getCount()>12);select(0);},a->{assertTrue(texts().contains("Hz"));assertTrue(texts().contains("ON / OFF"));assertTrue(texts().contains("%"));});
    }
    @Test public void clockRunsMultipleRoundsAndRetainsOnRotation(){
        try(ActivityScenario<ClockActivity> scenario=ActivityScenario.launch(ClockActivity.class)){
            scenario.onActivity(a->call(a,"timer"));settle();
            scenario.onActivity(a->{
                List<EditText> fields=all(EditText.class);assertEquals(4,fields.size());
                for(int i=0;i<4;i++)fields.get(i).setText(new String[]{"0","30","3","5"}[i]);assertTrue(texts().contains(SessionClock.label(100000)));ok();
            });settle();scenario.recreate();
            scenario.onActivity(a->{SessionClock clock=get(a,"session");assertEquals(100000,clock.duration);assertEquals(3,clock.rounds);assertTrue(clock.running);});
        }
    }
    @Test public void permissionsExcludeGrantedAndUnknownSeparately(){
        List<AccessStore.Pair> src=new ArrayList<>();
        for(int i=0;i<3;i++){
            AccessPolicy.Row row=new AccessPolicy.Row("org.example.p"+i,"test",10005+i,33,false,5,5,7,i==2?3:7,i==0?7:3);
            src.add(new AccessStore.Pair(null,row,false));
        }
        screen(CapabilityActivity.class,a->{
            PermissionMatrix m=new PermissionMatrix(a,a.getResources().getStringArray(R.array.pa_names),src);
            m.show();set(m,"excluded",4L);
            Spinner mode=get(m,"mode");mode.setSelection(0);call(m,"refresh");
            List<AccessPolicy.Row> hits=get(m,"hits");
            assertEquals(1,hits.size());assertEquals("org.example.p1",hits.get(0).pkg);
            CheckBox strict=get(m,"strict");strict.setChecked(false);assertEquals(2,hits.size());
        });
    }
    @Test public void appsMatrixPresentsAllThreeConstraints(){
        screen(AppsActivity.class,a->call(a,"footprint"),a->click(a,R.string.depth_target),
            a->{assertEquals(3,table().getCount());assertTrue(table().getItemAtPosition(2).toString().contains(a.getString(R.string.depth_uid)));});
    }
    @Test public void monitorIntersectsStaggeredSamples(){
        screen(MonitorActivity.class,a->{
            LinearLayout host=new LinearLayout(a);LiveTrend chart=LiveTrend.attachTo(host);chart.reset(1000);
            chart.addCpu(85,1000,1);chart.addCpu(90,2000,1);
            chart.addRam(81,1500);chart.addRam(90,2500);
            call(chart,"inspect");
        },a->{assertTrue(texts().contains("max 500 ms"));all(SeekBar.class).get(0).setProgress(99);
            assertFalse(texts().contains("500 ms"));});
    }
    @Test public void filesRejectIncompleteSnapshot(){
        screen(FilesActivity.class,a->{
            call(a,"compareFolder");
        },a->{assertTrue(texts().contains(a.getString(R.string.depth_incomplete)));assertNull(get(a,"baseline"));});
    }
    @Test public void historyDetectsBlockerOutsideFilter()throws Exception{
        JSONArray log=new JSONArray();
        for(String pkg:new String[]{"org.sample.app","org.sample.other","org.sample.app"}){
            log.put(new JSONObject().put("package",pkg).put("state","applied").put("title","review")
                .put("undo",new JSONArray().put("pm").put("enable").put(pkg)));
        }
        assertEquals(Collections.singletonList(2),ChangeLog.blockers(log,0));
        assertTrue(ChangeLog.canRestore(log,1));assertFalse(ChangeLog.canRestore(log,0));
        screen(ModuleActivity.class,a->{
            set(a,"records",log);set(a,"ready",true);
            List<Integer> selected=get(a,"indices");selected.clear();selected.add(0);selected.add(1);
            call(a,"dependencies");
        },a->{
            assertTrue(texts().contains(a.getString(R.string.depth_locked)+" · 1"));
            assertTrue(texts().contains(a.getString(R.string.depth_open)+" · 1"));
            assertEquals("applied",log.optJSONObject(0).optString("state"));
        });
        log.getJSONObject(2).put("state","restored");assertTrue(ChangeLog.canRestore(log,0));
    }
    @Test public void recycleNoResultsNeverEnablesEmptyAction(){
        screen(RecycleActivity.class,a->{
            set(a,"last",new RecycleBin.Scan());call(a,"collisions");
        },a->{assertTrue(texts().contains("× 0 / 0"));Button empty=a.getWindow().getDecorView().findViewWithTag("recycle.empty");assertFalse(empty.isEnabled());});
    }
    @Test public void recycleSameDestinationNewestFirst(){
        screen(RecycleActivity.class,a->{
            RecycleBin.Scan scan=new RecycleBin.Scan();
            for(int i=1;i<=3;i++){
                RecycleBin.Item item=new RecycleBin.Item();item.name="image.jpg";
                item.slot=FilePolicy.DATA+"/org.demo.test/.modify-recycle/slot"+i;
                item.original=FilePolicy.DATA+"/org.demo.test/"+(i==3?"other/":"files/")+item.name;
                item.type="file";item.deleted=i*1000L;item.size=i;
                scan.items.add(item);
            }
            call(a,"applyScan",new Class<?>[]{RecycleBin.Scan.class},scan);call(a,"collisions");
        },a->{assertTrue(texts().contains("× 1 / 3"));ok();},
        a->{assertEquals(1,table().getCount());select(0);},
        a->{assertEquals(2,table().getCount());assertTrue(table().getItemAtPosition(0).toString().contains("slot2"));});
    }
    @Test public void traceReviewKeepsRelatedValuesAndClearsExplicitly(){
        TraceReview log=TraceReview.overlay;
        try{
            screen(StudioActivity.class,a->{
                log.clear();
                for(int n=1;n<=3;n++){
                    double[] row=new double[PulseBoard.LABEL.length];
                    java.util.Arrays.fill(row,Double.NaN);row[1]=n*10;row[2]=90-n;row[3]=31+n;
                    log.add(1000L*n,row);
                }
                assertTrue(a.getWindow().getDecorView().findViewWithTag("studio.tab.1").performClick());
                click(a,R.string.trace_overlay);
            },a->{assertTrue(texts().contains("P95 30.0%"));ok();},
              a->{assertTrue(table().getCount()>=6);select(1);},
              a->{assertTrue(texts().contains("87.0%"));assertTrue(texts().contains("34.0°C"));
                  assertTrue(top().findViewById(android.R.id.button3).performClick());},
              a->{assertEquals(3,table().getCount());select(0);},
              a->{assertTrue(texts().contains("+20.0 pp"));assertTrue(texts().contains("-2.0 pp"));ok();},
              a->{click(a,R.string.trace_clear);},
              a->{assertEquals(3,log.rows.size());ok();},
              a->{assertTrue(log.rows.isEmpty());a.sample(new double[]{88,77,66,33});click(a,R.string.trace_review);},
              a->assertTrue(texts().contains("P95")));
        }finally{inst.runOnMainSync(log::clear);}
    }

    @Test public void journalFilterRestoresAfterRotation(){
        try(ActivityScenario<ModuleActivity> page=ActivityScenario.launch(ModuleActivity.class)){
            settle();
            for(int slot=0;slot<2;slot++){
                int i=slot;
                page.onActivity(a->assertTrue(a.getWindow().getDecorView().findViewWithTag("history.filter."+i).performClick()));
                settle();page.onActivity(a->select(i+1));settle();
            }
            page.recreate();settle();
            page.onActivity(a->{
                int[] values=get(a,"selection");
                assertArrayEquals(new int[]{1,2},values);
                assertTrue(texts().contains(a.getResources().getStringArray(R.array.hist_dates)[2]));
            });
        }
    }
    @Test public void vendorCatalogDrillsDownWithoutShell(){
        screen(PreinstalledActivity.class,a->click(a,R.string.depth_brands),a->{assertTrue(table().getCount()>0);select(0);},
            a->{assertEquals(5,table().getCount());assertTrue(texts().contains(a.getString(R.string.depth_brand_note)));assertTrue(texts().contains("A ∩ B"));});
    }
    @Test public void adbReviewDoesNotConnectOrReplay(){
        screen(AdbHostActivity.class,a->{
            Deque<String> recent=get(a,"recent");recent.addFirst("first\nalpha\nbeta");recent.addFirst("second\nbeta\nalpha");
            click(a,R.string.depth_ordered);
        },a->select(0),a->select(0),a->{
            assertTrue(texts().contains(a.getString(R.string.console_diff,1,1)));assertTrue(texts().contains("A 2 · B 2 · = 1"));
            assertNull(get(a,"client"));assertFalse((Boolean)get(a,"busy"));
        });
    }
    @Test public void labSelectsOriginalResidualSample(){
        screen(LabActivity.class,a->{
            LabRun run=new LabRun(0,1000);
            for(int i=0;i<5;i++)run.append(new LabRun.Row(1000*i,0,1,20,i==2?90:30,0,0,0,0,0,0,0));
            set(a,"run",run);set(a,"column",1);call(a,"render");
            click(a,R.string.depth_fit);
        },a->{assertTrue(table().getItemAtPosition(1).toString().contains("RMSE"));assertTrue(table().getItemAtPosition(1).toString().contains("#3"));select(0);},
            a->{SeekBar seek=get(a,"cursor");assertEquals(2,seek.getProgress());});
    }
    @Test public void developerBitEditCommitsOnlyOnConfirmation(){
        screen(DeveloperToolsActivity.class,a->{
            EditText input=get(a,"input");input.setText("0x10");click(a,R.string.depth_bits);
        },a->{
            click(a,R.string.bits_fill);click(a,R.string.bits_clear);click(a,R.string.bits_flip);
            click(a,R.string.bits_clear);top().findViewWithTag("dev.bit.4").performClick();
            View bit=top().findViewWithTag("dev.bit.0");assertNotNull(bit);bit.performClick();
            EditText input=get(a,"input");assertEquals("0x10",input.getText().toString());ok();
        },a->{EditText input=get(a,"input");assertEquals("0x11",input.getText().toString());});
    }
    @Test public void downloadSlowSelectionUsesOnlyTheChosenAttempt(){
        com.often591.modify.wifi.service.TransferTrace trace=new com.often591.modify.wifi.service.TransferTrace();
        Class<?>[] record={long.class,long.class,boolean.class};
        call(trace,"start",new Class<?>[]{long.class,long.class},0L,0L);
        call(trace,"record",record,1000000000L,0L,false);
        call(trace,"record",record,2000000000L,1024000L,true);
        screen(com.often591.modify.wifi.ui.DownloadActivity.class,a->{
            try{
                Method method=trace.getClass().getDeclaredMethod("window",int.class);method.setAccessible(true);
                Object data=method.invoke(trace,60);
                Constructor<?> ctor=Class.forName("com.often591.modify.wifi.ui.TransferReview")
                    .getDeclaredConstructor(android.content.Context.class,data.getClass());
                ctor.setAccessible(true);Object review=ctor.newInstance(a,data);
                View content=get(review,"view");
                SearchPicker.owned(a,new android.app.AlertDialog.Builder(a).setView(content));
            }catch(Exception e){throw new AssertionError(e);}
        },a->click(a,R.string.depth_slow),a->{all(EditText.class).get(0).setText("0");ok();},
        a->{assertEquals(1,table().getCount());select(0);},a->{
            List<SeekBar> sliders=all(SeekBar.class);assertEquals(2,sliders.size());
            assertEquals(0,sliders.get(0).getProgress());assertEquals(0,sliders.get(1).getProgress());
        });
    }

    @Test public void fieldAllNineteenFindControlsWithoutRunningThem(){
        assertEquals(19,Module.ALL.length);
        for(Module t:Module.ALL){
            Intent intent=new Intent(inst.getTargetContext(),t.screen()).putExtra("module",t.name())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try(ActivityScenario<Activity> s=ActivityScenario.launch(intent)){
                settle();
                s.onActivity(a->{
                    assertEquals(t,ToolProfiles.owner(a));
                    View root=a.getWindow().getDecorView();
                    View open=root.findViewWithTag(ToolFinder.TAG);
                    assertNotNull(t.name(),open);
                    assertEquals(t.name(),a.getString(R.string.field_actions),open.getContentDescription());
                    assertEquals(t.name(),open.getContentDescription(),open.getTooltipText());
                    assertTrue(t.name(),open.getLayoutParams().width>=Ui.dp(a,48));
                    assertTrue(t.name(),open.getLayoutParams().height>=Ui.dp(a,48));
                    assertNotNull(PageStats.collect(a,t));
                    List<ToolFinder.Item> entries=ToolFinder.scan(a);
                    assertFalse(t.name(),entries.isEmpty());
                    for(ToolFinder.Item item:entries){
                        assertTrue(item.target.isAttachedToWindow());
                        assertFalse(item.label.isEmpty());
                        assertNotSame(open,item.target);
                    }
                    assertTrue(open.performClick());
                });
                settle();
                // A newly attached picker may not yet have rendered its first frame.
                for(int frame=0;frame<100;frame++){
                    boolean[] ready={false};
                    s.onActivity(a->{
                        for(View window:roots())if(window!=a.getWindow().getDecorView()&&window.isShown()&&window.hasWindowFocus())ready[0]=true;
                    });
                    if(ready[0])break;
                    android.os.SystemClock.sleep(40);
                }
                s.onActivity(a->{
                    List<ListView> lists=new ArrayList<>();
                    for(View root:roots())if(root!=a.getWindow().getDecorView()&&root.isShown())collect(root,ListView.class,lists);
                    assertFalse(t.name(),lists.isEmpty());
                    ListView list=lists.get(lists.size()-1);
                    assertTrue(t.name(),list.getCount()>1);
                    assertFalse(list.getItemAtPosition(1).toString().startsWith(a.getString(R.string.trust_help)));
                    int last=list.getCount()-1;
                    assertTrue(list.getItemAtPosition(last).toString().contains(a.getString(R.string.trust_help)));
                    assertTrue(list.performItemClick(list.getChildAt(last),last,list.getItemIdAtPosition(last)));
                    assertFalse(a.isFinishing());
                });
                settle();
                s.onActivity(a->{
                    assertNotNull(t.name(),top().findViewWithTag("trust.help."+t.name()));
                    assertTrue(texts().contains(a.getString(Trust.tip(t))));
                    List<android.widget.CheckBox> checks=new ArrayList<>();
                    collect(top().findViewWithTag("trust.help."+t.name()),android.widget.CheckBox.class,checks);
                    assertEquals(t.name(),3,checks.size());
                    checks.get(0).performClick();
                    assertTrue(t.name(),texts().contains(a.getString(R.string.page_check,1,3)));
                    ok();
                });
            }
        }
    }
    @Test public void fieldConditionsCopyAndRemoval(){
        android.content.Context c=inst.getTargetContext();
        int slot=PlanService.LIMIT-2;
        assertFalse(PlanService.get(c,slot).has("docs"));
        try{
            assertTrue(PlanService.save(c,slot,"conditions",Collections.singletonList(ConvertOutputProvider.INPUT.toString()),15,12,true,7));
            android.app.job.JobInfo job=PlanService.scheduler(c).getPendingJob(PlanService.BASE+slot);
            assertNotNull(job);assertTrue(job.isRequireBatteryNotLow());assertTrue(job.isRequireCharging());
            assertEquals(android.app.job.JobInfo.NETWORK_TYPE_UNMETERED,job.getNetworkType());
            assertEquals(7,PlanService.get(c,slot).optInt("options"));
            screen(StudioActivity.class,a->{
                a.flows.edit(slot,0);assertEquals(0,a.flows.hours);
                assertFalse(a.flows.run);assertFalse(a.flows.charge);assertEquals(7,a.flows.options);
                CheckBox retry=a.getWindow().getDecorView().findViewWithTag("condition.4");
                assertTrue(retry.isChecked());retry.performClick();assertEquals(3,a.flows.options);
                assertEquals(7,PlanService.get(c,slot).optInt("options"));
            });
        }finally{PlanService.remove(c,slot);}
        assertNull(PlanService.scheduler(c).getPendingJob(PlanService.BASE+slot));
    }
    private static AdbClient offline(){
        return new AdbClient(new AdbTransport(){
            public void close(){}
            public int read(byte[] b,int offset,int length,int ms){throw new AssertionError("unexpected read");}
            public void write(byte[] b,int offset,int length,int ms){throw new AssertionError("unexpected write");}
        },null,"fixture");
    }
    @Test public void fieldStandbySwitchRejectsMismatchedAddressAndClearsCommand(){
        screen(AdbHostActivity.class,a->{
            EditText host=get(a,"hostInput"),port=get(a,"portInput"),cmd=get(a,"command");
            AdbClient one=offline(),two=offline();
            set(a,"client",one);set(a,"endpoint","192.168.1.2:5555");
            host.setText("192.168.1.2");port.setText("5555");cmd.setText("fixture");
            assertTrue(DepthDeviceTest.<Button>get(a,"run").isEnabled());
            host.setText("192.168.1.3");
            assertFalse(DepthDeviceTest.<Button>get(a,"run").isEnabled());
            call(a,"execute",new Class[]{String.class},"fixture");
            assertFalse(DepthDeviceTest.<Boolean>get(a,"busy"));
            call(a,"parkCurrent");assertEquals(0,cmd.length());
            set(a,"client",two);set(a,"endpoint","192.168.1.3:5555");
            call(a,"activate",new Class[]{String.class},"192.168.1.2:5555");
            assertSame(one,get(a,"client"));assertEquals("192.168.1.2",host.getText().toString());
            assertSame(two,DepthDeviceTest.<Map<String,AdbClient>>get(a,"standby").get("192.168.1.3:5555"));
            call(a,"closeAll");assertNull(get(a,"client"));assertTrue(DepthDeviceTest.<Map<?,?>>get(a,"standby").isEmpty());
        });
    }
    @Test public void meterOptionsRejectInvalidPackagesAndReset(){
        try{
            screen(StudioActivity.class,a->{
                assertTrue(a.getWindow().getDecorView().findViewWithTag("studio.tab.1").performClick());
                click(a,R.string.meter_setup);
            },a->{
                View form=top();
                EditText input=form.findViewWithTag("meter.package");
                input.setText("not a package");ok();
                assertNotNull(input.getError());input.setText("");
                List<android.widget.CheckBox> choices=new ArrayList<>();
                collect(form,android.widget.CheckBox.class,choices);
                android.widget.CheckBox choose=choices.stream()
                    .filter(c->c.getText().toString().equals(a.getString(R.string.meter_energy))).findFirst().get();
                choose.setChecked(true);assertTrue(form.findViewById(android.R.id.button1).performClick());
            },a->{
                assertTrue(MeterSetup.power);assertEquals("",MeterSetup.target);click(a,R.string.meter_setup);
            },a->assertTrue(top().findViewById(android.R.id.button3).performClick()),
              a->assertFalse(MeterSetup.power));
        }finally{inst.runOnMainSync(()->{MeterSetup.power=false;MeterSetup.target="";});}
    }

    private static AdbClient fixtureTarget(String model){
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        int id=1;
        for(String result:new String[]{model,"15","level: 82\nscale: 100\ntemperature: 311\nvoltage: 4130"}){
            for(int cmd:new int[]{AdbClient.OKAY,AdbClient.WRTE,AdbClient.CLSE}){
                byte[] packet=AdbClient.encode(cmd,100,id,cmd==AdbClient.WRTE?
                    result.getBytes(java.nio.charset.StandardCharsets.UTF_8):new byte[0]);
                bytes.write(packet,0,packet.length);
            }
            id++;
        }
        java.io.ByteArrayInputStream stream=new java.io.ByteArrayInputStream(bytes.toByteArray());
        AdbClient client=new AdbClient(new AdbTransport(){
            public int read(byte[] b,int start,int n,int timeout){return stream.read(b,start,n);}
            public void write(byte[] b,int start,int n,int timeout){}
            public void close(){}
        },null,"fixture");
        set(client,"connected",true);
        return client;
    }
    @Test public void fleetReadsThreeAndKeepsHealthySessions() throws Exception{
        try(ActivityScenario<AdbHostActivity> screen=ActivityScenario.launch(AdbHostActivity.class)){
            settle();
            screen.onActivity(a->{
                set(a,"client",fixtureTarget("Model A"));set(a,"endpoint","192.168.1.2:5555");
                Map<String,AdbClient> waiting=get(a,"standby");
                waiting.put("192.168.1.3:5555",fixtureTarget("Model B"));
                waiting.put("192.168.1.4:5555",offline());
                DepthDeviceTest.<EditText>get(a,"hostInput").setText("192.168.1.2");
                DepthDeviceTest.<EditText>get(a,"portInput").setText("5555");
                click(a,R.string.meter_fleet);
            });
            settle();screen.onActivity(a->{
                assertTrue(texts().contains("192.168.1.4:5555"));
                assertTrue(DepthDeviceTest.<FleetHistory>get(a,"reports").isEmpty());ok();
            });
            boolean[] busy={true};
            for(int i=0;i<80&&busy[0];i++){
                Thread.sleep(50);screen.onActivity(a->busy[0]=get(a,"busy"));
            }
            screen.onActivity(a->{
                assertFalse(busy[0]);
                assertEquals(1,DepthDeviceTest.<Map<?,?>>get(a,"standby").size());
                assertEquals(2,DepthDeviceTest.<FleetHistory>get(a,"reports").size());
                String saved=DepthDeviceTest.<FleetHistory>get(a,"reports").report();
                assertTrue(saved.contains("Model A")&&saved.contains("Model B"));
                String value=DepthDeviceTest.<TextView>get(a,"output").getText().toString();
                assertTrue(value.contains("Model A")&&value.contains("Model B")&&value.contains("31.1°C"));
                assertTrue(value.contains(a.getString(R.string.studio_failed)));
            });
        }
    }
    @Test public void fieldOverlayRequiresExplicitConfirmation(){
        screen(StudioActivity.class,a->{
            assertFalse(FloatingMonitor.running);FloatingMonitor.offer(a);
        },a->{assertTrue(texts().contains(a.getString(R.string.field_outside)));
            assertTrue(top().findViewById(android.R.id.button2).performClick());},
        a->{assertFalse(FloatingMonitor.running);
            assertEquals(a.getString(R.string.studio_show),a.settingName("device2"));});
    }
    @Test public void fieldSortedSearchKeepsSourceIndex(){
        int[] picked={-1};
        screen(StudioActivity.class,a->SearchPicker.show(a,R.string.field_find,Arrays.asList("A","B","A"),i->picked[0]=i),
            a->assertTrue(top().findViewWithTag("picker.order").performClick()),
            a->select(1),a->select(0),a->assertEquals(2,picked[0]));
    }

    private static void reading(Activity a,Module module,int key,double expected){
        assertEquals(expected,PageStats.collect(a,module).values.get(a.getString(key)),.001);
    }
    @Test public void measuredToolsUseSelectionAndKnownSizes(){
        screen(WorkbenchActivity.class,a->{
            BenchSession s=get(a,"session");s.items.clear();s.picked.clear();
            for(int i=0;i<4;i++){
                Uri uri=Uri.parse("content://example/"+i);BenchSession.Item item=new BenchSession.Item(uri);
                if(i!=2)item.digest=new FileIntegrity.Result(20,repeat("a",64),repeat("b",128));
                s.items.put(uri,item);if(i<3)s.picked.add(uri);
            }
            reading(a,Module.WORKBENCH,R.string.field_waste,20);
            reading(a,Module.WORKBENCH,R.string.field_known,2);
            reading(a,Module.WORKBENCH,R.string.field_size,40);
            reading(a,Module.WORKBENCH,R.string.field_picked,3);
        });
        screen(IntegrityActivity.class,a->{
            set(a,"a",new FileIntegrity.Result(20,repeat("a",64),repeat("b",128)));
            set(a,"b",new FileIntegrity.Result(14,repeat("a",63)+"b",repeat("a",128)));
            reading(a,Module.INTEGRITY,R.string.field_different,-6);
            reading(a,Module.INTEGRITY,R.string.field_matching,0);
        });
        screen(ConvertActivity.class,a->{
            List<String> names=get(a,"sourceNames");names.clear();names.addAll(Arrays.asList("A.png","a.jpeg","b.png"));
            List<Uri> docs=get(a,"sources");docs.clear();
            for(String name:names)docs.add(Uri.parse("content://sample/"+name));
            reading(a,Module.CONVERT,R.string.field_names,1);
            reading(a,Module.CONVERT,R.string.field_extension,2);
        });
    }
    @Test public void measuredToolsSeparateMissingReadingsAndIntervals(){
        screen(BluetoothAudioActivity.class,a->{
            AudioTimeline line=get(a,"timeline");line.clear();
            line.add(100,new AudioSnapshot("","same"));line.add(800,new AudioSnapshot("","same"));line.add(900,null);
            line.add(5000,new AudioSnapshot("","same"));
            reading(a,Module.BLUETOOTH,R.string.field_stable,700);
            reading(a,Module.BLUETOOTH,R.string.field_breaks,1);
        });
        screen(ClockActivity.class,a->{
            SessionClock timer=new SessionClock(0);timer.toggle(100);timer.lap(1100);timer.lap(2900);
            set(a,"session",timer);reading(a,Module.CLOCK,R.string.field_spread,800);
            reading(a,Module.CLOCK,R.string.field_laps,2);
        });
        screen(BugReportActivity.class,a->{
            set(a,"total",123L);set(a,"counted",23L);
            reading(a,Module.BUG_REPORT,R.string.field_unread,100);
        });
        screen(StudioActivity.class,a->{
            PageStats p=new PageStats(a);
            p.distribution("test",Arrays.asList(5d,3d,Double.NaN,10d,1d),"ms");
            assertEquals(4,p.values.get("test · n"),0);
            assertEquals(3,p.values.get("test · P50"),0);assertEquals(10,p.values.get("test · P95"),0);
        });
    }
    @Test public void overlayExplicitOptInOnDedicatedEmulator()throws Exception{
        android.content.Context c=inst.getTargetContext();
        if(!"true".equals(InstrumentationRegistry.getArguments().getString("overlayTest"))){
            assertFalse(FloatingMonitor.running);return;
        }
        assertTrue(android.provider.Settings.canDrawOverlays(c));
        Intent intent=new Intent(c,FloatingMonitor.class);
        try(ActivityScenario<StudioActivity> s=ActivityScenario.launch(StudioActivity.class)){
            try{
                s.onActivity(a->{MeterSetup.power=true;FloatingMonitor.offer(a);});settle();
                s.onActivity(a->ok());settle();
                for(int i=0;i<40&&!FloatingMonitor.running;i++)Thread.sleep(100);
                assertTrue(FloatingMonitor.running);
                s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                Thread.sleep(4500);
                assertTrue(FloatingMonitor.running);
                boolean shown[]=new boolean[1];
                inst.runOnMainSync(()->{
                    for(View root:roots()){
                        List<TextView> texts=new ArrayList<>();collect(root,TextView.class,texts);
                        for(TextView t:texts)if(t.isShown()&&t.getText().toString().startsWith("RAM  ")&&t.getText().toString().contains("%"))shown[0]=true;
                    }
                });
                inst.runOnMainSync(()->{
                    TraceReview log=TraceReview.overlay;
                    assertFalse(log.rows.isEmpty());
                    assertTrue(Double.isFinite(log.rows.get(0)[1]));
                    assertTrue(Double.isNaN(log.rows.get(0)[4]));
                    assertTrue(Double.isFinite(log.rows.get(0)[13]));
                    assertEquals(PulseBoard.LABEL.length,PulseBoard.UNITS.length);
                    assertTrue(log.rows.size()>=2);
                    double[] latest=log.rows.get(log.rows.size()-1);
                    assertTrue(latest[27]>=0&&latest[27]<=100&&latest[29]>=0);
                    assertTrue((FloatingMonitor.measuredMask&PulseBoard.ENERGY)!=0);
                });
                assertTrue(shown[0]);s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                s.onActivity(a->FloatingMonitor.offer(a));settle();
                for(int i=0;i<40&&FloatingMonitor.running;i++)Thread.sleep(100);
                assertFalse(FloatingMonitor.running);
            }finally{inst.runOnMainSync(()->MeterSetup.power=false);c.stopService(intent);}
        }
    }

    @Test public void planArchiveCapsAtThreeAndComparesOnlySuccessfulInputs() throws Exception{
        JSONObject plan=new JSONObject().put("options",PlanAlerts.ARCHIVE);
        for(int i=1;i<=6;i++){
            BatchFlow.Row a=new BatchFlow.Row(),b=new BatchFlow.Row();
            a.sha="sha"+i;a.name="a";a.status="NEW";
            b.sha=(i==5)?"":"file";b.status=i==5?"ACCESS":"SAME";
            PlanService.record(plan,Arrays.asList(a,b),i);
        }
        JSONArray past=plan.getJSONArray("past");
        assertEquals(3,past.length());assertEquals(5,past.getJSONObject(0).getLong("time"));
        assertEquals(3,past.getJSONObject(2).getLong("time"));
        assertArrayEquals(new int[]{1,1,1},PlanAlerts.compare(PlanService.read(past.getJSONObject(0)),PlanService.read(plan)));
        assertArrayEquals(new int[]{2,1,0},PlanAlerts.compare(PlanService.read(past.getJSONObject(2)),PlanService.read(plan)));
        assertEquals(0,PlanAlerts.events(PlanAlerts.ALERTS,0,0,0));
        assertEquals(PlanAlerts.FAILURE,PlanAlerts.events(PlanAlerts.FAILURE,1,4,5));
        assertEquals(PlanAlerts.CHANGE|PlanAlerts.DUPLICATE,PlanAlerts.events(PlanAlerts.ALERTS,0,1,1));
    }
    @Test public void planFormPreservesConditionsOnRecreateAndTurnsOffInvalidAlerts(){
        try(ActivityScenario<StudioActivity> s=ActivityScenario.launch(StudioActivity.class)){
            s.onActivity(a->{
                a.flows.edit(0);
                a.flows.hours=6;a.flows.options=PlanAlerts.ARCHIVE|PlanAlerts.CHANGE|PlanService.RETRY;
                a.draw();
            });
            s.recreate();settle();
            s.onActivity(a->{
                assertEquals(6,a.flows.hours);
                CheckBox change=a.getWindow().getDecorView().findViewWithTag("condition.8");
                assertTrue(change.isEnabled());assertTrue(change.isChecked());
                assertEquals(76,a.flows.options);
                for(CheckBox box:all(CheckBox.class))if(a.getString(R.string.studio_diff).contentEquals(box.getText())){
                    box.performClick();assertFalse(change.isEnabled());return;
                }
                fail("missing change tracking");
            });
        }
    }


    @android.annotation.TargetApi(34)
    static class GestureCheck {
        static void cancel(Activity tool){
            BackFollow callback=new BackFollow(tool);
            callback.onBackStarted(new android.window.BackEvent(0,100,0,0));
            callback.onBackProgressed(new android.window.BackEvent(160,100,.65f,0));
            View page=tool.findViewById(android.R.id.content);
            assertTrue(page.getScaleX()>0&&page.getScaleX()<1);
            android.graphics.drawable.Drawable surface=((View)page.getParent()).getBackground();
            assertTrue(surface instanceof android.graphics.drawable.ColorDrawable);
            assertEquals(Desk.canvas(tool),((android.graphics.drawable.ColorDrawable)surface).getColor());
            callback.onBackCancelled();
        }
    }

    @Test public void welcomeSurvivesRotationAndExpandsWithoutGranting(){
        android.content.SharedPreferences home=inst.getTargetContext().getSharedPreferences("home",0);
        boolean previous=home.getBoolean("pro",false);
        home.edit().remove("pro").apply();
        try(ActivityScenario<MainActivity> s=ActivityScenario.launch(MainActivity.class)){
            settle();
            s.onActivity(a->{
                assertNotNull(welcomeWindow(a).findViewWithTag("start.pro"));
                assertTrue(welcomeWindow(a).findViewWithTag("start.privacy").performClick());
            });
            settle();
            s.onActivity(a->{
                assertNotNull(top().findViewWithTag("trust.privacy"));
                assertFalse(home.contains("pro"));
                ok();
            });
            settle();
            s.onActivity(a->{
                assertTrue(welcomeWindow(a).findViewWithTag("start.normal").performClick());
            });
            settle();s.recreate();settle();
            s.onActivity(a->{
                assertNotNull(welcomeWindow(a).findViewWithTag("start.CONVERT"));
                assertFalse(home.getBoolean("pro",true));
                welcomeWindow(a).findViewById(android.R.id.button1).performClick();
            });
            settle();
            s.onActivity(a->{
                View root=a.getWindow().getDecorView();
                int n=0;
                for(Module m:Module.values())if(root.findViewWithTag("tool."+m.name())!=null)n++;
                assertEquals(6,n);
                assertFalse(root.findViewWithTag("home.tab.0").isShown());
                root.findViewWithTag("home.more").performClick();
                for(Module tool:Module.ALL){
                    assertNotNull(root.findViewWithTag("tool."+tool.name()));
                    if(tool.advanced)assertNotNull(root.findViewWithTag("lock."+tool.name()));
                }
                root.findViewWithTag("tool.ADB_HOST").performClick();
            });
            settle();
            s.onActivity(a->{
                assertTrue(texts().contains(a.getString(R.string.start_adb)));
                assertFalse(home.getBoolean("pro",true));
                top().findViewById(android.R.id.button2).performClick();
            });
            settle();s.recreate();settle();
            s.onActivity(a->{
                assertSame(a.getWindow().getDecorView(),top());
                assertTrue(top().findViewWithTag("home.less").isShown());
                a.onBackPressed();
                assertTrue(top().findViewWithTag("home.more").isShown());
            });
        }finally{home.edit().putBoolean("pro",previous).apply();}
    }
    @Test public void firstProSelectionAndPlainReadings(){
        android.content.SharedPreferences home=inst.getTargetContext().getSharedPreferences("home",0);
        boolean previous=home.getBoolean("pro",false);
        home.edit().remove("pro").apply();
        try{
            screen(MainActivity.class,a->welcomeWindow(a).findViewWithTag("start.pro").performClick(),a->{
                assertTrue(home.getBoolean("pro",false));
                assertNotNull(welcomeWindow(a).findViewWithTag("start.MONITOR"));welcomeWindow(a).findViewById(android.R.id.button1).performClick();
            },a->{
                assertNotNull(top().findViewWithTag("tool.ADB_HOST"));
                assertNull(top().findViewWithTag("lock.ADB_HOST"));
                assertFalse(PageStats.plain(a,"↓ · P50").contains("P50"));
                assertTrue(PageStats.plain(a,"↑ · P95").contains(a.getString(R.string.start_high)));
            });
        }finally{home.edit().putBoolean("pro",previous).apply();}
    }

    @Test public void dailySlotsRejectProDuplicatesAndRestoreOnCancel(){
        android.content.SharedPreferences home=inst.getTargetContext().getSharedPreferences("home",0);
        String old=home.getString(HomeShortcuts.KEY,null);
        try{
            home.edit().putString(HomeShortcuts.KEY,"MONITOR,INSTALL,INSTALL,BAD").apply();
            assertEquals(Arrays.asList(Welcome.DAILY),HomeShortcuts.read(home));
            String custom="CLOCK,INSTALL,NETWORK,DOWNLOAD,TV_REMOTE,WORKBENCH";
            home.edit().putString(HomeShortcuts.KEY,custom).apply();
            screen(MainActivity.class,a->{
                assertNotNull(top().findViewWithTag("tool.CLOCK"));
                assertNull(top().findViewWithTag("tool.CONVERT"));
                call(a,"basicSettings");
            },a->click(a,R.string.start_shortcuts),a->{
                click(a,R.string.start_restore);
                top().findViewById(android.R.id.button2).performClick();
            },a->assertEquals(custom,home.getString(HomeShortcuts.KEY,null)));
        }finally{home.edit().putString(HomeShortcuts.KEY,old).apply();}
    }

    @Test public void toolSearchRebuildsFromNewActivityAfterRotation(){
        try(ActivityScenario<CapabilityActivity> scenario=ActivityScenario.launch(CapabilityActivity.class)){
            settle();
            View[] old=new View[1];
            scenario.onActivity(a->assertTrue(a.getWindow().getDecorView().findViewWithTag(ToolFinder.TAG).performClick()));
            settle();
            scenario.onActivity(a->{old[0]=top();assertTrue(table().getCount()>1);});
            scenario.recreate();settle();
            scenario.onActivity(a->{
                assertFalse(old[0].isAttachedToWindow());
                assertNotSame(old[0],top());assertTrue(table().getCount()>1);
                select(1);
            });
            settle();scenario.onActivity(a->assertSame(a.getWindow().getDecorView(),top()));
        }
    }

    @Test public void guidedConnectionStatesAndSources(){
        try(ActivityScenario<MainActivity> page=ActivityScenario.launch(MainActivity.class)){
            settle();
            page.onActivity(a->{
                LinearLayout parent=new LinearLayout(a);
                Trust.Steps steps=new Trust.Steps(a,parent);
                for(int n=0;n<=4;n++){
                    steps.update(n>=1,n>=2,n>=3,n==4);
                    TextView message=parent.findViewWithTag("trust.step."+n);
                    assertNotNull(message);
                    assertTrue(message.getText().length()>10);
                }
                for(int k:new int[]{4,14,18,19,27})assertTrue(Trust.source(a,k).contains(a.getString(R.string.trust_uncal)));
                assertEquals("",Trust.source(a,0));
                assertEquals(19,new HashSet<Integer>(Arrays.asList(Arrays.stream(Module.ALL).map(Trust::tip).toArray(Integer[]::new))).size());
            });
        }
    }

    @Test public void deviceCheckManualStopAndClear() throws Exception {
        try(ActivityScenario<MainActivity> page=ActivityScenario.launch(MainActivity.class)){
            settle();
            page.onActivity(a->DeviceCheck.show(a));settle();
            page.onActivity(a->assertTrue(top().findViewWithTag("trust.begin.1").performClick()));settle();
            page.onActivity(a->assertTrue(top().findViewWithTag("trust.stop").performClick()));settle();
            page.onActivity(a->{
                JSONObject report=DeviceCheck.snapshot();
                assertEquals("manual",report.optString("state"));
                assertFalse(report.optBoolean("calibrated",true));
                assertTrue(report.optJSONArray("samples").length()>0);
                assertNotNull(top().findViewWithTag("trust.export"));
                click(a,R.string.trust_clear);
            });
            settle();page.onActivity(a->ok());settle();
            page.onActivity(a->{assertNull(DeviceCheck.snapshot());ok();});
        }
    }
}
