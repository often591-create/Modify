package com.often591.modify;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import androidx.test.core.app.ActivityScenario;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Layout review aid: opens every screen in several languages and font sizes and writes real
 * emulator screenshots to the app's external files directory (collected by CI). It asserts
 * that the requested home language, font scale and tile dimensions reached the UI.
 */
public class ScreenTourTest {
    private static java.util.Set<Class<?>> screens(){
        java.util.Set<Class<?>> result=new java.util.LinkedHashSet<>();
        result.add(MainActivity.class);
        for(Module module:Module.values())result.add(module.screen());
        result.add(PermissionsActivity.class);
        result.add(SpecialAccessActivity.class);
        result.add(LabActivity.class);
        return result;
    }

    @Test public void tour() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Context app = inst.getTargetContext();
        File root = app.getExternalFilesDir(null);
        assertNotNull(root);
        File out = new File(root, "tour");
        assertTrue(out.isDirectory() || out.mkdirs());
        ArtworkProbe.capture(app,out);
        Locale originalLocale=Locale.getDefault();
        Configuration original = new Configuration(app.getResources().getConfiguration());
        String[][] variants = {{"en", "1.0"}, {"zh-TW", "1.0"}, {"zh-CN", "1.0"}, {"en", "1.5"}, {"zh-TW", "1.5"}};
        try {
            for (String[] v : variants) {
                Configuration c = new Configuration(original);
                Locale locale = Locale.forLanguageTag(v[0]);
                Locale.setDefault(locale);
                c.setLocale(locale);
                c.fontScale = Float.parseFloat(v[1]);
                String expectedHint=app.createConfigurationContext(c).getString(R.string.desk_search);
                // An Activity can have a different Resources instance to the Application.
                // Apply before onCreate so even the first view uses the intended configuration.
                ActivityLifecycleCallback configure=(activity,stage)->{
                    if(stage!=Stage.PRE_ON_CREATE || !app.getPackageName().equals(activity.getPackageName()))return;
                    android.content.res.Resources resources=activity.getResources();
                    Configuration current=new Configuration(resources.getConfiguration());
                    current.setLocale(locale);
                    current.fontScale=c.fontScale;
                    resources.updateConfiguration(current,resources.getDisplayMetrics());
                };
                inst.runOnMainSync(()->{
                    app.getResources().updateConfiguration(c,app.getResources().getDisplayMetrics());
                    ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(configure);
                });
                try {
                    if("zh-TW".equals(v[0]))reviewBench(inst,app,out,v[1]);
                    for (Class<?> screen : screens()) {
                        String name=screen==com.often591.modify.wifi.ui.MainActivity.class?"WifiMainActivity":
                                screen==com.often591.modify.tv.MainActivity.class?"TvMainActivity":screen.getSimpleName();
                        shoot(inst,app,screen,new File(out,name+"-"+v[0]+"-"+v[1]+".png"),c.fontScale,expectedHint);
                    }
                } finally {
                    inst.runOnMainSync(()->ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(configure));
                }
            }
        } finally {
            Locale.setDefault(originalLocale);
            app.getResources().updateConfiguration(original, app.getResources().getDisplayMetrics());
        }
    }

    private static void shoot(Instrumentation inst, Context app, Class<?> screen, File file, float scale, String hint) throws Exception {
        if(screen==MainActivity.class)app.getSharedPreferences("home",0).edit().putBoolean("pro",false).apply();
        Intent intent = new Intent(app, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        for(Module module:Module.values())if(module.screen()==screen)intent.putExtra("module",module.name());
        try (ActivityScenario<Activity> scenario = ActivityScenario.launch(intent)) {
            inst.waitForIdleSync();
            Thread.sleep(1200);
            String entry=screen==ClockActivity.class?"clock.timer":screen==LabActivity.class?"lab.start":
                    screen==CapabilityActivity.class?"pa.drift":screen==AppsActivity.class?"apps.refine":
                    screen==BugReportActivity.class?"reports.folder":null;
            if(entry!=null)scenario.onActivity(a->{
                android.view.View button=a.getWindow().getDecorView().findViewWithTag(entry);
                assertNotNull(file.getName()+" missing "+entry,button);
                assertTrue(file.getName()+" collapsed "+entry,button.isShown()&&button.getWidth()>0&&button.getHeight()>0);
            });
            if(screen==MainActivity.class)scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                android.view.View logo=root.findViewWithTag("home.logo");
                android.graphics.Rect area=new android.graphics.Rect();
                assertNotNull(logo);
                assertTrue("Toolbar clipped in "+file.getName(),logo.getLocalVisibleRect(area)
                        && area.top==0 && area.bottom==logo.getHeight() && area.width()==logo.getWidth());
                android.widget.EditText search=root.findViewWithTag("home.query");
                assertNotNull(search);
                assertEquals("Wrong language in "+file.getName(),hint,search.getHint().toString());
                assertEquals("Wrong text scale in "+file.getName(),scale,
                        search.getResources().getConfiguration().fontScale,0.01f);
                for(String id:new String[]{"INSTALL","CONVERT","DOWNLOAD","NETWORK","TV_REMOTE","WORKBENCH"}){
                    android.view.View tile=root.findViewWithTag("tool."+id);
                    assertNotNull(id,tile);
                    assertTrue("Collapsed tool tile "+id,tile.isShown() && tile.getHeight()>=Ui.dp(a,96)
                            && tile.getWidth()>=Ui.dp(a,110));
                }
            });
            if(screen==CapabilityActivity.class||screen==PermissionsActivity.class||screen==SpecialAccessActivity.class){
                scenario.onActivity(a->{
                    assertNull("Duplicate title on "+screen,a.getActionBar());
                    String tag=screen==CapabilityActivity.class?"pa.search":
                            screen==PermissionsActivity.class?"perm.search":"special.search";
                    android.widget.EditText search=a.getWindow().getDecorView().findViewWithTag(tag);
                    assertNotNull(search);
                    assertFalse("Unexpected editor focus in "+file.getName(),search.hasFocus());
                });
            }
            capture(inst,file);
            if("CapabilityActivity-zh-TW-1.0.png".equals(file.getName())){
                scenario.onActivity(a->a.getWindow().getDecorView().findViewWithTag("pa.filter").performClick());
                inst.waitForIdleSync();Thread.sleep(600);
                capture(inst,new File(file.getParentFile(),"PermissionPicker-zh-TW-1.0.png"));
            }
            if("SpecialAccessActivity-zh-TW-1.0.png".equals(file.getName())){
                scenario.onActivity(a->a.getWindow().getDecorView().findViewWithTag("special.read").performClick());
                inst.waitForIdleSync();Thread.sleep(2400);
                capture(inst,new File(file.getParentFile(),"SpecialPolicies-zh-TW-1.0.png"));
            }
            if("MainActivity-zh-TW-1.0.png".equals(file.getName())){
                scenario.onActivity(a->a.getWindow().getDecorView().findViewWithTag("home.more").performClick());
                inst.waitForIdleSync();Thread.sleep(600);
                capture(inst,new File(file.getParentFile(),"AllTools-zh-TW-1.0.png"));
                scenario.onActivity(a->a.getWindow().getDecorView().findViewWithTag("home.device").performClick());
                inst.waitForIdleSync();Thread.sleep(2600);
                capture(inst,new File(file.getParentFile(),"NetworkHistory-zh-TW-1.0.png"));
            }
        }
    }
    private static void capture(Instrumentation inst,File file)throws Exception{
        Bitmap image=inst.getUiAutomation().takeScreenshot();
        assertNotNull("No screenshot for "+file.getName(),image);
        try(OutputStream o=new FileOutputStream(file)){
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,90,o));
        }finally{image.recycle();}
    }
    private static void reviewBench(Instrumentation inst,Context app,File out,String scale)throws Exception{
        Intent intent=WorkbenchActivity.route(app,WorkbenchActivity.class,
                java.util.Arrays.asList(SmokeApkProvider.APK,SmokeApkProvider.COPY),null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<WorkbenchActivity> screen=ActivityScenario.launch(intent)){
            for(String tag:new String[]{"bench.scan","bench.result"}){
                java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
                for(int i=0;i<150&&!ready.get();i++){
                    Thread.sleep(100);
                    screen.onActivity(a->{
                        android.view.View control=a.getWindow().getDecorView().findViewWithTag(tag);
                        if(control==null)return;
                        ready.set(true);
                        if("bench.scan".equals(tag))control.performClick();
                    });
                }
                assertTrue("Missing "+tag,ready.get());
            }
            inst.waitForIdleSync();Thread.sleep(500);
            capture(inst,new File(out,"DuplicateReview-zh-TW-"+scale+".png"));
        }
    }
}
