package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Emulator smoke coverage. These tests deliberately do not install or start Shizuku. */
@RunWith(AndroidJUnit4.class)
public final class OfflineSmokeTest {
    private Context context;
    @Before public void requireOfflineEnvironment() {
        context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse("Run this smoke suite on an emulator without Shizuku",Shell.running());
        assertFalse(Shell.ready());
    }
    private Intent intent(Class<?> activity) { return new Intent(context,activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }
    private static String contents(View view) {
        StringBuilder text=new StringBuilder();collect(view,text);return text.toString();
    }
    private static void collect(View view,StringBuilder text) {
        if(view instanceof TextView)text.append(((TextView)view).getText()).append('\n');
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)collect(group.getChildAt(i),text);}
    }
    private static Button button(View view,String prefix) {
        if(view instanceof Button&&((Button)view).getText().toString().startsWith(prefix))return (Button)view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){Button found=button(group.getChildAt(i),prefix);if(found!=null)return found;}}
        return null;
    }
    private static void awaitWorker()throws Exception {
        CountDownLatch idle=new CountDownLatch(1);
        Shell.background(()->Shell.ui(idle::countDown));
        assertTrue("Background reads did not finish",idle.await(15,TimeUnit.SECONDS));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
    private static void assertPage(Activity activity) {
        assertFalse(activity.isFinishing());assertFalse(activity.isDestroyed());
        assertNotNull(activity.getWindow());
        assertTrue("Activity did not attach a view",activity.getWindow().getDecorView().isAttachedToWindow());
        assertFalse("Activity rendered no text",contents(activity.getWindow().getDecorView()).trim().isEmpty());
    }
    @Test public void appDiagnosticsReadsRealInstalledPackageOffline() throws Exception {
        AppDiagnostics.Snapshot data=AppDiagnostics.read(context,context.getPackageName());
        assertEquals(context.getPackageName(),data.owner.pkg);
        assertTrue(data.version>0);assertTrue(data.minSdk>=26);
        assertTrue(data.componentCount>0);assertTrue(data.exportedCount>=0&&data.exportedCount<=data.componentCount);
        assertFalse(data.certs.isEmpty());assertTrue(data.certs.get(0).matches("[0-9a-f]{64}"));
        assertTrue(data.uidOwners.contains(context.getPackageName()));
        DiagnosticRecord sample = DiagnosticArchive.capture(context, null, data);
        assertFalse(sample.opsComplete);
        assertTrue(sample.values.containsKey("Build/version"));
        assertTrue(sample.matches(DiagnosticRecord.decode(sample.encode())));
        try(ActivityScenario<DiagnosticHistoryActivity> history=ActivityScenario.launch(
                intent(DiagnosticHistoryActivity.class).putExtra("package",context.getPackageName()))){
            history.onActivity(a->{
                assertPage(a);
                assertNotNull(button(a.getWindow().getDecorView(),a.getString(R.string.audit_save)));
                android.widget.EditText search=a.getWindow().getDecorView().findViewWithTag("diagnostic.search");
                search.setText("Build/version");
            });
            history.recreate();
            history.onActivity(a->{
                android.widget.EditText search=a.getWindow().getDecorView().findViewWithTag("diagnostic.search");
                assertEquals("Build/version",search.getText().toString());
            });
        }
        try(ActivityScenario<AppDiagnosticsActivity> scenario=ActivityScenario.launch(intent(AppDiagnosticsActivity.class)
                .putExtra("package",context.getPackageName()))){
            scenario.onActivity(a->{
                assertPage(a);
                Button memory=button(a.getWindow().getDecorView(),a.getString(R.string.appdiag_memory));
                assertNotNull(memory);assertFalse(memory.isEnabled());
                Button live=button(a.getWindow().getDecorView(),a.getString(R.string.appdiag_live_start));
                assertNotNull(live);assertFalse(live.isEnabled());
                assertFalse(a.getWindow().getDecorView().findViewWithTag("appdiag.review").isEnabled());
            });
        }
    }

    @Test public void allModulesLaunchAndRecreateWithoutPrivilegeService()throws Exception {
        String before=ChangeLog.all(context).toString();
        assertBlockedConnectionKeepsMainResponsive();
        android.content.SharedPreferences home=context.getSharedPreferences("home",Context.MODE_PRIVATE);
        boolean selected=home.contains("pro"), previous=home.getBoolean("pro",false);
        home.edit().putBoolean("pro",true).apply();
        try(ActivityScenario<Activity> main=ActivityScenario.launch(intent(MainActivity.class))){
            main.onActivity(activity->{assertPage(activity);assertTrue(contents(activity.getWindow().getDecorView()).contains(activity.getString(R.string.start_shell_off)));
                assertNull("Removed optimization must not remain on the home screen",button(activity.getWindow().getDecorView(),"优化"));
                Button test=button(activity.getWindow().getDecorView(),activity.getString(R.string.main_3));assertNotNull(test);assertFalse(test.isEnabled());});
            main.recreate();main.onActivity(a->{
                assertPage(a);
                assertEquals(Module.values().length,a.getResources().getStringArray(R.array.path_tips).length);
                assertEquals(8,a.getResources().getStringArray(R.array.path_names).length);
                View guide=a.getWindow().getDecorView().findViewWithTag("guide.start");
                assertNotNull(guide);assertTrue(guide.performClick());
            });
        } finally {
            if(selected)home.edit().putBoolean("pro",previous).apply();
            else home.edit().remove("pro").apply();
        }
        for(Module module:Module.values()){
            try(ActivityScenario<Activity> screen=ActivityScenario.launch(intent(module.screen()).putExtra("module",module.name()))){
                awaitWorker();screen.onActivity(a->{
                    assertPage(a);
                    assertEquals(module,ToolProfiles.owner(a));
                    assertEquals(module,ToolProfiles.owner(new android.view.ContextThemeWrapper(a,0)));
                });
                screen.recreate();awaitWorker();screen.onActivity(OfflineSmokeTest::assertPage);
            }
        }
        try(ActivityScenario<Activity> permissions=ActivityScenario.launch(intent(PermissionsActivity.class).putExtra("package",context.getPackageName()))){
            awaitWorker();permissions.onActivity(activity->{assertPage(activity);assertTrue(contents(activity.getWindow().getDecorView()).contains(activity.getString(R.string.perm_18).trim()));});
            permissions.onActivity(activity->{
                View root=activity.getWindow().getDecorView();
                ((android.widget.EditText)root.findViewWithTag("perm.search")).setText("location");
                assertEquals(Module.CAPABILITIES,ToolProfiles.owner(activity));
                root.findViewWithTag("perm.granted").performClick();
            });
            permissions.recreate();awaitWorker();
            permissions.onActivity(activity->{
                assertPage(activity);
                View root=activity.getWindow().getDecorView();
                assertEquals("location",((android.widget.EditText)root.findViewWithTag("perm.search")).getText().toString());
                assertTrue(((android.widget.CheckBox)root.findViewWithTag("perm.granted")).isChecked());
            });
        }
        assertEquals("Opening pages must not mutate system state",before,ChangeLog.all(context).toString());
    }
    @Test public void permissionCenterWorksWithoutAServiceAndSurvivesRotation() throws Exception {
        int count=ChangeLog.all(context).length();
        AccessStore.Sample scan=AccessStore.scan(context);
        AccessPolicy.Row self=scan.current.get(context.getPackageName());
        assertNotNull(self);
        assertTrue(self.has(AccessPolicy.index("android.permission.ACCESS_FINE_LOCATION")));
        assertFalse(self.eligible(0,context.getPackageName()));
        assertTrue(self.sameBuild(AccessStore.read(context,context.getPackageName())));
        assertFalse(AccessStore.pairs(scan).isEmpty());
        for(String tag:new String[]{"en","zh-TW","zh-CN"}){
            android.content.res.Configuration cfg=new android.content.res.Configuration(context.getResources().getConfiguration());
            cfg.setLocale(java.util.Locale.forLanguageTag(tag));
            android.content.res.Resources res=context.createConfigurationContext(cfg).getResources();
            assertEquals(AccessPolicy.NAMES.length,res.getStringArray(R.array.pa_names).length);
            assertEquals(AccessPolicy.Delta.values().length,res.getStringArray(R.array.pa_delta).length);
            assertEquals(AccessPolicy.Mode.values().length,res.getStringArray(R.array.pa_modes).length);
            assertEquals(AdbFailure.values().length,res.getStringArray(R.array.ad_failure_steps).length);
            for(String hint:res.getStringArray(R.array.ad_failure_steps))assertFalse(hint.trim().isEmpty());
            assertTrue(res.getString(R.string.foot_count,12,"500 MB","80%",3).contains("500 MB"));
            assertTrue(res.getString(R.string.signal_span,"A","B",3,-77).contains("77"));
            assertFalse(res.getString(R.string.timer_window,1,3,"00:01:00.0").isEmpty());
            assertFalse(res.getString(R.string.clip_map_note,2,3,5).isEmpty());
            assertEquals(11,res.getStringArray(R.array.pa_links).length);
        }
        try(ActivityScenario<CapabilityActivity> center=ActivityScenario.launch(intent(CapabilityActivity.class))){
            center.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                assertNotNull(root.findViewWithTag("pa.filter"));
                assertNotNull(root.findViewWithTag("pa.drift"));
                ((android.widget.EditText)root.findViewWithTag("pa.search")).setText(context.getPackageName());
                root.findViewWithTag("pa.tab.1").performClick();
            });
            center.recreate();
            center.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                assertEquals(context.getPackageName(),((android.widget.EditText)root.findViewWithTag("pa.search")).getText().toString());
                assertTrue(root.findViewWithTag("pa.tab.1").isSelected());
                assertFalse(root.findViewWithTag("pa.review").isShown());
            });
        }
        assertEquals(count,ChangeLog.all(context).length());
    }

    @Test public void specialAccessShowsDeclarationsWithoutReadingPoliciesOffline(){
        SpecialAccess audit=SpecialAccess.scan(context);
        int expected=android.os.Build.VERSION.SDK_INT>=31?6:android.os.Build.VERSION.SDK_INT>=30?5:4;
        assertEquals(expected,audit.groups.size());
        boolean found=false;
        for(AccessPolicy.Row target:audit.groups.get(SpecialPolicy.INSTALL)){
            if(target.pkg.equals(context.getPackageName())){
                found=true;
                assertEquals(AccessPolicy.Mode.UNKNOWN,SpecialAccess.read(context,null,SpecialPolicy.INSTALL,target));
            }
        }
        assertTrue(found);
        try(ActivityScenario<SpecialAccessActivity> screen=ActivityScenario.launch(intent(SpecialAccessActivity.class))){
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertFalse(root.findViewWithTag("special.read").isEnabled());
                ((android.widget.EditText)root.findViewWithTag("special.search")).setText(context.getPackageName());
                root.findViewWithTag("special.system").performClick();
            });
            screen.recreate();
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertEquals(context.getPackageName(),((android.widget.EditText)root.findViewWithTag("special.search")).getText().toString());
                assertTrue(((android.widget.CheckBox)root.findViewWithTag("special.system")).isChecked());
                assertFalse(root.findViewWithTag("special.read").isEnabled());
            });
        }
    }

    @Test public void homeSearchFavoritesAndModeSurviveRecreation() {
        android.content.SharedPreferences prefs=context.getSharedPreferences("home",Context.MODE_PRIVATE);
        boolean pro=prefs.getBoolean("pro",false);
        String order=prefs.getString("pinOrder","");
        java.util.Set<String> pins=new java.util.HashSet<>(prefs.getStringSet("stars",java.util.Collections.emptySet()));
        prefs.edit().remove("stars").remove("pinOrder").putBoolean("pro",false).apply();
        try (ActivityScenario<MainActivity> screen=ActivityScenario.launch(intent(MainActivity.class))) {
            screen.onActivity(page->{
                View root=page.getWindow().getDecorView();
                assertNotNull(root.findViewWithTag("tool.DOWNLOAD"));
                assertNull(root.findViewWithTag("tool.APPS"));
                assertNull(root.findViewWithTag("home.device"));
                assertNull(root.findViewWithTag("home.connection"));
                assertNull(root.findViewWithTag("studio.open"));
                assertTrue(root.findViewWithTag("home.more").performClick());
                assertNotNull(root.findViewWithTag("home.device"));
                assertNotNull(root.findViewWithTag("studio.open"));
                assertNull(root.findViewWithTag("home.connection"));
                assertNotNull(root.findViewWithTag("lock.APPS"));
                android.widget.TextView allGroups=root.findViewWithTag("home.category.0");
                int normal=0;
                for(Module t:Module.ALL)normal++;
                assertEquals(page.getString(R.string.home_group_count,page.getResources().getStringArray(R.array.exp_groups)[0],normal),allGroups.getText().toString());
                assertEquals(View.VISIBLE,root.findViewWithTag("home.category.1").getVisibility());
                root.findViewWithTag("home.category.3").performClick();
                assertNotNull(root.findViewWithTag("tool.DOWNLOAD"));
                assertNull(root.findViewWithTag("tool.CLOCK"));
                root.findViewWithTag("home.tab.0").performClick();
                assertTrue(allGroups.isSelected());
                assertNotNull(root.findViewWithTag("tool.CLOCK"));
                android.widget.EditText q=root.findViewWithTag("home.query");
                q.setText("ＳＨＡ-５１２");
                assertNotNull(root.findViewWithTag("tool.INTEGRITY"));
                View retained=root.findViewWithTag("tool.INTEGRITY");
                q.setText("sha-512");
                assertSame(retained,root.findViewWithTag("tool.INTEGRITY"));
                assertNull(root.findViewWithTag("tool.CLOCK"));
                root.findViewWithTag("pin.INTEGRITY").performClick();
                assertTrue(root.findViewWithTag("pin.INTEGRITY").isSelected());
                q.setText("");
                root.findViewWithTag("home.tab.1").performClick();
                assertNull(root.findViewWithTag("tool.INSTALL"));
            });
            screen.recreate();
            screen.onActivity(page->{
                View root=page.getWindow().getDecorView();
                assertTrue(root.findViewWithTag("home.tab.1").isSelected());
                assertTrue(root.findViewWithTag("pin.INTEGRITY").isSelected());
                root.findViewWithTag("pin.INTEGRITY").performClick();
                assertNull(root.findViewWithTag("tool.INTEGRITY"));
                root.findViewWithTag("home.tab.0").performClick();
                android.widget.EditText q=root.findViewWithTag("home.query");
                q.setText("shizuku");
                assertNotNull(root.findViewWithTag("tool.APPS"));
                assertFalse(prefs.getBoolean("pro",false));
                q.setSelection(1,5);
            });
            screen.recreate();
            screen.onActivity(page->{
                View root=page.getWindow().getDecorView();
                android.widget.EditText q=root.findViewWithTag("home.query");
                assertEquals("shizuku",q.getText().toString());
                assertEquals(1,q.getSelectionStart());assertEquals(5,q.getSelectionEnd());
                assertTrue(page.onKeyShortcut(android.view.KeyEvent.KEYCODE_F,
                    new android.view.KeyEvent(0,0,android.view.KeyEvent.ACTION_DOWN,
                        android.view.KeyEvent.KEYCODE_F,0,android.view.KeyEvent.META_CTRL_ON)));
                assertEquals(0,q.getSelectionStart());assertEquals(q.length(),q.getSelectionEnd());
                q.setText("");
                assertNotNull(root.findViewWithTag("tool.CLOCK"));
            });
        } finally {prefs.edit().putBoolean("pro",pro).putStringSet("stars",pins).putString("pinOrder",order).apply();}
    }

    @Test public void converterRejectsAliasesAndStalePickerCallbacks() {
        Uri doc=Uri.parse("content://example.local/document/x");
        assertTrue(ConvertActivity.sameDocument(doc,Uri.parse("content://example.local/tree/root/document/x")));
        assertTrue(ConvertActivity.sameDocument(doc,Uri.parse("content://example.local/document/x?ref=123")));
        assertFalse(ConvertActivity.sameDocument(doc,Uri.parse("content://other.local/document/x")));
        assertFalse(ConvertActivity.sameDocument(doc,Uri.parse("content://example.local/document/y")));
        try(ActivityScenario<ConvertActivity> screen=ActivityScenario.launch(intent(ConvertActivity.class))){
            screen.onActivity(page->{
                page.onActivityResult(71,Activity.RESULT_OK,new Intent().setData(doc));
                assertTrue(contents(page.getWindow().getDecorView()).contains(page.getString(R.string.cv_none)));
            });
        }
    }

    @Test public void converterLabelsAndQuantityStringsUseDeviceLanguage(){
        String[] tags={"en","zh-CN","zh-TW"};
        String[] audio={"Audio","音频","音訊"};
        for(int i=0;i<tags.length;i++){
            android.content.res.Configuration config=new android.content.res.Configuration(context.getResources().getConfiguration());
            config.setLocale(java.util.Locale.forLanguageTag(tags[i]));
            Context c=context.createConfigurationContext(config);
            assertEquals(audio[i],ConvertLabels.category(c,FileDetector.category(ConvertPolicy.Mode.AUDIO_WAV)));
            java.util.Set<String> titles=new java.util.HashSet<>();
            for(String category:FileDetector.CATEGORIES)assertTrue(titles.add(ConvertLabels.category(c,category)));
            for(ConvertPolicy.Mode mode:ConvertPolicy.Mode.values())assertFalse(ConvertLabels.mode(c,mode).trim().isEmpty());
            assertEquals(c.getString(R.string.cvt_1),ConvertLabels.detected(c,"未识别的文件"));
            assertTrue(c.getString(R.string.desk_dl_handoff,"release-100%.apk").endsWith("release-100%.apk"));
            assertTrue(c.getString(R.string.desk_download_percent,"Test",56).contains("56%"));
            String one=c.getResources().getQuantityString(R.plurals.desk_confirm_remove,1,1);
            String many=c.getResources().getQuantityString(R.plurals.desk_confirm_remove,3,3);
            assertTrue(one.contains("1")&&many.contains("3"));
            if(i==0){assertTrue(one.endsWith(" app"));assertTrue(many.endsWith(" apps"));}
        }
    }

    private static void awaitBench(ActivityScenario<WorkbenchActivity> screen,String tag)throws Exception{
        AtomicBoolean present=new AtomicBoolean();
        long deadline=android.os.SystemClock.elapsedRealtime()+20000;
        do{
            screen.onActivity(a->present.set(a.getWindow().getDecorView().findViewWithTag(tag)!=null));
            if(present.get())return;
            Thread.sleep(100);
        }while(android.os.SystemClock.elapsedRealtime()<deadline);
        fail("Missing workbench control "+tag);
    }
    @Test public void duplicatesSurviveRotationAndOnlyChangeSelection()throws Exception{
        String before=ChangeLog.all(context).toString();
        java.util.List<Uri> files=Arrays.asList(SmokeApkProvider.APK,SmokeApkProvider.COPY);
        Intent route=WorkbenchActivity.route(context,ConvertActivity.class,files,"FILE_ZIP");
        assertEquals("FILE_ZIP",route.getStringExtra("bench.format"));
        assertEquals(2,route.getClipData().getItemCount());
        assertEquals(files.get(1),route.getClipData().getItemAt(1).getUri());
        Intent launch=WorkbenchActivity.route(context,WorkbenchActivity.class,files,null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<WorkbenchActivity> screen=ActivityScenario.launch(launch)){
            awaitBench(screen,"bench.scan");
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertNull("Native title must not duplicate the workbench toolbar",a.getActionBar());
                assertTrue(contents(root).contains("fixture.apk"));
                assertTrue(contents(root).contains("copy.apk"));
                assertNull(root.findViewWithTag("bench.unique"));
                root.findViewWithTag("bench.order").performClick();
                assertTrue(((TextView)root.findViewWithTag("bench.pos.1")).getText().toString().contains("fixture.apk"));
                root.findViewWithTag("bench.move.2.-1").performClick();
                assertTrue(((TextView)root.findViewWithTag("bench.pos.1")).getText().toString().contains("copy.apk"));
                root.findViewWithTag("bench.undo").performClick();
                assertTrue(((TextView)root.findViewWithTag("bench.pos.1")).getText().toString().contains("fixture.apk"));
                root.findViewWithTag("bench.redo").performClick();
                assertTrue(((TextView)root.findViewWithTag("bench.pos.1")).getText().toString().contains("copy.apk"));
                root.findViewWithTag("bench.done").performClick();
                root.findViewWithTag("bench.scan").performClick();
            });
            awaitBench(screen,"bench.unique");
            screen.recreate();
            awaitBench(screen,"bench.unique");
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertNotNull(root.findViewWithTag("bench.result"));
                assertTrue(contents(root).contains("SHA-256"));
                root.findViewWithTag("bench.unique").performClick();
                assertNull(root.findViewWithTag("bench.unique"));
                assertTrue(contents(root).contains("1 / 2"));
                android.widget.CheckBox kept=root.findViewWithTag("bench.item");
                assertTrue(kept.isChecked());
                assertEquals("copy.apk",kept.getContentDescription().toString());
                assertTrue(contents(root).contains("copy.apk"));
            });
        }
        assertEquals(before,ChangeLog.all(context).toString());
    }

    @Test public void launcherAndPinnedToolArtworkUseSafeDistinctGlyphs()throws Exception{
        ArtworkProbe.verify(context);
    }

    @Test public void catalogAndDeviceReadingsAreBounded(){
        java.util.Set<Module> seen=java.util.EnumSet.noneOf(Module.class);
        for(Module t:Module.ALL)assertTrue(seen.add(t));
        assertEquals(Module.values().length,seen.size());
        assertEquals(-1,DeviceSnapshot.used(0,0));
        assertEquals(-1,DeviceSnapshot.used(10,11));
        assertEquals(75,DeviceSnapshot.used(100,25));
        assertEquals("A,C,B",ToolSearch.promote("C,B,A,D","A",3));
    }

    @Test public void failedReselectionCannotShowStaleIntegritySuccess() {
        try (ActivityScenario<Activity> screen = ActivityScenario.launch(intent(IntegrityActivity.class))) {
            screen.onActivity(activity -> {
                IntegrityActivity page = (IntegrityActivity) activity;
                try {
                    java.lang.reflect.Field pending = IntegrityActivity.class.getDeclaredField("pendingPicker");
                    java.lang.reflect.Field a = IntegrityActivity.class.getDeclaredField("a");
                    java.lang.reflect.Field b = IntegrityActivity.class.getDeclaredField("b");
                    java.lang.reflect.Field input = IntegrityActivity.class.getDeclaredField("expected");
                    pending.setAccessible(true);
                    a.setAccessible(true);
                    b.setAccessible(true);
                    input.setAccessible(true);
                    FileIntegrity.Result hash = FileIntegrity.read(new java.io.ByteArrayInputStream(new byte[]{1}),
                            () -> false, count -> {});
                    android.widget.EditText expected = (android.widget.EditText) input.get(page);
                    a.set(page, hash);
                    b.set(page, hash);
                    expected.setText(hash.sha256);
                    View root = activity.getWindow().getDecorView();
                    pending.setInt(page, 301);
                    page.onActivityResult(301, Activity.RESULT_CANCELED, null);
                    assertSame(hash, a.get(page));
                    assertSame(hash, b.get(page));
                    assertTrue(contents(root).contains(page.getString(R.string.integrity_match)));
                    expected.setText(hash.sha256 + new String(new char[500]).replace((char) 0, ' ') + "x");
                    assertTrue(contents(root).contains(page.getString(R.string.integrity_invalid)));
                    expected.setText(hash.sha256);
                    pending.setInt(page, 302);
                    page.onActivityResult(302, Activity.RESULT_OK, new Intent());
                    assertSame(hash, a.get(page));
                    assertNull(b.get(page));
                    pending.setInt(page, 301);
                    page.onActivityResult(301, Activity.RESULT_OK, new Intent().setData(Uri.parse("file:///invalid")));
                    assertNull(a.get(page));
                    assertNull(b.get(page));
                    assertFalse(button(root, page.getString(R.string.integrity_copy256)).isEnabled());
                    assertEquals(View.GONE, root.findViewWithTag("hash.retry").getVisibility());
                    assertTrue(contents(root).contains(page.getString(R.string.integrity_failed)));
                } catch (Exception e) { throw new AssertionError(e); }
            });
        }
    }

    @Test public void failedContentReadRetainsRetryUntilReset() throws Exception {
        try (ActivityScenario<Activity> screen = ActivityScenario.launch(intent(IntegrityActivity.class))) {
            screen.onActivity(activity -> {
                IntegrityActivity page = (IntegrityActivity) activity;
                try {
                    java.lang.reflect.Field pending = IntegrityActivity.class.getDeclaredField("pendingPicker");
                    pending.setAccessible(true);
                    pending.setInt(page, 301);
                    page.onActivityResult(301, Activity.RESULT_OK, new Intent()
                            .setData(Uri.parse("content://example.invalid.modify/no-provider")));
                } catch (Exception e) { throw new AssertionError(e); }
            });
            java.util.concurrent.atomic.AtomicBoolean ready = new java.util.concurrent.atomic.AtomicBoolean();
            for (int i = 0; i < 50 && !ready.get(); i++) {
                android.os.SystemClock.sleep(100);
                screen.onActivity(activity -> ready.set(activity.getWindow().getDecorView()
                        .findViewWithTag("hash.retry").getVisibility() == View.VISIBLE));
            }
            assertTrue(ready.get());
            screen.recreate();
            screen.onActivity(activity -> {
                View root = activity.getWindow().getDecorView();
                View retry = root.findViewWithTag("hash.retry");
                assertEquals(View.VISIBLE, retry.getVisibility());
                assertTrue(retry.isEnabled());
                assertFalse(button(root, activity.getString(R.string.integrity_copy256)).isEnabled());
                button(root, activity.getString(R.string.hash_reset)).performClick();
                assertEquals(View.GONE, retry.getVisibility());
            });
        }
    }

    @Test public void batchReviewWithNoBaselineDoesNotCreateOne()throws Exception{
        String pkg="com.example.modify.no_baseline_fixture";
        String before=ChangeLog.all(context).toString();
        assertNull(DiagnosticArchive.read(context,pkg));
        Intent open=intent(BatchAuditActivity.class).putStringArrayListExtra("packages",new java.util.ArrayList<>(Arrays.asList(pkg)));
        try(ActivityScenario<BatchAuditActivity> screen=ActivityScenario.launch(open)){
            AtomicBoolean ready=new AtomicBoolean();
            for(int i=0;i<100&&!ready.get();i++){
                screen.onActivity(a->ready.set(contents(a.getWindow().getDecorView()).contains(a.getString(R.string.pi_missing))));
                if(!ready.get())Thread.sleep(100);
            }
            assertTrue(ready.get());
        }
        assertNull(DiagnosticArchive.read(context,pkg));
        assertEquals(before,ChangeLog.all(context).toString());
    }

    @Test public void reportTreeReadsNestedFilesAndReportsUnavailableEntries()throws Exception{
        java.io.File temp=java.nio.file.Files.createTempDirectory(context.getCacheDir().toPath(),"report-tree-test-").toFile();
        Uri tree=android.provider.DocumentsContract.buildTreeDocumentUri("com.often591.modify.reporttreefixture","root");
        ReportBundle scan=new ReportBundle(temp,65536);
        new ReportTree(context.getContentResolver(),tree,scan,in->in,new android.os.CancellationSignal()).read();
        scan.finish();
        ReportBundle sample=ReportBundle.load(temp);
        assertEquals("FOLDER",sample.kind);
        assertTrue(new java.io.File(temp,"FS/data/anr/anr_01").isFile());
        assertEquals("dumpstate.txt",sample.sources.get(0).name);
        assertTrue(sample.verified);
        int denied=0,invalid=0,anr=0;
        for(ReportBundle.Source item:sample.sources){
            if(item.state==ReportBundle.UNREADABLE)denied++;
            if(item.state==ReportBundle.UNSAFE)invalid++;
            if(item.evidence!=null)anr+=item.evidence.counts[0];
        }
        assertEquals(1,denied);assertEquals(2,invalid);assertEquals(1,anr);
    }

    private static java.lang.reflect.Field photoField(String name){
        try{
            java.lang.reflect.Field field=PhotoGradeActivity.class.getDeclaredField(name);
            field.setAccessible(true);return field;
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    @Test public void photoDraftSurvivesRotationCancellationAndUnreadableReplacement()throws Exception{
        Uri output=Uri.parse("content://example.invalid.modify/saved");
        android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(16,10,android.graphics.Bitmap.Config.ARGB_8888);
        try(ActivityScenario<PhotoGradeActivity> screen=ActivityScenario.launch(intent(PhotoGradeActivity.class))){
            screen.onActivity(a->{
                try{
                    photoField("edited").set(a,image);
                    photoField("source").set(a,Uri.parse("content://example.invalid.modify/source"));
                    photoField("savedFile").set(a,output);
                    java.lang.reflect.Method values=PhotoGradeActivity.class.getDeclaredMethod("values");
                    values.setAccessible(true);photoField("savedValues").set(a,values.invoke(a));
                    ((android.widget.CheckBox)photoField("wipe").get(a)).setChecked(true);
                    ((android.widget.SeekBar)photoField("divider").get(a)).setProgress(71);
                    ((Button)photoField("advanced").get(a)).performClick();
                    photoField("busy").setBoolean(a,true);photoField("pendingPicker").setInt(a,71);
                }catch(ReflectiveOperationException e){throw new AssertionError(e);}
            });
            screen.recreate();
            screen.onActivity(a->{
                try{
                    assertSame(image,photoField("edited").get(a));
                    assertTrue(((android.widget.CheckBox)photoField("wipe").get(a)).isChecked());
                    assertEquals(71,((android.widget.SeekBar)photoField("divider").get(a)).getProgress());
                    assertEquals(View.VISIBLE,((View)photoField("extra").get(a)).getVisibility());
                    a.onActivityResult(72,Activity.RESULT_OK,new Intent().setData(output));
                    assertEquals(71,photoField("pendingPicker").getInt(a));
                    a.onActivityResult(71,Activity.RESULT_CANCELED,null);
                    assertEquals(View.VISIBLE,((View)photoField("nextTool").get(a)).getVisibility());
                    photoField("busy").setBoolean(a,true);photoField("pendingPicker").setInt(a,71);
                    a.onActivityResult(71,Activity.RESULT_OK,new Intent().setData(Uri.parse("content://example.invalid.modify/bad")));
                }catch(ReflectiveOperationException e){throw new AssertionError(e);}
            });
            AtomicBoolean done=new AtomicBoolean();
            for(int i=0;i<50&&!done.get();i++){
                Thread.sleep(100);
                screen.onActivity(a->{
                    try{
                        if(photoField("busy").getBoolean(a))return;
                        assertSame(image,photoField("edited").get(a));
                        assertEquals(output,photoField("savedFile").get(a));
                        assertEquals(View.VISIBLE,((View)photoField("nextTool").get(a)).getVisibility());
                        done.set(true);
                    }catch(ReflectiveOperationException e){throw new AssertionError(e);}
                });
            }
            assertTrue(done.get());
        }
    }
    @Test public void photoFocusCanOpenAndCloseWithoutEditingSource(){
        try(ActivityScenario<PhotoGradeActivity> screen=ActivityScenario.launch(intent(PhotoGradeActivity.class))){
            screen.onActivity(a->{
                android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(32,16,android.graphics.Bitmap.Config.ARGB_8888);
                image.eraseColor(android.graphics.Color.YELLOW);
                android.app.Dialog d=PhotoFocus.show(a,image,PhotoGrade.filter(PhotoGrade.Preset.COOL,100,0,100));
                try{
                    assertTrue(d.isShowing());
                    Button zoom=button(d.getWindow().getDecorView(),"2×");assertNotNull(zoom);
                    assertTrue(zoom.performClick());
                    assertEquals(android.graphics.Color.YELLOW,image.getPixel(0,0));
                }finally{d.dismiss();}
            });
        }
    }
    @Test public void verifiedMainOpensEventIndex()throws Exception{
        java.io.File dir=new java.io.File(context.getCacheDir(),"report-current");
        org.junit.Assume.assumeTrue("Do not replace an existing cache",dir.mkdir());
        try{
            ReportBundle scan=new ReportBundle(dir,65536);
            String body="== dumpstate: 2026-10-20 10:00:00\n------ SYSTEM LOG ------\nANR in com.example.test\n";
            scan.input(new java.io.ByteArrayInputStream(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"bugreport-test.txt");
            scan.finish();assertTrue(scan.verified);
            try(ActivityScenario<ReportOverviewActivity> screen=ActivityScenario.launch(intent(ReportOverviewActivity.class))){
                AtomicBoolean opened=new AtomicBoolean(),done=new AtomicBoolean();
                for(int i=0;i<100&&!done.get();i++){
                    screen.onActivity(a->{
                        Button open=a.getWindow().getDecorView().findViewWithTag("reports.explore");
                        if(open==null)return;
                        assertNotNull(a.getWindow().getDecorView().findViewWithTag("reports.sections"));
                        if(!opened.get()){
                            View inspect=a.getWindow().getDecorView().findViewWithTag("reports.structure");
                            assertNotNull(inspect);
                            assertTrue(inspect.performClick());
                            try{
                                java.lang.reflect.Field dialog=ReportOverviewActivity.class.getDeclaredField("queryDialog");
                                dialog.setAccessible(true);
                                android.app.Dialog sheet=(android.app.Dialog)dialog.get(a);
                                View root=sheet.getWindow().getDecorView();
                                assertNotNull(root.findViewWithTag("reports.structure.0"));
                                assertNotNull(root.findViewWithTag("reports.structure.3"));
                                assertNull(root.findViewWithTag("reports.structure.2"));
                                assertTrue(contents(root).contains(a.getString(R.string.structure_info)));
                                sheet.dismiss();
                            }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
                            assertTrue(open.isEnabled());opened.set(open.performClick());
                        }
                        else done.set(open.getText().toString().endsWith("1"));
                    });
                    if(!done.get())Thread.sleep(100);
                }
                assertTrue(done.get());
            }
        }finally{
            new java.io.File(dir,ReportBundle.INDEX_FILE).delete();
            new java.io.File(dir,"report.txt").delete();dir.delete();
        }
    }
    @Test public void reportOverviewKeepsIndexedEvidenceAfterRotation()throws Exception{
        java.io.File dir=new java.io.File(context.getCacheDir(),"report-current");
        org.junit.Assume.assumeTrue("Do not replace an existing cache",dir.mkdir());
        try{
            ReportBundle scan=new ReportBundle(dir,65536);
            String body="[ro.product.model]: [FixtureDevice]\nANR in com.example.fixture\n";
            scan.input(new java.io.ByteArrayInputStream(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"demo.log");
            scan.finish();
            try(ActivityScenario<ReportOverviewActivity> screen=ActivityScenario.launch(intent(ReportOverviewActivity.class))){
                for(int pass=0;pass<2;pass++){
                    if(pass==1)screen.recreate();
                    AtomicBoolean ready=new AtomicBoolean();
                    for(int i=0;i<100&&!ready.get();i++){
                        screen.onActivity(a->{
                            View root=a.getWindow().getDecorView();
                            if(root.findViewWithTag("reports.coverage")==null)return;
                            String text=contents(root);
                            assertTrue(text.contains("FixtureDevice"));assertTrue(text.contains("com.example.fixture"));
                            assertTrue(text.contains(a.getString(R.string.rep_fragment)));
                            assertFalse(root.findViewWithTag("reports.deep").isEnabled());
                            assertTrue(root.findViewWithTag("reports.structure").isEnabled());
                            assertNull(root.findViewWithTag("reports.explore"));
                            assertNotNull(button(root,a.getString(R.string.rep_context)));
                            ready.set(true);
                        });
                        if(!ready.get())Thread.sleep(100);
                    }
                    assertTrue(ready.get());
                }
            }
        }finally{
            new java.io.File(dir,ReportBundle.INDEX_FILE).delete();
            new java.io.File(dir,"report.txt").delete();dir.delete();
        }
    }

    @Test public void bugReportPageIsPrivateAndReadOnly() {
        String before = ChangeLog.all(context).toString();
        try (ActivityScenario<Activity> screen = ActivityScenario.launch(intent(BugReportActivity.class))) {
            screen.onActivity(activity -> {
                assertPage(activity);
                View root = activity.getWindow().getDecorView();
                assertTrue(contents(root).contains(activity.getString(R.string.bug_privacy)));
                assertTrue(contents(root).contains(activity.getString(R.string.bug_explanation)));
                Button pick = button(root, activity.getString(R.string.bug_pick));
                assertNotNull(root.findViewWithTag("reports.folder"));
                Button cancel = button(root, activity.getString(R.string.bug_cancel));
                assertNotNull(pick); assertTrue(pick.isEnabled());
                assertNotNull(cancel); assertFalse(cancel.isEnabled());
            });
            screen.recreate(); screen.onActivity(OfflineSmokeTest::assertPage);
        }
        assertEquals(before, ChangeLog.all(context).toString());
    }
    private void assertBlockedConnectionKeepsMainResponsive() throws Exception {
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        ConnectionWorker worker = new ConnectionWorker(new ConnectionWorker.Dispatch() {
            public void post(Runnable task) { main.post(task); }
            public void later(Runnable task, long millis) { main.postDelayed(task, millis); }
        });
        CountDownLatch release = new CountDownLatch(1), entered = new CountDownLatch(1);
        CountDownLatch expired = new CountDownLatch(1), complete = new CountDownLatch(1), heartbeat = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> assertTrue(worker.execute(() -> {
                assertNotSame(android.os.Looper.getMainLooper(), android.os.Looper.myLooper());
                entered.countDown(); release.await();
            }, 150, expired::countDown, error -> { failure.set(error); complete.countDown(); })));
            assertTrue(entered.await(3, TimeUnit.SECONDS)); main.post(heartbeat::countDown);
            assertTrue("Blocked connection held the main thread", heartbeat.await(3, TimeUnit.SECONDS));
            assertTrue("Connection timeout was not visible to UI", expired.await(3, TimeUnit.SECONDS));
            assertTrue("Timeout must retain the occupied worker", worker.busy());
            assertFalse(worker.execute(() -> { throw new AssertionError("RPC backlog grew while blocked"); }, 100, () -> {}, error -> {}));
            try (ActivityScenario<Activity> cold = ActivityScenario.launch(intent(MainActivity.class))) {
                cold.onActivity(OfflineSmokeTest::assertPage);
                cold.recreate(); cold.onActivity(OfflineSmokeTest::assertPage);
            }
            release.countDown(); assertTrue(complete.await(3, TimeUnit.SECONDS)); assertNull(failure.get());
        } finally { release.countDown(); worker.close(); }
    }
    @Test public void converterOpensWithoutShizukuAndDoesNotTouchChangeLog() throws Exception {
        String before=ChangeLog.all(context).toString();
        try(ActivityScenario<ConvertActivity> screen=ActivityScenario.launch(intent(ConvertActivity.class))){
            screen.onActivity(activity -> {
                assertPage(activity);
                String text=contents(activity.getWindow().getDecorView());
                assertTrue(text.contains(activity.getString(R.string.cv_head)));
                assertFalse("formats stay hidden until a file is detected",text.contains("JPEG"));
                assertTrue(text.contains("PDF"));
                Button action=button(activity.getWindow().getDecorView(),activity.getString(R.string.cv_convert));
                assertNotNull(action);
                assertFalse(action.isEnabled());
            });
            screen.recreate();
            screen.onActivity(OfflineSmokeTest::assertPage);
        }
        assertEquals(before,ChangeLog.all(context).toString());
    }
    @Test public void converterListsAllUnreadableInputsAfterRotation() throws Exception {
        java.util.ArrayList<Uri> sources=new java.util.ArrayList<>();
        sources.add(Uri.parse("content://example.invalid.modify/a"));
        sources.add(Uri.parse("content://example.invalid.modify/b"));
        Intent batch=intent(ConvertActivity.class).setAction(Intent.ACTION_SEND_MULTIPLE)
                .setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,sources);
        try(ActivityScenario<ConvertActivity> page=ActivityScenario.launch(batch)){
            page.recreate();
            java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
            for(int i=0;i<50&&!ready.get();i++){
                android.os.SystemClock.sleep(100);
                page.onActivity(a->ready.set(a.getWindow().getDecorView()
                        .findViewWithTag("convert.retry").getVisibility()==View.VISIBLE));
            }
            assertTrue(ready.get());
            page.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertTrue(contents(root).contains(a.getString(R.string.cv_unreadable,2,2)));
                assertFalse(button(root,a.getString(R.string.cv_convert)).isEnabled());
            });
        }
    }

    @Test public void converterAcceptsContentSharesButRejectsRemoteSchemes() throws Exception {
        Intent bad=intent(ConvertActivity.class).setAction(Intent.ACTION_SEND).setType("image/png")
                .putExtra(Intent.EXTRA_STREAM,Uri.parse("https://example.invalid/remote.png"));
        try(ActivityScenario<ConvertActivity> page=ActivityScenario.launch(bad)){
            page.onActivity(activity->{
                String content=contents(activity.getWindow().getDecorView());
                assertTrue(content,content.contains(activity.getString(R.string.cv_only_granted)));
                Button save=button(activity.getWindow().getDecorView(),activity.getString(R.string.cv_convert));
                assertNotNull(save);assertFalse(save.isEnabled());
            });
        }
        Intent accepted=intent(ConvertActivity.class).setAction(Intent.ACTION_SEND).setType("image/png")
                .putExtra(Intent.EXTRA_STREAM,Uri.parse("content://example.invalid/authorized.png"));
        try(ActivityScenario<ConvertActivity> page=ActivityScenario.launch(accepted)){
            page.onActivity(activity->{
                String content=contents(activity.getWindow().getDecorView());
                assertTrue(content,content.contains(activity.getString(R.string.cv_selected_n,1)));
                Button save=button(activity.getWindow().getDecorView(),activity.getString(R.string.cv_convert));
                assertNotNull(save);assertFalse("a target format must be chosen first",save.isEnabled());
            });
        }
    }
    @Test public void unavailablePrivilegeActionsStayDisabledAndExplained()throws Exception {
        try(ActivityScenario<RecycleActivity> bin=ActivityScenario.launch(intent(RecycleActivity.class))){
            bin.recreate();
            bin.onActivity(activity->{
                View root=activity.getWindow().getDecorView();
                assertNotNull(root.findViewWithTag("loaded.filter"));
                assertFalse(root.findViewWithTag("recycle.empty").isEnabled());
            });
        }
        try(ActivityScenario<Activity> files=ActivityScenario.launch(intent(FilesActivity.class))){
            files.onActivity(activity->{View decor=activity.getWindow().getDecorView();assertTrue(contents(decor).contains(activity.getString(R.string.files_2)));
                Button paste=button(decor,activity.getString(R.string.files_8));assertNotNull(paste);assertFalse(paste.isEnabled());});
        }
        try(ActivityScenario<Activity> install=ActivityScenario.launch(intent(InstallActivity.class))){
            install.onActivity(activity->{View decor=activity.getWindow().getDecorView();assertTrue(contents(decor).contains(activity.getString(R.string.start_shell_off)));
                Button confirm=button(decor,activity.getString(R.string.inst_8));assertNotNull(confirm);assertFalse(confirm.isEnabled());});
        }
    }
    @Test public void removedOptimizationRouteFallsBackToHistoryWithoutMutating()throws Exception {
        String before=ChangeLog.all(context).toString();
        for(Module module:Module.values())assertNotEquals("TUNE",module.name());
        // Old Binder transaction IDs remain compatible with outstanding history,
        // but even a direct old preview request may no longer change the display.
        try { new ShellService(); fail("Context-free privileged service must be denied"); }
        catch (SecurityException expected) { assertEquals(OfficialSignature.DENIED, expected.getMessage()); }
        ShellService legacyService=new ShellService(context);
        for(String result:new String[]{legacyService.displayPreview("0123456789abcdef0123456789abcdef","density","420","reset"),
                legacyService.displayPreview(null,null,null,null)}){
            assertFalse(Shell.parse(result).ok);assertTrue(result,result.contains("优化功能已移除"));
        }
        try(ActivityScenario<Activity> screen=ActivityScenario.launch(intent(ModuleActivity.class).putExtra("module","TUNE"))){
            awaitWorker();screen.onActivity(activity->{
                assertPage(activity);assertEquals(activity.getString(R.string.module_0),activity.getTitle().toString());
                assertNotNull(button(activity.getWindow().getDecorView(),activity.getString(R.string.module_3)));
            });
            screen.recreate();awaitWorker();screen.onActivity(OfflineSmokeTest::assertPage);
        }
        assertEquals("An old navigation extra must never replay an optimization",before,ChangeLog.all(context).toString());
    }
    @Test public void monitorRefreshesEveryPanelAndStopsWhileHidden()throws Exception {
        String before=ChangeLog.all(context).toString();
        try(ActivityScenario<MonitorActivity> screen=ActivityScenario.launch(intent(MonitorActivity.class))){
            MonitorUiTestSupport.awaitAutomaticUpdates(screen,2,false,14);
            screen.onActivity(activity->{
                android.widget.CheckBox source=activity.getWindow().getDecorView().findViewWithTag("monitor.csv.source");
                assertFalse(source.isChecked());source.performClick();assertTrue(source.isChecked());
                LiveTrend chart=new LiveTrend(activity);
                chart.addCpu(81,1000,1);chart.addCpu(98,2000,2);chart.addRam(40,3000);
                assertTrue(chart.summary().contains(activity.getString(R.string.lab_cpu)));
                assertTrue(chart.csv(true).contains("2000,CPU,98.0,cpuinfo"));
                assertFalse(chart.csv(false).contains("cpu_source"));
                chart.reset(5000);assertEquals("",chart.csv(true));
                for(MonitorLoop.Topic topic:MonitorLoop.Topic.values())if(topic!=MonitorLoop.Topic.DEVICE&&topic!=MonitorLoop.Topic.NETWORK)
                    assertTrue("Missing privilege must be explained for "+topic,
                            MonitorUiTestSupport.text(activity,topic,"body").contains("Shizuku"));
            });
            screen.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            AtomicReference<String> stopped=new AtomicReference<>();
            screen.onActivity(activity->stopped.set(MonitorUiTestSupport.snapshot(activity)));
            Thread.sleep(2300);
            screen.onActivity(activity->assertEquals("Hidden monitoring page kept changing",stopped.get(),MonitorUiTestSupport.snapshot(activity)));
            screen.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            MonitorUiTestSupport.awaitAutomaticUpdates(screen,2,false,14);
            screen.recreate();MonitorUiTestSupport.awaitAutomaticUpdates(screen,1,false,8);
        }
        assertEquals("Monitoring may never write system-change history",before,ChangeLog.all(context).toString());
    }
    @Test public void monitorSchedulerKeepsAllTopicsLiveAndDiscardsStoppedReads()throws Exception {
        android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        MonitorLoop.Dispatch dispatch=new MonitorLoop.Dispatch(){
            public void post(Runnable work){main.post(work);}
            public void later(Runnable work,long millis){main.postDelayed(work,millis);}
            public void remove(Runnable work){main.removeCallbacks(work);}
        };
        MonitorLoop.Clock clock=new MonitorLoop.Clock(){
            public long uptime(){return android.os.SystemClock.uptimeMillis();}
            public long wallTime(){return System.currentTimeMillis();}
        };
        int topics=MonitorLoop.Topic.values().length;
        AtomicIntegerArray reads=new AtomicIntegerArray(topics),delivered=new AtomicIntegerArray(topics);
        AtomicInteger callbacks=new AtomicInteger();AtomicReference<Throwable> failure=new AtomicReference<>();
        AtomicBoolean blockLog=new AtomicBoolean();
        CountDownLatch twice=new CountDownLatch(topics),entered=new CountDownLatch(1),release=new CountDownLatch(1),returned=new CountDownLatch(1);
        CountDownLatch heartbeat=new CountDownLatch(1),resumed=new CountDownLatch(1);
        MonitorLoop.Workers workers=new MonitorLoop.Workers(dispatch);
        MonitorLoop loop=new MonitorLoop(dispatch,clock,workers,(topic,cancelled)->{
            if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
                failure.compareAndSet(null,new AssertionError("Monitor reader ran on the main thread"));
            reads.incrementAndGet(topic.ordinal());
            if(topic==MonitorLoop.Topic.LOGS&&blockLog.get()){
                entered.countDown();
                try{assertTrue("Test did not release the old read",release.await(12,TimeUnit.SECONDS));}
                finally{returned.countDown();}
                return MonitorLoop.Sample.text("retired blocked result");
            }
            return MonitorLoop.Sample.text("fresh "+topic);
        },(topic,sample,time)->{
            if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())
                failure.compareAndSet(null,new AssertionError("Monitor callback did not run on the main thread"));
            callbacks.incrementAndGet();
            if(sample.text.equals("retired blocked result"))failure.compareAndSet(null,new AssertionError("Stopped read was rendered"));
            if(sample.text.equals("fresh "+topic)&&delivered.incrementAndGet(topic.ordinal())==2)twice.countDown();
            if(topic==MonitorLoop.Topic.LOGS&&sample.text.equals("fresh "+topic)&&release.getCount()==0)resumed.countDown();
        });
        try{
            InstrumentationRegistry.getInstrumentation().runOnMainSync(loop::start);
            assertTrue("Every topic must refresh automatically",twice.await(14,TimeUnit.SECONDS));
            blockLog.set(true);InstrumentationRegistry.getInstrumentation().runOnMainSync(loop::refresh);
            assertTrue("Blocking source was not entered",entered.await(3,TimeUnit.SECONDS));
            main.post(heartbeat::countDown);assertTrue("Blocked monitor read stalled UI",heartbeat.await(3,TimeUnit.SECONDS));
            InstrumentationRegistry.getInstrumentation().runOnMainSync(loop::stop);
            long idleDeadline=android.os.SystemClock.uptimeMillis()+3000;boolean idle=false;
            while(!idle&&android.os.SystemClock.uptimeMillis()<idleDeadline){
                idle=true;for(MonitorLoop.Topic topic:MonitorLoop.Topic.values())
                    if(topic!=MonitorLoop.Topic.LOGS&&workers.get(topic).busy())idle=false;
                if(!idle)Thread.sleep(10);
            }
            assertTrue("Already-started short reads did not return",idle);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            int callbackCount=callbacks.get();int[] readCounts=new int[topics];
            for(int i=0;i<topics;i++)readCounts[i]=reads.get(i);
            Thread.sleep(1500);
            assertEquals("Stopped controller still delivered samples",callbackCount,callbacks.get());
            for(int i=0;i<topics;i++)assertEquals("Stopped controller scheduled new topic "+i,readCounts[i],reads.get(i));
            blockLog.set(false);release.countDown();assertTrue(returned.await(3,TimeUnit.SECONDS));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("Late completion was delivered after stop",callbackCount,callbacks.get());
            InstrumentationRegistry.getInstrumentation().runOnMainSync(loop::start);
            assertTrue("Stopped controller did not resume a fresh read",resumed.await(5,TimeUnit.SECONDS));
            assertNull(failure.get());
        }finally{
            release.countDown();InstrumentationRegistry.getInstrumentation().runOnMainSync(loop::stop);workers.close();
        }
    }
    @Test public void missingShizukuNeverRunsMutationPlannerOrCreatesFalseHistory()throws Exception {
        String before=ChangeLog.all(context).toString();AtomicBoolean executed=new AtomicBoolean();
        AtomicReference<Shell.Result> result=new AtomicReference<>();CountDownLatch done=new CountDownLatch(1);
        ChangeLog.apply(context,"offline guard probe","com.example.offlineprobe",()->{
            executed.set(true);throw new AssertionError("Planner must not run without Shizuku");
        },value->{result.set(value);done.countDown();});
        assertTrue(done.await(10,TimeUnit.SECONDS));assertFalse(executed.get());assertNotNull(result.get());assertFalse(result.get().ok);
        assertTrue(result.get().output.contains("Shizuku"));assertEquals(before,ChangeLog.all(context).toString());
        assertTrue(Guard.isProtected(context,context.getPackageName()));
        assertTrue(Guard.isProtected(context,"android"));assertTrue(Guard.isProtected(context,"com.android.shell"));
        assertTrue(Guard.isProtected(context,"bad;package"));
    }
    private static InstallWork awaitPrepared()throws Exception {
        InstallWork work=InstallWork.current();assertNotNull("External content was not received",work);
        CountDownLatch terminal=new CountDownLatch(1);
        Runnable listener=()->{if(work.state!=InstallWork.State.PREPARING)terminal.countDown();};
        work.listen(listener);listener.run();
        try{assertTrue("APK preparation timed out",terminal.await(25,TimeUnit.SECONDS));}
        finally{work.unlisten(listener);}
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();return work;
    }
    @Test public void quickLaunchArrowsUseFilteredRowsAndIgnoreHeaders(){
        try(ActivityScenario<LabActivity> screen=ActivityScenario.launch(intent(LabActivity.class))){
            screen.onActivity(a->{
                java.util.Map<Module,String> indexes=new java.util.EnumMap<>(Module.class);
                for(Module t:Module.ALL)indexes.put(t,"fixturetool");
                AtomicReference<Module> launched=new AtomicReference<>();
                android.app.AlertDialog picker=QuickLaunch.show(a,indexes,t->launched.set(t));
                try{
                    android.widget.EditText field=picker.getWindow().getDecorView().findViewWithTag("quick.search");
                    android.widget.ListView list=picker.getWindow().getDecorView().findViewWithTag("quick.list");
                    field.setText("fixturetool");
                    assertEquals(Module.ALL.length,list.getCount()-list.getHeaderViewsCount());
                    for(int i=0;i<2;i++)field.dispatchKeyEvent(new android.view.KeyEvent(
                        android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_DOWN));
                    assertEquals(list.getHeaderViewsCount()+1,list.getCheckedItemPosition());
                    field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
                    assertEquals(Module.ALL[1],launched.get());
                }finally{picker.dismiss();}
            });
        }
    }
    @Test public void perToolMotionAndShortcutBindingsUseModuleIdentity(){
        android.content.SharedPreferences prefs=context.getSharedPreferences("home",0);
        String binding="slot.9",setting="tool.PHOTO_GRADE.style";
        String former=prefs.getString(binding,null);int before=prefs.getInt(setting,-1);
        try{
            prefs.edit().putInt(setting,5).putString(binding,"PHOTO_GRADE").apply();
            assertEquals(Module.PHOTO_GRADE,ToolProfiles.bound(context,9));
            try(ActivityScenario<PhotoGradeActivity> screen=ActivityScenario.launch(intent(PhotoGradeActivity.class))){
                screen.onActivity(a->{
                    assertEquals(5,ToolProfiles.choice(a,"style",0));
                    assertEquals(6,ToolProfiles.styles(a).length);
                    java.util.Set<Integer> resources=new java.util.HashSet<>();
                    for(int style=0;style<6;style++){
                        assertEquals(0,Motion.exitResource(style,0));
                        for(int speed=1;speed<=2;speed++){
                            int id=Motion.exitResource(style,speed);
                            assertTrue(resources.add(id));
                            android.view.animation.Animation anim=android.view.animation.AnimationUtils.loadAnimation(a,id);
                            assertEquals(speed==1?180L:110L,anim.computeDurationHint());
                        }
                    }
                    assertFalse(a.getWindow().getDecorView().findViewWithTag("photo.variations").isEnabled());
                });
            }
        }finally{
            android.content.SharedPreferences.Editor restore=prefs.edit().putString(binding,former);
            if(before==-1)restore.remove(setting);else restore.putInt(setting,before);
            restore.apply();
        }
    }
    @Test public void sameSizeDamagedReportNeverOpensAnalysis()throws Exception{
        java.io.File dir=new java.io.File(context.getCacheDir(),"report-current");
        org.junit.Assume.assumeTrue("Do not replace an existing cache",dir.mkdir());
        try{
            ReportBundle scan=new ReportBundle(dir,65536);
            String body="== dumpstate: 2026-10-20 10:00:00\n------ SYSTEM LOG ------\nANR in com.example.test\n";
            scan.input(new java.io.ByteArrayInputStream(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"bugreport-test.txt");
            java.io.File file=scan.finish();assertTrue(scan.verified);
            try(java.io.RandomAccessFile edit=new java.io.RandomAccessFile(file,"rw")){edit.writeByte('X');}
            try(ActivityScenario<ReportOverviewActivity> screen=ActivityScenario.launch(intent(ReportOverviewActivity.class))){
                AtomicBoolean rejected=new AtomicBoolean();
                for(int i=0;i<100&&!rejected.get();i++){
                    screen.onActivity(a->{
                        View root=a.getWindow().getDecorView();
                        assertNull(root.findViewWithTag("reports.deep"));
                        rejected.set(contents(root).contains(a.getString(R.string.cache_mismatch)));
                    });
                    if(!rejected.get())Thread.sleep(100);
                }
                assertTrue(rejected.get());
            }
        }finally{
            new java.io.File(dir,ReportBundle.INDEX_FILE).delete();
            new java.io.File(dir,"report.txt").delete();dir.delete();
        }
    }
    @Test public void offlineDeveloperToolsConvertsAndInvalidatesOldOutput()throws Exception{
        try(ActivityScenario<DeveloperToolsActivity> screen=ActivityScenario.launch(intent(DeveloperToolsActivity.class))){
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                ((android.widget.EditText)root.findViewWithTag("dev.input")).setText("0xFF");
                assertTrue(root.findViewWithTag("dev.chain").isEnabled());
                root.findViewWithTag("dev.run").performClick();
            });
            AtomicBoolean ready=new AtomicBoolean();
            for(int i=0;i<100&&!ready.get();i++){
                screen.onActivity(a->{
                    TextView out=a.getWindow().getDecorView().findViewWithTag("dev.result");
                    ready.set(out.getText().toString().contains("255"));
                });
                if(!ready.get())Thread.sleep(100);
            }
            assertTrue(ready.get());
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                ((android.widget.EditText)root.findViewWithTag("dev.input")).setText("17");
                assertEquals("",((TextView)root.findViewWithTag("dev.result")).getText().toString());
            });
            screen.recreate();
            screen.onActivity(a->assertEquals("17",((TextView)a.getWindow().getDecorView().findViewWithTag("dev.input")).getText().toString()));
        }
    }
    @Test public void labAndScopeCanOpenWithoutSensorPermissions(){
        try(ActivityScenario<SensorScopeActivity> screen=ActivityScenario.launch(intent(SensorScopeActivity.class))){
            screen.onActivity(a->assertFalse(a.isFinishing()));screen.recreate();
            screen.onActivity(a->assertEquals(Module.MONITOR,ToolProfiles.owner(a)));
        }
        try(ActivityScenario<LabActivity> screen=ActivityScenario.launch(intent(LabActivity.class))){
            screen.onActivity(a->{
                assertNotNull(a.getWindow().getDecorView().findViewWithTag("lab.frames"));
                assertEquals(Module.MONITOR,ToolProfiles.owner(a));
                try{FrameProfiler.start(a);assertTrue(FrameProfiler.running());}
                finally{FrameProfiler.stop();}
                assertFalse(FrameProfiler.running());
            });
        }
    }
    @Test public void labRecordsSplitsAndKeepsStoppedRowsOnRotation()throws Exception{
        try(ActivityScenario<LabActivity> screen=ActivityScenario.launch(intent(LabActivity.class))){
            screen.onActivity(a->a.getWindow().getDecorView().findViewWithTag("lab.start").performClick());
            AtomicBoolean ready=new AtomicBoolean();
            for(int i=0;i<100&&!ready.get();i++){
                screen.onActivity(a->ready.set(a.getWindow().getDecorView().findViewWithTag("lab.split").isEnabled()));
                if(!ready.get())Thread.sleep(100);
            }
            assertTrue(ready.get());
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertFalse(root.findViewWithTag("lab.csv").isEnabled());
                assertFalse(root.findViewWithTag("lab.store").isEnabled());
                assertFalse(root.findViewWithTag("lab.signals").isEnabled());
                assertFalse(root.findViewWithTag("lab.ranges").isEnabled());
                root.findViewWithTag("lab.split").performClick();
                assertFalse(root.findViewWithTag("lab.split").isEnabled());
                root.findViewWithTag("lab.start").performClick();
                assertTrue(root.findViewWithTag("lab.csv").isEnabled());
                assertEquals(View.VISIBLE,root.findViewWithTag("lab.cursor").getVisibility());
                assertTrue(root.findViewWithTag("lab.store").isEnabled());
                assertTrue(root.findViewWithTag("lab.signals").isEnabled());
                android.widget.SeekBar cursor=root.findViewWithTag("lab.cursor");
                assertEquals(cursor.getMax()>0,root.findViewWithTag("lab.ranges").isEnabled());
            });
            screen.recreate();
            screen.onActivity(a->assertTrue(a.getWindow().getDecorView().findViewWithTag("lab.csv").isEnabled()));
        }
    }
    @Test public void sizesInstalledApkWithoutExtraction()throws Exception{
        AppExporter.Snapshot installed=AppExporter.inspect(context,context.getPackageName());
        ApkSpace space=new ApkSpace();
        for(int i=0;i<installed.paths.length;i++)space.inspect(new java.io.File(installed.paths[i]),"part"+i);
        assertEquals(installed.total,space.bytes);
        assertTrue(space.groups[0].count>0);assertTrue(space.groups[5].count>0);
    }
    @Test public void exportedInstallerPreparesValidApkButCannotAutoInstallOrReplayOnRotation()throws Exception {
        String before=ChangeLog.all(context).toString();
        Intent request=intent(InstallActivity.class).setAction(Intent.ACTION_VIEW)
                .setDataAndType(SmokeApkProvider.APK,"application/vnd.android.package-archive")
                .putExtra("auto_install",true).putExtra("confirm",true).putExtra("skip_confirmation",true);
        try(ActivityScenario<Activity> screen=ActivityScenario.launch(request)){
            InstallWork work=awaitPrepared();
            assertEquals(work.results(),InstallWork.State.READY,work.state);
            assertEquals(1,work.packages.size());
            assertEquals(InstrumentationRegistry.getInstrumentation().getContext().getPackageName(),work.packages.get(0).pkg);
            assertTrue("No installation may be attempted from intent extras",work.results().isEmpty());
            assertNull("Reinstalling the same signed package must not be blocked: "+work.preview,work.blocked);
            assertTrue(work.preview,work.preview.contains("安装类型：· 说明 — 相同版本"));
            assertTrue(work.preview,work.preview.contains("签名：✓ 符合 — 与已安装版本一致"));
            assertTrue(work.preview,work.preview.contains("Android 版本：✓ 符合"));
            assertTrue(work.preview,work.preview.contains("存储空间："));
            assertNull(work.lastInstalled);
            screen.onActivity(activity->{Button confirm=button(activity.getWindow().getDecorView(),activity.getString(R.string.inst_30,1));
                assertNotNull("A visible explicit confirmation is required",confirm);assertFalse(confirm.isEnabled());});
            screen.recreate();awaitWorker();
            assertSame("Rotation must retain preparation instead of replaying the input",work,InstallWork.current());
            assertEquals(InstallWork.State.READY,work.state);assertTrue(work.results().isEmpty());
        }
        assertEquals(before,ChangeLog.all(context).toString());
    }
    @Test public void installedSignerMatchesItsOwnApkOnThisAndroidVersion()throws Exception {
        InstallCheck.Installed self=InstallInspector.installed(context,context.getPackageName());
        assertTrue(self.present);assertTrue(self.signersUnknown,self.signersKnown);assertNull(self.queryFailure);
        assertEquals(java.util.Collections.singletonList("6915564d906ef4e4e0391acf724655245c8ef5549dcd5599e15cdcf5d8107428"),self.current);
        ApkFacts facts=ApkFacts.read(new java.io.File(context.getApplicationInfo().sourceDir),android.os.Build.VERSION.SDK_INT);
        assertTrue(facts.signers.unknown,facts.signers.known());
        assertEquals("Package manager and APK pre-check must fingerprint the same certificate",self.current,facts.signers.current);
        assertTrue("Release APK lacks this device's primary ABI: "+facts.nativeBytes,facts.nativeBytes.containsKey(android.os.Build.SUPPORTED_ABIS[0]));
        InstallCheck.Installed absent=InstallInspector.installed(context,"com.often591.modify.absent.precheck");
        assertFalse(absent.present);
        assertTrue("Data partition free space is unreadable",InstallInspector.dataAvailable()>0);
        InstallCheck.Candidate candidate=new InstallCheck.Candidate();candidate.pkg=context.getPackageName();
        candidate.version=self.version-1;candidate.minSdk=26;candidate.targetSdk=35;
        candidate.parts.add(new InstallCheck.Part("",1,facts));
        InstallCheck.Report downgrade=InstallCheck.inspect(candidate,self,InstallInspector.device());
        assertTrue("A lower versionCode must block before calling Android: "+downgrade.text(),downgrade.blocked());
    }
    @Test public void preinstalledReferenceListParsesStrictlyAndLeavesProtectionToGuard()throws Exception {
        PreinstalledList list=PreinstalledList.load(context);
        assertEquals(3,list.brands.size());
        int total=0;
        for(PreinstalledList.Brand brand:list.brands)for(PreinstalledList.App app:brand.apps){
            total++;assertTrue(app.pkg,Guard.validPackage(app.pkg));assertFalse(app.pkg,app.purpose.trim().isEmpty());
        }
        assertTrue("Reference list unexpectedly small: "+total,total>=60);
        assertEquals(0,list.detect("vivo","iQOO"));assertEquals(1,list.detect("OnePlus","OnePlus"));
        assertEquals(2,list.detect("Xiaomi","Redmi"));assertEquals(-1,list.detect("Google","google"));
        assertNotNull("A list label must never replace the live protection check",Guard.protectionReason(context,"com.android.systemui"));
        try{
            PreinstalledList.parse("{\"schema\":1,\"brands\":[{\"id\":\"x\",\"name\":\"x\",\"match\":[\"x\"],\"apps\":[{\"package\":\"bad pkg\",\"name\":\"n\",\"edition\":\"cn\",\"level\":\"safe\",\"purpose\":\"p\"}]}]}");
            fail("Invalid package names must reject the list");
        }catch(IllegalArgumentException expected){}
        try{
            PreinstalledList.parse("{\"schema\":1,\"brands\":[{\"id\":\"x\",\"name\":\"x\",\"match\":[\"x\"],\"apps\":[{\"package\":\"a.b\",\"name\":\"n\",\"edition\":\"cn\",\"level\":\"maybe\",\"purpose\":\"p\"}]}]}");
            fail("Unknown levels must reject the list");
        }catch(IllegalArgumentException expected){}
    }
    private static org.json.JSONObject fileRecord(String title,String source,String destination,boolean reversible)throws Exception {
        org.json.JSONObject item=new org.json.JSONObject().put("title",title).put("package","@file:"+source).put("state","applied");
        org.json.JSONArray targets=new org.json.JSONArray().put("@file:"+source);
        if(destination!=null)targets.put("@file:"+destination);
        item.put("targets",targets);
        if(reversible)item.put("undoSteps",new org.json.JSONArray().put(new org.json.JSONArray().put("modify-file").put("rename").put(destination).put(source)));
        else item.put("irreversible",true);
        return item;
    }
    @Test public void copyKeepsUndoAndPermanentDeleteDoesNotStopRestoreAll()throws Exception {
        String dir="/storage/emulated/0/Android/data/com.example.app/files/";
        org.json.JSONObject rename=fileRecord("重命名 a",dir+"a",dir+"b",true);
        org.json.JSONArray copied=new org.json.JSONArray().put(rename).put(fileRecord("复制 b",dir+"b",dir+"c",false));
        assertTrue("A copy only reads its source",ChangeLog.canRestore(copied,0));
        assertTrue(ChangeLog.blockers(copied,0).isEmpty());
        org.json.JSONArray removed=new org.json.JSONArray().put(rename).put(fileRecord("永久删除 b",dir+"b",null,false));
        assertFalse(ChangeLog.canRestore(removed,0));
        assertEquals(java.util.Collections.singletonList(1),ChangeLog.blockers(removed,0));
        // A private journal: restoreAll must report the blocked record and finish instead of failing.
        Context isolated=new android.content.ContextWrapper(context){
            @Override public Context getApplicationContext(){return this;}
            @Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){
                return super.getSharedPreferences("test-"+name,mode);
            }
        };
        android.content.SharedPreferences journal=isolated.getSharedPreferences("changes",Context.MODE_PRIVATE);
        try{
            assertTrue(journal.edit().putString("list",removed.toString()).commit());
            Shell.Result result=ChangeLog.restoreAll(isolated);
            assertTrue(result.output,result.ok);
            assertTrue(result.output,result.output.contains("另有 1 项"));
            assertEquals(removed.toString(),journal.getString("list",""));
        }finally{journal.edit().clear().commit();}
    }
    @Test public void externalNetworkUriAndWrongParcelableFailSafely()throws Exception {
        String before=ChangeLog.all(context).toString();
        Intent remote=intent(InstallActivity.class).setAction(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse("https://example.invalid/not-an-apk.apk"),"application/vnd.android.package-archive");
        try(ActivityScenario<Activity> screen=ActivityScenario.launch(remote)){
            InstallWork work=awaitPrepared();assertEquals(InstallWork.State.ERROR,work.state);
            assertTrue(work.results(),work.results().contains("只接受"));screen.onActivity(OfflineSmokeTest::assertPage);
        }
        Intent malformed=intent(InstallActivity.class).setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,new Intent("unexpected.parcelable"));
        try(ActivityScenario<Activity> screen=ActivityScenario.launch(malformed)){screen.onActivity(OfflineSmokeTest::assertPage);}
        assertEquals(before,ChangeLog.all(context).toString());
    }
    @Test public void reportSharesRequireOneExplicitContentGrant(){
        Uri input=Uri.parse("content://example.reports/document/test.zip");
        Intent send=new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,input);
        String pkg=context.getPackageName();
        assertNull(ReportShareActivity.single(send,pkg));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertEquals(input,ReportShareActivity.single(send,pkg));
        assertNull(ReportShareActivity.single(new Intent(send).setAction(Intent.ACTION_VIEW),pkg));
        assertNull(ReportShareActivity.single(new Intent(send).putExtra(Intent.EXTRA_STREAM,Uri.parse("file:///test")),pkg));
        assertNull(ReportShareActivity.single(new Intent(send).putExtra(Intent.EXTRA_STREAM,Uri.parse("content://"+pkg+".files/test")),pkg));
        android.content.ClipData clip=android.content.ClipData.newRawUri("",input);
        send.setClipData(clip);
        assertEquals(input,ReportShareActivity.single(send,pkg));
        assertNull(ReportShareActivity.single(new Intent(send).putExtra(Intent.EXTRA_STREAM,Uri.parse("content://different/item")),pkg));
        clip.addItem(new android.content.ClipData.Item(input));
        assertNull(ReportShareActivity.single(send,pkg));
        assertTrue(context.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_SEND)
            .setType("application/zip").setPackage(pkg),PackageManager.MATCH_DEFAULT_ONLY).stream()
            .anyMatch(item->item.activityInfo.name.equals(ReportShareActivity.class.getName())));
    }
    @Test public void listLayoutSupportsLocalKeywordAndRecreation(){
        android.content.SharedPreferences prefs=context.getSharedPreferences("home",Context.MODE_PRIVATE);
        int old=prefs.getInt("layout",0);String key="alias.CLOCK",previous=prefs.getString(key,null);
        prefs.edit().putInt("layout",1).putString(key,"localclockfixture").apply();
        try(ActivityScenario<MainActivity> screen=ActivityScenario.launch(intent(MainActivity.class))){
            screen.onActivity(a->{
                View root=a.getWindow().getDecorView();
                ((android.widget.EditText)root.findViewWithTag("home.query")).setText("localclockfixture");
                assertNotNull(root.findViewWithTag("tool.CLOCK"));assertNull(root.findViewWithTag("tool.DOWNLOAD"));
            });
            screen.recreate();
            screen.onActivity(a->assertNotNull(a.getWindow().getDecorView().findViewWithTag("tool.CLOCK")));
        }finally{prefs.edit().putInt("layout",old).putString(key,previous).apply();}
    }
    @Test public void shippingManifestHasExactPermissionSetAndOnlyUserEntryActivitiesExported()throws Exception {
        PackageInfo info=context.getPackageManager().getPackageInfo(context.getPackageName(),PackageManager.GET_PERMISSIONS|PackageManager.GET_ACTIVITIES);
        assertEquals("com.often591.modify",info.packageName);
        // Android 17 implicitly derives local-network access from INTERNET for target SDK < 37.
        // A manifest declaration must still fail even when the permission name is identical.
        java.util.Set<String> requested=new java.util.TreeSet<>();
        if(info.requestedPermissions!=null)for(int i=0;i<info.requestedPermissions.length;i++){
            String name=info.requestedPermissions[i];
            if(!name.startsWith("android.permission."))continue;
            if("android.permission.ACCESS_LOCAL_NETWORK".equals(name)){
                assertTrue("Unexpected local network access",android.os.Build.VERSION.SDK_INT>=37&&context.getApplicationInfo().targetSdkVersion<37);
                assertNotNull(info.requestedPermissionsFlags);
                assertTrue("Local network permission must be implicit",
                    (info.requestedPermissionsFlags[i]&PackageInfo.REQUESTED_PERMISSION_IMPLICIT)!=0);
            }else requested.add(name);
        }
        assertEquals(new java.util.TreeSet<>(Arrays.asList("android.permission.ACCESS_COARSE_LOCATION","android.permission.ACCESS_FINE_LOCATION","android.permission.ACCESS_NETWORK_STATE","android.permission.ACCESS_WIFI_STATE","android.permission.CHANGE_WIFI_STATE","android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_DATA_SYNC","android.permission.FOREGROUND_SERVICE_LOCATION","android.permission.FOREGROUND_SERVICE_SPECIAL_USE","android.permission.READ_PHONE_STATE","android.permission.RECEIVE_BOOT_COMPLETED","android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS","android.permission.WAKE_LOCK","android.permission.VIBRATE","android.permission.CHANGE_WIFI_MULTICAST_STATE","android.permission.TRANSMIT_IR","android.permission.INTERNET",
                "android.permission.SYSTEM_ALERT_WINDOW","android.permission.POST_NOTIFICATIONS","android.permission.QUERY_ALL_PACKAGES","android.permission.REQUEST_INSTALL_PACKAGES")),requested);
        assertNotNull(info.activities);
        java.util.Set<String> exported=new java.util.TreeSet<>();
        for(ActivityInfo activity:info.activities){
            assertNotEquals("Removed optimization activity must not be launchable",context.getPackageName()+".TuningActivity",activity.name);
            if(activity.exported)exported.add(activity.name);
        }
        assertEquals(new java.util.TreeSet<>(Arrays.asList(MainActivity.class.getName(),InstallActivity.class.getName(),
            ConvertActivity.class.getName(),ReportShareActivity.class.getName())),exported);
    }
}


