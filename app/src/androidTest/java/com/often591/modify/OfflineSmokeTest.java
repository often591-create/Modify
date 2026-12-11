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
    @Test public void allModulesLaunchAndRecreateWithoutPrivilegeService()throws Exception {
        String before=ChangeLog.all(context).toString();
        assertBlockedConnectionKeepsMainResponsive();
        try(ActivityScenario<Activity> main=ActivityScenario.launch(intent(MainActivity.class))){
            main.onActivity(activity->{assertPage(activity);assertTrue(contents(activity.getWindow().getDecorView()).contains("Shizuku 未启动"));
                Button test=button(activity.getWindow().getDecorView(),"检测 Shizuku");assertNotNull(test);assertFalse(test.isEnabled());});
            main.recreate();main.onActivity(OfflineSmokeTest::assertPage);
        }
        for(Module module:Module.values()){
            try(ActivityScenario<Activity> screen=ActivityScenario.launch(intent(module.screen()).putExtra("module",module.name()))){
                awaitWorker();screen.onActivity(OfflineSmokeTest::assertPage);
                screen.recreate();awaitWorker();screen.onActivity(OfflineSmokeTest::assertPage);
            }
        }
        try(ActivityScenario<Activity> permissions=ActivityScenario.launch(intent(PermissionsActivity.class).putExtra("package",context.getPackageName()))){
            awaitWorker();permissions.onActivity(activity->{assertPage(activity);assertTrue(contents(activity.getWindow().getDecorView()).contains("Shizuku 未连接"));});
            permissions.recreate();awaitWorker();permissions.onActivity(OfflineSmokeTest::assertPage);
        }
        assertEquals("Opening pages must not mutate system state",before,ChangeLog.all(context).toString());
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
    @Test public void unavailablePrivilegeActionsStayDisabledAndExplained()throws Exception {
        try(ActivityScenario<Activity> tune=ActivityScenario.launch(intent(TuningActivity.class))){
            awaitWorker();tune.onActivity(activity->{
                View decor=activity.getWindow().getDecorView();assertTrue(contents(decor).contains("Shizuku 未启动"));
                for(String name:new String[]{"应用动画速度","预览分辨率","预览 DPI","应用刷新率上限"}){
                    Button action=button(decor,name);assertNotNull(name,action);assertFalse(name+" must be disabled",action.isEnabled());
                }
            });
        }
        try(ActivityScenario<Activity> files=ActivityScenario.launch(intent(FilesActivity.class))){
            files.onActivity(activity->{View decor=activity.getWindow().getDecorView();assertTrue(contents(decor).contains("Shizuku 未连接"));
                Button paste=button(decor,"粘贴");assertNotNull(paste);assertFalse(paste.isEnabled());});
        }
        try(ActivityScenario<Activity> install=ActivityScenario.launch(intent(InstallActivity.class))){
            install.onActivity(activity->{View decor=activity.getWindow().getDecorView();assertTrue(contents(decor).contains("Shizuku 未启动"));
                Button confirm=button(decor,"确认安装");assertNotNull(confirm);assertFalse(confirm.isEnabled());});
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
            assertNull(work.lastInstalled);
            screen.onActivity(activity->{Button confirm=button(activity.getWindow().getDecorView(),"确认安装这 1 个应用");
                assertNotNull("A visible explicit confirmation is required",confirm);assertFalse(confirm.isEnabled());});
            screen.recreate();awaitWorker();
            assertSame("Rotation must retain preparation instead of replaying the input",work,InstallWork.current());
            assertEquals(InstallWork.State.READY,work.state);assertTrue(work.results().isEmpty());
        }
        assertEquals(before,ChangeLog.all(context).toString());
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
    @Test public void shippingManifestHasNoNetworkAndOnlyUserEntryActivitiesExported()throws Exception {
        PackageInfo info=context.getPackageManager().getPackageInfo(context.getPackageName(),PackageManager.GET_PERMISSIONS|PackageManager.GET_ACTIVITIES);
        assertEquals("com.often591.modify",info.packageName);
        if(info.requestedPermissions!=null)assertFalse(Arrays.asList(info.requestedPermissions).contains("android.permission.INTERNET"));
        assertNotNull(info.activities);
        for(ActivityInfo activity:info.activities)if(activity.exported)
            assertTrue("Unexpected exported activity: "+activity.name,activity.name.equals(MainActivity.class.getName())||activity.name.equals(InstallActivity.class.getName()));
    }
}
