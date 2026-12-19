package com.often591.modify;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;
import rikka.shizuku.Shizuku;
import static org.junit.Assert.*;

/** Opt in with -e shizuku true on a disposable emulator with the official server running as shell. */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public final class ShizukuInstallTest {
    private static final String FIXTURE = "com.often591.modify.fixture";
    private Context app;
    private File directory;
    private ArchiveReader.InstallSet fixture;
    private ActivityScenario<MainActivity> foreground;
    private boolean enabled;
    private volatile boolean serverKilled;
    private volatile IBinder interruptedBinder;
    private volatile IBinder.DeathRecipient interruptedRecipient;
    private volatile CountDownLatch interruptedServiceDead;
    private volatile IBinder interruptedServerBinder;
    private volatile IBinder.DeathRecipient interruptedServerRecipient;
    private volatile CountDownLatch interruptedServerDead;
    private final AtomicInteger interruptedSession = new AtomicInteger(-1);

    @Before public void prepare() throws Exception {
        Assume.assumeTrue("Live Shizuku tests require explicit -e shizuku true",
                "true".equals(InstrumentationRegistry.getArguments().getString("shizuku")));
        enabled = true;
        app = InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        assertTrue("Only the primary Android user is supported", ChangeLog.primaryUser());
        // Instrumentation restarts the app after the server's initial Binder delivery.
        // A real foreground Activity lets the official BinderSender resend it.
        foreground = ActivityScenario.launch(MainActivity.class);
        if ("true".equals(InstrumentationRegistry.getArguments().getString("manualPrompt"))) {
            Thread.sleep(2200);
            foreground.onActivity(a->Shell.requestPermission(51));
        }
        awaitReady(); assertShellIdentity();
        directory = new File(app.getCacheDir().getCanonicalFile(), "shizuku-test-" + UUID.randomUUID());
        assertTrue(directory.mkdir()); File apk = new File(directory, "fixture.apk");
        try (InputStream input = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("modify-fixture.apk");
             FileOutputStream output = new FileOutputStream(apk)) {
            byte[] bytes = new byte[65536]; for (int n; (n = input.read(bytes)) != -1;) output.write(bytes, 0, n);
        }
        assertTrue("The fixture must span multiple transfer blocks", apk.length() > 2 * 65536);
        assertTrue(apk.getCanonicalPath().startsWith(app.getCacheDir().getCanonicalPath() + "/"));
        fixture = io(() -> {
            ArchiveReader.Device device = new ArchiveReader.Device(Build.VERSION.SDK_INT,
                    app.getResources().getDisplayMetrics().densityDpi, Build.SUPPORTED_ABIS,
                    new String[]{"en"}, Collections.emptySet());
            ArchiveReader.Progress progress = new ArchiveReader.Progress() {
                @Override public void update(long done, long total, String stage) {}
                @Override public boolean cancelled() { return false; }
            };
            List<ArchiveReader.InstallSet> sets = new ArchiveReader(directory, device, progress).read(Collections.singletonList(apk));
            assertEquals(1, sets.size()); return sets.get(0);
        });
        assertEquals(FIXTURE, fixture.pkg); assertEquals(1L, fixture.version); assertEquals(1, fixture.parts.size());
        assertTrue(fixture.obbs.isEmpty());
        removeFixture(); assertFalse(isInstalled());
    }

    @After public void cleanOnlyFixture() throws Exception {
        if (!enabled) return;
        try {
            if (app == null) return;
            if (serverKilled) {
                if (interruptedBinder != null) closeInterruptedOwnedService();
                restartIfNeeded();
                if (interruptedSession.get() >= 0 && installer().getSessionInfo(interruptedSession.get()) != null) {
                    // The normal Guard permits this fixed package scope only after it exists.
                    if (!isInstalled()) assertTrue("Could not restore fixture for bounded test cleanup", install(new Transfer()).ok);
                    abandonInterruptedSession();
                }
            }
            removeFixture(); assertFalse("Test fixture was left installed", isInstalled());
        } finally {
            try {
                unlinkInterruptedService();
                if (directory != null) {
                    File[] files = directory.listFiles(); if (files != null) for (File file : files) file.delete();
                    directory.delete();
                }
            } finally {
                ActivityScenario<MainActivity> closing = foreground; foreground = null;
                if (closing != null) closing.close();
            }
        }
    }

    @Test public void test00_surfaceLayerReadThroughShizuku() throws Exception {
        Shell.Result result=io(()->Shell.runNow("dumpsys","SurfaceFlinger","--list"));
        assertTrue("Layer list unavailable",result.ok&&!result.output.trim().isEmpty()&&!result.output.contains("Permission Denial"));
        assertNull(io(()->new GameFrames().read("com.often591.modify.absentfixture")));
        if(android.os.Build.VERSION.SDK_INT>=31){
            String pkg="com.often591.modify.test";
            if("true".equals(InstrumentationRegistry.getArguments().getString("gameOverlay"))){
                testMeterSession(pkg);
                return;
            }
            foreground.onActivity(a->a.startActivity(new Intent().setClassName(pkg,
                "com.often591.modify.FrameSourceActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            GameFrames reader=new GameFrames();
            GameFrames.Sample sample=null;
            try{
                for(int i=0;i<4&&sample==null;i++){
                    Thread.sleep(750);
                    sample=io(()->reader.readGame(pkg));
                }
                // Some virtual displays expose no per-layer timestamps. Preserve that result.
                android.os.Bundle resultData=new android.os.Bundle();
                if(sample!=null)assertTrue(sample.fps>0&&sample.p95>0&&sample.intervals>1);
                resultData.putString("shizukuMeter",sample==null?"unavailable":
                    sample.fps+","+sample.p95+","+sample.intervals+","+sample.slow);
                InstrumentationRegistry.getInstrumentation().sendStatus(2,resultData);
            }finally{
                InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(
                    android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
            }
        }
    }

    // Dedicated emulator only. Grant SYSTEM_ALERT_WINDOW before invoking this variant.
    private void testMeterSession(String pkg)throws Exception{
        assertTrue(android.provider.Settings.canDrawOverlays(app));
        android.content.SharedPreferences prefs=PulseBoard.prefs(app);
        boolean had=prefs.contains("pro"),before=prefs.getBoolean("pro",false);
        Intent service=new Intent(app,FloatingMonitor.class);
        try{
            foreground.onActivity(a->{
                prefs.edit().putBoolean("pro",true).apply();
                MeterSetup.target=pkg;MeterSetup.power=true;
                a.startForegroundService(service);
            });
            Thread.sleep(1200);
            foreground.onActivity(a->a.startActivity(new Intent().setClassName(pkg,
                "com.often591.modify.FrameSourceActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            Thread.sleep(7500);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                assertTrue(FloatingMonitor.running);
                int valid=0;
                for(double[] row:TraceReview.overlay.rows){
                    if(!Double.isFinite(row[18]))continue;
                    assertTrue(row[18]>0&&row[19]>0&&row[23]>=row[19]&&row[24]>=row[23]);
                    assertTrue(row[25]>=0&&row[25]<=100&&row[26]>0&&row[26]<=1);
                    assertTrue(row[13]>0&&Double.isNaN(row[4]));
                    android.os.Bundle metric=new android.os.Bundle();
                    metric.putString("gameOverlay",row[18]+","+row[19]+","+row[23]+","+row[24]+","+row[25]+","+row[26]+","+row[13]+","+row[27]);
                    InstrumentationRegistry.getInstrumentation().sendStatus(2,metric);
                    valid++;
                }
                assertTrue("Expected two or more valid windows, got "+valid,valid>=2);
            });
        }finally{
            app.stopService(service);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{MeterSetup.target="";MeterSetup.power=false;});
            if(had)prefs.edit().putBoolean("pro",before).apply();else prefs.edit().remove("pro").apply();
            InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        }
    }

    @Test public void test01_privateApkInstallsWithProgressAndVerifiedPackageVersion() throws Exception {
        Transfer progress = new Transfer(); Shell.Result result = install(progress);
        assertTrue(result.output, result.ok); progress.assertHealthy();
        assertTrue("No real APK bytes were reported", progress.maximum.get() > 0);
        assertEquals(fixture.bytes(), progress.maximum.get());
        assertInstalledFixture(); assertEquals("applied", lastFixtureRecord().getString("state"));
        assertGuardSeparatesOrdinaryAndCriticalApps();
    }

    @Test public void test02_cancellationAbandonsAnObservedSessionWithoutInstalling() throws Exception {
        Set<Integer> before = sessionIds();
        try (SessionProbe probe = new SessionProbe()) {
            Transfer progress = new Transfer();
            progress.firstChunk = () -> { probe.watch(observeNewSession(before)); progress.cancel.set(true); };
            Shell.Result result = install(progress);
            assertFalse("Cancellation falsely reported success: " + result.output, result.ok); progress.assertHealthy();
            assertTrue(progress.maximum.get() > 0 && progress.maximum.get() < fixture.bytes());
            assertTrue("No session was positively observed before cancelling", probe.watched.get() >= 0);
            assertTrue("Observed session did not finish", probe.finished.await(15, TimeUnit.SECONDS));
            assertEquals(Boolean.FALSE, probe.results.get(probe.watched.get()));
            awaitCondition("Cancelled session was not removed", () -> installer().getSessionInfo(probe.watched.get()) == null, 10);
            assertFalse(isInstalled()); assertEquals("uncertain", lastFixtureRecord().getString("state"));
        }
    }

    @Test public void test02a_sameLengthMutationDuringTransferNeverCommits() throws Exception {
        Set<Integer> before=sessionIds();
        try(SessionProbe probe=new SessionProbe()){
            Transfer progress=new Transfer();
            progress.firstChunk=()->{
                probe.watch(observeNewSession(before));
                File file=fixture.parts.get(0).file;
                try(java.io.RandomAccessFile mutable=new java.io.RandomAccessFile(file,"rw")){
                    long position=mutable.length()-1;mutable.seek(position);int value=mutable.read();
                    mutable.seek(position);mutable.write(value^1);mutable.getFD().sync();
                }
            };
            Shell.Result result=install(progress);progress.assertHealthy();
            assertFalse(result.output,result.ok);
            assertTrue("Digest mismatch was not reported: "+result.output,result.output.contains("SHA-256"));
            assertFalse("Changed bytes reached commit",progress.commitStage.get());
            assertTrue(probe.watched.get()>=0);
            assertTrue("Changed session was not abandoned",probe.finished.await(15,TimeUnit.SECONDS));
            assertEquals(Boolean.FALSE,probe.results.get(probe.watched.get()));
            awaitCondition("Changed session was not removed",()->installer().getSessionInfo(probe.watched.get())==null,10);
            assertFalse(isInstalled());
        }
    }

    // Transfer callbacks already occupy the production IO queue. Observe the fixture
    // independently so the callback never waits for work queued behind itself.
    private static void assertObbHidden(String parent, String name) throws Exception {
        String listing = shellCommand("ls -1a " + parent);
        java.util.List<String> names = java.util.Arrays.asList(listing.split("\\r?\\n"));
        assertTrue("Cannot inspect OBB directory: " + listing, names.contains(".."));
        assertFalse("Unverified OBB visible: " + listing, names.contains(name));
    }

    @Test public void test02b_obbChangedBytesAreRemovedAndValidBytesReadBackWithoutOverwrite() throws Exception {
        assertTrue("Fixture install failed",install(new Transfer()).ok);
        String name="main.1."+FIXTURE+".obb", parent=FilePolicy.OBB+"/"+FIXTURE;
        shellCommand("mkdir -p "+parent);
        File payload=new File(directory,"fixture.obb");
        byte[] original=new byte[3*65536];for(int i=0;i<original.length;i++)original[i]=(byte)(i%251);
        java.nio.file.Files.write(payload.toPath(),original);
        ArchiveReader.Progress review=new ArchiveReader.Progress(){
            public void update(long done,long total,String stage){}
            public boolean cancelled(){return false;}
        };
        ArchiveReader.Obb obb=io(()->new ArchiveReader.Obb(payload,name,review));
        try {
            Transfer changed=new Transfer();
            changed.firstChunk=()->{
                assertObbHidden(parent,name);
                try(java.io.RandomAccessFile f=new java.io.RandomAccessFile(payload,"rw")){
                    f.seek(f.length()-1);f.write(0);f.getFD().sync();
                }
            };
            Shell.Result invalid=io(()->Shell.importObbNow(obb,changed));changed.assertHealthy();
            assertFalse(invalid.output,invalid.ok);
            assertTrue(invalid.output,invalid.output.contains("SHA-256"));
            assertEquals("Corrupted incomplete OBB left behind",-1L,listedSize(parent,name));
            assertFalse(shellCommand("ls -a "+parent).contains(".modify-obb-"));
            java.nio.file.Files.write(payload.toPath(),original);
            Transfer stopped=new Transfer();stopped.firstChunk=()->stopped.cancel.set(true);
            Shell.Result cancelled=io(()->Shell.importObbNow(obb,stopped));stopped.assertHealthy();
            assertFalse(cancelled.output,cancelled.ok);
            assertEquals("Cancelled incomplete OBB left behind",-1L,listedSize(parent,name));
            assertFalse(shellCommand("ls -a "+parent).contains(".modify-obb-"));
            Transfer racing=new Transfer();
            racing.firstChunk=()->{
                assertObbHidden(parent,name);
                sized(obb.target,17);
            };
            Shell.Result collision=io(()->Shell.importObbNow(obb,racing));racing.assertHealthy();
            assertFalse("Racing destination was overwritten",collision.ok);
            assertEquals(17L,listedSize(parent,name));
            assertFalse(shellCommand("ls -a "+parent).contains(".modify-obb-"));
            shellCommand("rm -f "+obb.target);
            Transfer publishing=new Transfer();
            publishing.firstChunk=()->assertObbHidden(parent,name);
            Shell.Result valid=io(()->Shell.importObbNow(obb,publishing));publishing.assertHealthy();
            // API 26 sdcardfs rejects RENAME_NOREPLACE. Require a clean refusal,
            // then prove an existing destination survives an independent retry.
            if (Build.VERSION.SDK_INT == 26 && !valid.ok &&
                    valid.output.contains("不支持原子且不覆盖的重命名") && valid.output.contains("errno 22")) {
                assertTrue(valid.output,valid.output.contains("手动"));
                assertEquals(-1L,listedSize(parent,name));
                assertFalse(shellCommand("ls -a "+parent).contains(".modify-obb-"));
                sized(obb.target,23);
                String before = shellCommand("sha256sum "+obb.target).trim();
                assertTrue(before,before.matches("[0-9a-f]{64} +.+"));
                Shell.Result retry=io(()->Shell.importObbNow(obb,new Transfer()));
                assertFalse("Existing OBB accepted on unsupported volume",retry.ok);
                assertEquals(23L,listedSize(parent,name));
                assertEquals(before,shellCommand("sha256sum "+obb.target).trim());
                assertFalse(shellCommand("ls -a "+parent).contains(".modify-obb-"));
                return;
            }
            assertTrue(valid.output,valid.ok);
            assertEquals(original.length,listedSize(parent,name));
            assertFalse(shellCommand("ls -a "+parent).contains(".modify-obb-"));
            assertTrue(shellCommand("sha256sum "+obb.target).startsWith(obb.reviewed.sha256+" "));
            Shell.Result duplicate=io(()->Shell.importObbNow(obb,new Transfer()));
            assertFalse("Existing OBB was overwritten",duplicate.ok);
            assertTrue(shellCommand("sha256sum "+obb.target).startsWith(obb.reviewed.sha256+" "));
        } finally { shellCommand("rm -f "+obb.target); }
    }

    @Test public void test06_extendedArchiveInstallsWithOriginalPackageIdentity() throws Exception {
        File archive = new File(directory, "renamed.download");
        ExtendedArchiveTest.writeArchive(archive, me.zhanghai.android.libarchive.Archive.FILTER_NONE, true,
                "payload.download", java.nio.file.Files.readAllBytes(fixture.parts.get(0).file.toPath()));
        fixture = io(() -> {
            ArchiveReader.Device device = new ArchiveReader.Device(Build.VERSION.SDK_INT,
                    app.getResources().getDisplayMetrics().densityDpi, Build.SUPPORTED_ABIS,
                    new String[]{"en"}, Collections.emptySet());
            ArchiveReader.Progress progress = new ArchiveReader.Progress() {
                @Override public void update(long done, long total, String stage) {}
                @Override public boolean cancelled() { return false; }
            };
            try (RemoteArchiveDecoder decoder = new RemoteArchiveDecoder(app, progress)) {
                List<ArchiveReader.InstallSet> sets = new ArchiveReader(directory, device, progress,
                        decoder).read(Collections.singletonList(archive));
                assertEquals(1, sets.size());
                assertTrue(decoder.processId() > 0 && decoder.processId() != android.os.Process.myPid());
                return sets.get(0);
            }
        });
        assertEquals(FIXTURE, fixture.pkg);
        assertEquals(1L, fixture.version);
        Transfer progress = new Transfer();
        Shell.Result result = install(progress);
        assertTrue(result.output, result.ok);
        progress.assertHealthy();
        assertEquals(fixture.bytes(), progress.maximum.get());
        assertInstalledFixture();
        assertEquals("applied", lastFixtureRecord().getString("state"));
    }

    @Test public void test07_diagnosisSeesNewInstallThenSameVersionWithMatchingSigner() throws Exception {
        InstallCheck.Device device = InstallInspector.device();
        InstallCheck.Report before = io(() -> InstallCheck.inspect(InstallInspector.candidate(fixture, device.sdk),
                InstallInspector.installed(app, FIXTURE), device));
        assertTrue(before.text(), before.lines.get(0).text.startsWith("新安装"));
        assertFalse(before.text(), before.blocked());
        Shell.Result result = install(new Transfer());
        assertTrue(result.output, result.ok); assertInstalledFixture();
        InstallCheck.Report after = io(() -> InstallCheck.inspect(InstallInspector.candidate(fixture, device.sdk),
                InstallInspector.installed(app, FIXTURE), device));
        assertTrue(after.text(), after.lines.get(0).text.startsWith("相同版本"));
        assertEquals(after.text(), InstallCheck.Level.OK, after.lines.get(1).level);
        assertFalse(after.text(), after.blocked());
    }

    private interface Action { void start(Shell.Callback callback); }
    private static Shell.Result await(Action action) throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<Shell.Result> value = new AtomicReference<>();
        action.start(result -> { value.set(result); done.countDown(); });
        assertTrue("Journaled file operation did not return within 60 seconds", done.await(60, TimeUnit.SECONDS));
        return value.get();
    }
    /** Test setup through the instrumentation shell (UID 2000): a file of an exact size, no spaces in paths. */
    private static void sized(String path, int bytes) throws Exception {
        shellCommand("dd if=/dev/zero of=" + path + " bs=" + bytes + " count=1");
    }
    private static long listedSize(String directory, String name) throws Exception {
        Shell.Result listing = io(() -> Shell.fileListNow(directory));
        assertTrue(listing.output, listing.ok);
        JSONArray entries = new JSONObject(listing.output).getJSONArray("entries");
        for (int i = 0; i < entries.length(); i++)
            if (name.equals(entries.getJSONObject(i).getString("name"))) return entries.getJSONObject(i).getLong("size");
        return -1;
    }
    private static RecordDiff snapshot(String listing,String dir)throws Exception{
        JSONArray entries=new JSONObject(listing).getJSONArray("entries");
        java.util.List<FilesActivity.Entry> rows=new java.util.ArrayList<>();
        for(int i=0;i<entries.length();i++)rows.add(new FilesActivity.Entry(entries.getJSONObject(i),dir));
        return FilesActivity.metadata(rows);
    }
    private static RecycleBin.Item binItem(RecycleBin.Scan scan, String original) {
        for (RecycleBin.Item item : scan.items) if (original.equals(item.original)) return item;
        return null;
    }

    @Test public void test08_recycleBinRenamesRestoresWithoutOverwriteAndPurges() throws Exception {
        String owner = InstrumentationRegistry.getInstrumentation().getContext().getPackageName();
        String packageDir = FilePolicy.DATA + "/" + owner;
        String dir = packageDir + "/files/recycle-" + UUID.randomUUID();
        shellCommand("mkdir -p " + dir);
        String source = dir + "/note.txt"; sized(source, 5); String slot = null;
        try {
            assertEquals("Test file was not created through the shell", 5L, listedSize(dir, "note.txt"));
            Shell.Result listingBefore=io(()->Shell.fileListNow(dir));
            assertTrue(listingBefore.output,listingBefore.ok);
            RecordDiff before=snapshot(listingBefore.output,dir);
            assertTrue(before.rows.get("note.txt").contains("5 B"));
            Shell.Result moved = await(cb -> RecycleBin.moveIn(app, source, cb));
            Shell.Result listingAfter=io(()->Shell.fileListNow(dir));
            assertTrue(listingAfter.output,listingAfter.ok);
            RecordDiff afterMove=snapshot(listingAfter.output,dir);
            if(moved.ok){
                assertEquals(1,before.compare(afterMove,false).size());
                assertTrue(before.compare(afterMove,false).get(0).startsWith("− note.txt"));
            }else assertTrue(before.compare(afterMove,false).isEmpty());
            if (!moved.ok && moved.output.contains("不支持原子且不覆盖的重命名")) {
                // Kernels/filesystems without RENAME_NOREPLACE (e.g. sdcardfs on older Android):
                // the bin must fail closed, leave the file in place and leave no slot behind.
                assertEquals("A refused move changed the source", 5L, listedSize(dir, "note.txt"));
                assertTrue(moved.output, moved.unchanged);
                assertEquals("A refused move must not stay undoable", "unchanged", lastRecordState());
                assertNull("A refused move left a bin entry", binItem(io(() -> RecycleBin.scanNow(app)), source));
                RecycleBin.Scan scan = io(() -> RecycleBin.scanNow(app));
                for (RecycleBin.Item leftover : scan.items)
                    assertFalse("Empty slot left behind: " + leftover.slot, leftover.empty && leftover.slot.startsWith(packageDir + "/"));
                return;
            }
            assertTrue(moved.output, moved.ok);
            assertEquals("Recycled file is still in place", -1L, listedSize(dir, "note.txt"));
            RecycleBin.Item item = binItem(io(() -> RecycleBin.scanNow(app)), source);
            assertNotNull("Recycled file is missing from the bin", item); slot = item.slot;
            assertTrue(item.item, item.item.startsWith(packageDir + "/" + FilePolicy.RECYCLE + "/"));
            assertEquals(5L, item.size); assertTrue(item.deleted > 0);
            assertFalse("Bin items must not be deleted through the ordinary path",
                    io(() -> Shell.fileOperationNow("delete", item.item, "")).ok);
            assertFalse("Bin items must not be renamed through the ordinary path",
                    io(() -> Shell.fileOperationNow("rename", item.item, FilePolicy.parent(item.item) + "/other.txt")).ok);

            sized(source, 7);
            String keepBoth = io(() -> RecycleBin.freeNameNow(source));
            assertEquals(dir + "/note (2).txt", keepBoth);
            Shell.Result refused = await(cb -> RecycleBin.restore(app, item.item, source, cb));
            assertFalse("Restore overwrote an existing file: " + refused.output, refused.ok);
            assertTrue(refused.output, refused.output.contains("目标已存在"));
            assertTrue(refused.output, refused.unchanged);
            assertEquals("unchanged", lastRecordState());
            assertEquals(7L, listedSize(dir, "note.txt"));

            Shell.Result restored = await(cb -> RecycleBin.restore(app, item.item, keepBoth, cb));
            assertTrue(restored.output, restored.ok);
            assertEquals(7L, listedSize(dir, "note.txt")); assertEquals(5L, listedSize(dir, "note (2).txt"));
            JSONArray records = ChangeLog.all(app); int index = records.length() - 1;
            JSONObject last = records.getJSONObject(index);
            assertTrue(last.toString(), last.getString("title").startsWith("从回收桶还原"));
            assertEquals("applied", last.getString("state"));

            String expected = last.toString();
            Shell.Result undone = io(() -> ChangeLog.restoreOne(app, index, expected));
            assertTrue("Journal undo of a restore did not move it back: " + undone.output, undone.ok);
            assertEquals(-1L, listedSize(dir, "note (2).txt"));
            RecycleBin.Item again = binItem(io(() -> RecycleBin.scanNow(app)), source);
            assertNotNull("Undo did not return the file to its slot", again); assertEquals(item.item, again.item);

            Shell.Result purged = await(cb -> RecycleBin.purge(app, item.slot, "note.txt", cb));
            assertTrue(purged.output, purged.ok); slot = null;
            assertNull("Purged item is still listed", binItem(io(() -> RecycleBin.scanNow(app)), source));
            JSONArray after = ChangeLog.all(app);
            assertTrue(after.getJSONObject(after.length() - 1).optBoolean("irreversible"));

            Shell.Result blocked = await(cb -> RecycleBin.moveIn(app, FilePolicy.DATA + "/com.android.systemui/files/x.txt", cb));
            assertFalse("A protected package directory was modified", blocked.ok);
            assertTrue(blocked.output, blocked.output.contains("关键组件"));
        } finally {
            if (slot != null) { String leftover = slot; io(() -> Shell.fileOperationNow("purge", leftover, "")); }
            shellCommand("rm -rf " + dir);
        }
    }

    @Test public void test09_listDisableIsJournaledAndRestoresFromHistory() throws Exception {
        Shell.Result installed = install(new Transfer()); assertTrue(installed.output, installed.ok);
        PackageManager pm = app.getPackageManager();
        int before = pm.getApplicationEnabledSetting(FIXTURE);
        Shell.Result disabled = await(cb -> ChangeLog.apply(app, "停用 测试预装（" + FIXTURE + "）", FIXTURE,
                () -> AppOperations.plan(app, FIXTURE, AppOperations.Action.DISABLE), cb));
        assertTrue(disabled.output, disabled.ok);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, pm.getApplicationEnabledSetting(FIXTURE));
        JSONArray records = ChangeLog.all(app); int index = records.length() - 1;
        String expected = records.getJSONObject(index).toString();
        assertEquals("applied", records.getJSONObject(index).getString("state"));
        Shell.Result restored = io(() -> ChangeLog.restoreOne(app, index, expected));
        assertTrue("History restore did not undo the disable: " + restored.output, restored.ok);
        assertEquals(before, pm.getApplicationEnabledSetting(FIXTURE));
    }

    private String lastRecordState() throws Exception {
        JSONArray records = ChangeLog.all(app);
        return records.getJSONObject(records.length() - 1).getString("state");
    }

    @Test public void test10_refusedFileOperationsDoNotBlockRestoreAll() throws Exception {
        String owner = InstrumentationRegistry.getInstrumentation().getContext().getPackageName();
        String dir = FilePolicy.DATA + "/" + owner + "/files/refused-" + UUID.randomUUID();
        shellCommand("mkdir -p " + dir);
        String a = dir + "/a.txt", b = dir + "/b.txt";
        Context isolated = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("test10-" + name, mode);
            }
        };
        android.content.SharedPreferences journal = isolated.getSharedPreferences("changes", Context.MODE_PRIVATE);
        try {
            sized(a, 5); sized(b, 7);
            // The same journaled call the file manager makes for a rename onto an existing name.
            Shell.Result refused = await(cb -> ChangeLog.apply(app, "重命名 a.txt", "@file:" + a,
                    () -> new ChangeLog.Plan(() -> Shell.fileOperationNow("rename", a, b),
                            new String[]{"modify-file", "rename", b, a}).withTargets("@file:" + a, "@file:" + b), cb));
            assertFalse(refused.output, refused.ok);
            assertTrue(refused.output, refused.unchanged);
            assertEquals("unchanged", lastRecordState());
            assertFalse(ChangeLog.canRestore(ChangeLog.all(app), ChangeLog.all(app).length() - 1));
            assertEquals(5L, listedSize(dir, "a.txt")); assertEquals(7L, listedSize(dir, "b.txt"));

            // A trailing space survives the trimmed service reply.
            assertEquals(dir + "/free ", io(() -> RecycleBin.freeNameNow(dir + "/free ")));

            // What older versions left behind: an "uncertain" record for that refused rename,
            // newer than a real change which "restore all" must still reach.
            Shell.Result installed = install(new Transfer()); assertTrue(installed.output, installed.ok);
            shellCommand("pm disable-user --user 0 " + FIXTURE);
            PackageManager pm = app.getPackageManager();
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, pm.getApplicationEnabledSetting(FIXTURE));
            JSONArray old = new JSONArray()
                    .put(new JSONObject().put("id", "older").put("title", "停用 测试应用").put("package", FIXTURE)
                            .put("state", "applied").put("undoSteps", new JSONArray().put(new JSONArray()
                                    .put("pm").put("default-state").put("--user").put("0").put(FIXTURE))))
                    .put(new JSONObject().put("id", "stuck").put("title", "重命名 a.txt").put("package", "@file:" + a)
                            .put("state", "uncertain").put("undoSteps", new JSONArray().put(new JSONArray()
                                    .put("modify-file").put("rename").put(b).put(a))));
            assertTrue(journal.edit().putString("list", old.toString()).commit());
            Shell.Result all = io(() -> ChangeLog.restoreAll(isolated));
            assertTrue(all.output, all.ok);
            assertTrue(all.output, all.output.contains("已还原 1 项"));
            assertTrue(all.output, all.output.contains("1 项文件还原被拒绝"));
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, pm.getApplicationEnabledSetting(FIXTURE));
            assertEquals(5L, listedSize(dir, "a.txt")); assertEquals(7L, listedSize(dir, "b.txt"));
        } finally {
            journal.edit().clear().commit();
            shellCommand("rm -rf " + dir);
        }
    }

    @Test public void test11_backgroundRestrictionAppliesToNeverChangedAppAndRestores() throws Exception {
        if (Build.VERSION.SDK_INT < 28) return; // RUN_ANY_IN_BACKGROUND has no user-facing restriction before Android 9.
        Shell.Result installed = install(new Transfer()); assertTrue(installed.output, installed.ok);
        for (AppOperations.Action action : new AppOperations.Action[]{AppOperations.Action.RESTRICT, AppOperations.Action.UNRESTRICT}) {
            if(action==AppOperations.Action.UNRESTRICT)
                shellCommand("cmd appops set --user 0 "+FIXTURE+" "+BackgroundPolicy.OP+" ignore");
            AppOpPolicy.Observation before=io(()->AppOperations.readBackground(FIXTURE));
            String inverse=BackgroundPolicy.inverse(before);
            assertNotNull("Unrecognized original background policy",inverse);
            if(action==AppOperations.Action.UNRESTRICT)assertEquals("ignore",inverse);
            String desired=action==AppOperations.Action.RESTRICT?"ignore":"allow";
            assertTrue(BackgroundPolicy.canChange(before,desired));
            Shell.Result changed = await(cb -> ChangeLog.apply(app, "后台限制测试（" + FIXTURE + "）", FIXTURE,
                    () -> AppOperations.plan(app, FIXTURE, action), cb));
            assertTrue(action + ": " + changed.output, changed.ok);
            assertTrue(BackgroundPolicy.effective(io(()->AppOperations.readBackground(FIXTURE)),desired));
            JSONArray records = ChangeLog.all(app); int index = records.length() - 1;
            JSONObject record=records.getJSONObject(index);
            assertEquals(inverse,record.getJSONArray("undoSteps").getJSONArray(0).getString(7));
            Shell.Result restored = io(() -> ChangeLog.restoreOne(app, index, record.toString()));
            assertTrue(action + " undo: " + restored.output, restored.ok);
            assertTrue("Exact original package policy must be restored",
                    BackgroundPolicy.exact(io(()->AppOperations.readBackground(FIXTURE)),inverse));
        }
    }

    @Test public void test12_uninstalledAppDoesNotStopRestoreAll() throws Exception {
        Context isolated = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("test12-" + name, mode);
            }
        };
        android.content.SharedPreferences journal = isolated.getSharedPreferences("changes", Context.MODE_PRIVATE);
        try {
            Shell.Result installed = install(new Transfer()); assertTrue(installed.output, installed.ok);
            shellCommand("pm disable-user --user 0 " + FIXTURE);
            String gone = "com.often591.modify.absent";
            JSONArray records = new JSONArray();
            for (String pkg : new String[]{FIXTURE, gone})
                records.put(new JSONObject().put("id", pkg).put("title", "停用 " + pkg).put("package", pkg)
                        .put("state", "applied").put("undoSteps", new JSONArray().put(new JSONArray()
                                .put("pm").put("default-state").put("--user").put("0").put(pkg))));
            assertTrue(journal.edit().putString("list", records.toString()).commit());
            Shell.Result all = io(() -> ChangeLog.restoreAll(isolated));
            assertTrue(all.output, all.ok);
            assertTrue(all.output, all.output.contains("已还原 1 项"));
            assertTrue(all.output, all.output.contains("1 项无法执行还原"));
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    app.getPackageManager().getApplicationEnabledSetting(FIXTURE));
        } finally {
            journal.edit().clear().commit();
        }
    }

    private void undoAccessChange(AccessPolicy.Row target) throws Exception {
        JSONArray records=ChangeLog.all(app);
        int index=records.length()-1;
        JSONObject row=records.getJSONObject(index);
        assertEquals(target.uid,row.getInt("accessUid"));
        assertEquals(target.first,row.getLong("accessInstalled"));
        String expected=row.toString();
        Shell.Result undone=io(()->ChangeLog.restoreOne(app,index,expected));
        assertTrue(undone.output,undone.ok);
    }

    @Test public void test13_mediaPolicyAndUndoAreReadBackFromAndroid() throws Exception {
        if(Build.VERSION.SDK_INT<28)return;
        Shell.Result installed=install(new Transfer());assertTrue(installed.output,installed.ok);
        assertInstalledFixture();
        AccessPolicy.Row target=io(()->AccessStore.read(app,FIXTURE));
        Object session=Shell.connectionIdentity();
        AppOpPolicy.Observation mode=io(()->PermissionControl.readObservation(FIXTURE,"PLAY_AUDIO"));
        assertTrue(mode.canRestrict());
        Shell.Result action=await(cb->PermissionControl.restrict(app,target,"PLAY_AUDIO",mode,session,cb));
        assertTrue(action.output,action.ok);
        assertEquals("ignore",io(()->PermissionControl.readOp(FIXTURE,"PLAY_AUDIO")));
        undoAccessChange(target);
        assertTrue(io(()->PermissionControl.readObservation(FIXTURE,"PLAY_AUDIO")).confirms(mode.inverse()));
    }

    @Test public void test13aa_appPlanRejectsStaleReviewAndWriteAheadPreflight() throws Exception {
        Shell.Result installed=install(new Transfer());assertTrue(installed.output,installed.ok);
        assertInstalledFixture();
        AppTargetSnapshot old=io(()->AppTargetSnapshot.read(app,FIXTURE));
        shellCommand("pm disable-user --user 0 "+FIXTURE);
        Shell.Result blocked=await(cb->ChangeLog.apply(app,"stale review test",FIXTURE,
                ()->AppOperations.plan(app,FIXTURE,AppOperations.Action.ENABLE,old),cb));
        assertFalse(blocked.ok);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                app.getPackageManager().getApplicationEnabledSetting(FIXTURE));
        AtomicBoolean executed=new AtomicBoolean(false);
        Shell.Result preflight=await(cb->ChangeLog.apply(app,"preflight test",FIXTURE,
                ()->new ChangeLog.Plan(()->{executed.set(true);return new Shell.Result(true,"unexpected");},null)
                        .before(()->Shell.refused("test stale identity")),cb));
        assertFalse(preflight.ok);assertFalse(executed.get());
        JSONArray records=ChangeLog.all(app);
        assertEquals("unchanged",records.getJSONObject(records.length()-1).getString("state"));
        shellCommand("pm enable --user 0 "+FIXTURE);
    }

    @Test public void test13a_memorySampleUsesExactPackageAndSession() throws Exception {
        AccessPolicy.Row owner=io(()->AccessStore.read(app,app.getPackageName()));
        awaitReady();assertShellIdentity();
        AppMemoryPolicy.Sample sample=io(()->{
            Object session=Shell.connectionIdentity();assertNotNull("No active UserService",session);
            try{return AppDiagnostics.readMemory(app,owner,session);}
            catch(Exception error){Shell.Result raw=Shell.runNow("dumpsys","meminfo",owner.pkg);
                throw new IllegalStateException(error.getMessage()+"; raw fixture meminfo: "+raw.output.substring(0,Math.min(raw.output.length(),3500)),error);}
        });
        assertFalse(sample.noProcess);assertTrue(sample.totalKib>0);
        for(AppMemoryPolicy.Process item:sample.processes)
            assertTrue(item.name.equals(owner.pkg)||item.name.startsWith(owner.pkg+":"));
        try{io(()->AppDiagnostics.readMemory(app,owner,new Object()));fail("stale connection accepted");}
        catch(AssertionError expected){assertTrue(expected.getCause() instanceof IllegalStateException);}
    }

    @Test public void test13aa_liveMemoryStopsAndDiscardsInFlightSample() throws Exception {
        Intent intent=new Intent(app,AppDiagnosticsActivity.class).putExtra("package",app.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<AppDiagnosticsActivity> scenario=ActivityScenario.launch(intent)){
            AtomicBoolean ready=new AtomicBoolean();
            awaitCondition("Live memory start never became available",()->{
                scenario.onActivity(a->{android.widget.Button b=a.getWindow().getDecorView().findViewWithTag("appdiag.live");ready.set(b!=null&&b.isEnabled());});
                return ready.get();
            },30);
            scenario.onActivity(a->{
                android.widget.Button b=a.getWindow().getDecorView().findViewWithTag("appdiag.live");
                b.performClick();assertEquals(a.getString(R.string.appdiag_live_stop),b.getText().toString());
                b.performClick();assertEquals(a.getString(R.string.appdiag_live_start),b.getText().toString());
            });
            awaitCondition("Stopped read did not finish",()->{
                scenario.onActivity(a->{android.widget.Button b=a.getWindow().getDecorView().findViewWithTag("appdiag.live");ready.set(b.isEnabled());});
                return ready.get();
            },40);
            scenario.onActivity(a->{android.widget.TextView t=a.getWindow().getDecorView().findViewWithTag("appdiag.pss");
                assertTrue(t.getText().toString().contains(a.getString(R.string.appdiag_live_stopped)));});
        }
    }

    @Test public void test13ab_backgroundDefaultAndStaleUndo() throws Exception {
        if(Build.VERSION.SDK_INT<28)return;
        Shell.Result installed=install(new Transfer());assertTrue(installed.output,installed.ok);
        assertInstalledFixture();
        AccessPolicy.Row target=io(()->AccessStore.read(app,FIXTURE));
        shellCommand("cmd appops set --user 0 "+FIXTURE+" "+BackgroundPolicy.OP+" default");
        AppOpPolicy.Observation prior=io(()->AppOperations.readBackground(FIXTURE));
        assertEquals("default",BackgroundPolicy.inverse(prior));
        assertTrue(BackgroundPolicy.canChange(prior,"ignore"));
        Shell.Result restricted=await(cb->ChangeLog.apply(app,"test background restrict",FIXTURE,
                ()->AppOperations.plan(app,FIXTURE,AppOperations.Action.RESTRICT),cb));
        assertTrue(restricted.output,restricted.ok);
        assertTrue(BackgroundPolicy.effective(io(()->AppOperations.readBackground(FIXTURE)),"ignore"));
        JSONObject record=lastFixtureRecord();
        assertEquals("ignore",record.getString("backgroundExpected"));
        assertEquals("default",record.getJSONArray("undoSteps").getJSONArray(0).getString(7));
        undoAccessChange(target);
        assertTrue(BackgroundPolicy.exact(io(()->AppOperations.readBackground(FIXTURE)),"default"));
        Shell.Result next=await(cb->ChangeLog.apply(app,"test background restrict again",FIXTURE,
                ()->AppOperations.plan(app,FIXTURE,AppOperations.Action.RESTRICT),cb));
        assertTrue(next.output,next.ok);
        shellCommand("cmd appops set --user 0 "+FIXTURE+" "+BackgroundPolicy.OP+" deny");
        JSONArray records=ChangeLog.all(app);int index=records.length()-1;String expected=records.getJSONObject(index).toString();
        Shell.Result stale=io(()->ChangeLog.restoreOne(app,index,expected));
        assertFalse(stale.ok);
        assertTrue(BackgroundPolicy.exact(io(()->AppOperations.readBackground(FIXTURE)),"deny"));
    }

    @Test public void test13ac_systemIdentityDoesNotAcceptOrdinaryFixture() throws Exception {
        Shell.Result installed=install(new Transfer());assertTrue(installed.output,installed.ok);
        assertInstalledFixture();
        try{io(()->SystemAppIdentity.read(app,FIXTURE));fail("Ordinary APK accepted as system APK");}
        catch(AssertionError expected){assertTrue(expected.getCause() instanceof IllegalStateException);}
        // Read the real platform package only. Never mutate a critical system package.
        SystemUndoPolicy.State system=io(()->SystemAppIdentity.read(app,"android"));
        assertTrue(SystemUndoPolicy.validIdentity(system.identity));assertTrue(system.installed);
        assertTrue(system.same(io(()->SystemAppIdentity.read(app,"android"))));
        assertTrue(Guard.isProtected(app,"android"));
        Context isolated=new ContextWrapper(app){
            @Override public Context getApplicationContext(){return this;}
            @Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){
                return super.getSharedPreferences("test-system-identity-"+name,mode);
            }
        };
        android.content.SharedPreferences journal=isolated.getSharedPreferences("changes",Context.MODE_PRIVATE);
        try{
            JSONObject forged=new JSONObject().put("id","forged").put("title","system undo").put("state","applied")
                    .put("package",FIXTURE).put("systemIdentity",system.identity).put("systemOriginalInstalled",false)
                    .put("systemOriginalEnabled",-1).put("systemAppliedEnabled",0)
                    .put("undoSteps",new JSONArray().put(new JSONArray().put("pm").put("uninstall").put("-k").put("--user").put("0").put(FIXTURE)));
            assertTrue(journal.edit().putString("list",new JSONArray().put(forged).toString()).commit());
            Shell.Result refused=io(()->ChangeLog.restoreOne(isolated,0,forged.toString()));
            assertFalse(refused.ok);assertInstalledFixture();
        }finally{journal.edit().clear().commit();}
    }

    @Test public void test13b_appOpsScopeAndExactDefaultUndo() throws Exception {
        if(Build.VERSION.SDK_INT<28)return;
        Shell.Result installed=install(new Transfer());assertTrue(installed.output,installed.ok);
        assertInstalledFixture();
        AccessPolicy.Row target=io(()->AccessStore.read(app,FIXTURE));
        Object session=Shell.connectionIdentity();
        final String op="WAKE_LOCK";
        // "default" is a mode, not proof of effective allow. Never force a restriction
        // based on that response. Give the disposable fixture an explicit allow before testing.
        shellCommand("cmd appops set --user 0 "+FIXTURE+" "+op+" default");
        AppOpPolicy.Observation defaultState=io(()->PermissionControl.readObservation(FIXTURE,op));
        if(!defaultState.canRestrict()){
            Shell.Result blocked=await(cb->PermissionControl.restrict(app,target,op,defaultState,session,cb));
            assertFalse(blocked.ok);
        }
        shellCommand("cmd appops set --user 0 "+FIXTURE+" "+op+" allow");
        AppOpPolicy.Observation prior=io(()->PermissionControl.readObservation(FIXTURE,op));
        Shell.Result raw=io(()->Shell.runNow("cmd","appops","get","--user","0",FIXTURE,op));
        assertTrue(raw.output,prior.canRestrict());
        AppOpPolicy.Inventory audit=io(()->PermissionControl.audit(app,target,session));
        assertNotNull(audit);
        Shell.Result stale=await(cb->PermissionControl.restrict(app,target,op,prior,new Object(),cb));
        assertFalse(stale.ok);
        assertTrue(prior.same(io(()->PermissionControl.readObservation(FIXTURE,op))));
        Shell.Result applied=await(cb->PermissionControl.restrict(app,target,op,prior,session,cb));
        assertTrue(applied.output,applied.ok);
        assertTrue(io(()->PermissionControl.readObservation(FIXTURE,op)).confirms("ignore"));
        undoAccessChange(target);
        assertTrue(io(()->PermissionControl.readObservation(FIXTURE,op)).confirms(prior.inverse()));
    }

    @Test public void test14_withdrawCameraAndUndoOnCodeFreeFixture() throws Exception {
        if(Build.VERSION.SDK_INT<33)return;
        Shell.Result installed=install(new Transfer());assertTrue(installed.output,installed.ok);
        assertInstalledFixture();
        String name="android.permission.CAMERA";
        shellCommand("pm grant --user 0 "+FIXTURE+" "+name);
        shellCommand("pm set-permission-flags --user 0 "+FIXTURE+" "+name+" user-set");
        AccessPolicy.Row target=io(()->AccessStore.read(app,FIXTURE));
        assertTrue(target.granted(AccessPolicy.index(name)));
        int previous=ChangeLog.all(app).length();
        Shell.Result refused=await(cb->PermissionControl.change(app,target,name,true,true,new Object(),cb));
        assertFalse(refused.ok);
        assertEquals(previous,ChangeLog.all(app).length());
        assertEquals(PackageManager.PERMISSION_GRANTED,app.getPackageManager().checkPermission(name,FIXTURE));
        Object session=Shell.connectionIdentity();
        AccessPolicy.Row stale=new AccessPolicy.Row(target.pkg,target.label,target.uid,target.target,target.system,
                target.first+1,target.updated,target.declared,target.known,target.granted);
        Shell.Result differentInstall=await(cb->PermissionControl.change(app,stale,name,true,true,session,cb));
        assertFalse(differentInstall.ok);
        assertEquals(previous,ChangeLog.all(app).length());
        assertEquals(PackageManager.PERMISSION_GRANTED,app.getPackageManager().checkPermission(name,FIXTURE));
        Shell.Result result=await(cb->PermissionControl.change(app,target,name,true,true,session,cb));
        assertTrue(result.output,result.ok);
        assertEquals(PackageManager.PERMISSION_DENIED,app.getPackageManager().checkPermission(name,FIXTURE));
        undoAccessChange(target);
        assertEquals(PackageManager.PERMISSION_GRANTED,app.getPackageManager().checkPermission(name,FIXTURE));
    }

    @Test public void test15_specialAccessQueriesAreReadOnly() throws Exception {
        AccessPolicy.Row self=io(()->AccessStore.read(app,app.getPackageName()));
        int count=ChangeLog.all(app).length();
        Object session=Shell.connectionIdentity();
        assertNotNull(session);
        AccessPolicy.Mode state=io(()->SpecialAccess.read(app,session,SpecialPolicy.INSTALL,self));
        Shell.Result raw=io(()->Shell.runNow("cmd","appops","get","--user","0",self.pkg,SpecialPolicy.INSTALL.op));
        assertEquals(raw.ok?SpecialPolicy.INSTALL.parse(raw.output):AccessPolicy.Mode.UNKNOWN,state);
        assertEquals(AccessPolicy.Mode.UNKNOWN,io(()->SpecialAccess.read(app,new Object(),SpecialPolicy.INSTALL,self)));
        assertEquals(AccessPolicy.Mode.UNKNOWN,io(()->SpecialAccess.read(app,session,SpecialPolicy.STORAGE,self)));
        assertEquals(count,ChangeLog.all(app).length());
    }

    @Test public void test03_failedPackageCommandNeverReportsSuccess() throws Exception {
        assertFalse(isInstalled());
        Shell.Result result = io(() -> Shell.runNow("/system/bin/pm", "path", FIXTURE));
        assertFalse("pm path for an absent fixture falsely succeeded: " + result.output, result.ok);
        assertFalse(isInstalled());
    }

    @Test public void test04_midTransferServerDeathFailsThenReconnectsAndInstalls() throws Exception {
        assertServerIdentityChecks();
        Set<Integer> before = sessionIds(); Transfer interrupted = new Transfer();
        interrupted.firstChunk = () -> {
            interruptedSession.set(observeNewSession(before));
            killExactShellServer();
            awaitProducerCleanup();
        };
        Shell.Result result = install(interrupted);
        assertFalse("A dead server falsely reported install success: " + result.output, result.ok);
        assertTrue("The first-chunk interruption did not finish after production returned",
                interrupted.injectionDone.await(5, TimeUnit.SECONDS));
        interrupted.assertHealthy();
        assertFalse("A server death must not be simulated as user cancellation", interrupted.cancel.get());
        try {
            assertNotNull("No real UserService death observer was registered", interruptedServiceDead);
            assertTrue("The real UserService did not die with its server", interruptedServiceDead.await(10, TimeUnit.SECONDS));
        } finally { unlinkInterruptedService(); }
        assertTrue("The server must die while APK transfer is partial: " + interrupted.maximum.get() + "/" + fixture.bytes(),
                interrupted.maximum.get() > 0 && interrupted.maximum.get() < fixture.bytes());
        assertFalse(isInstalled()); assertEquals("uncertain", lastFixtureRecord().getString("state"));
        awaitCondition("Killed Shizuku server is still reachable", () -> !Shell.running(), 10);
        restartIfNeeded();
        Transfer retry = new Transfer(); Shell.Result recovered = install(retry);
        assertTrue("Installation after reconnect failed: " + recovered.output, recovered.ok);
        retry.assertHealthy(); assertTrue(retry.maximum.get() > 0); assertInstalledFixture();
        assertEquals("applied", lastFixtureRecord().getString("state"));
        // Hard process death is not claimed to abandon the session automatically.
        abandonInterruptedSession();
    }

    @Test public void test05_monitorUpdatesAllTopicsThenRecoversFromRealServerDeath() throws Exception {
        String before=ChangeLog.all(app).toString();
        Intent intent=new Intent(app,MonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try(ActivityScenario<MonitorActivity> screen=ActivityScenario.launch(intent)){
            MonitorUiTestSupport.awaitAutomaticUpdates(screen,2,true,30);
            assertTrue("Shizuku disappeared while monitoring",Shell.ready());
            screen.onActivity(MonitorUiTestSupport::assertOrdinaryMetrics);
            Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            assertNotNull("Could not capture the actual monitoring page",image);
            File screenshots=app.getExternalFilesDir(null);
            assertNotNull("Emulator app-specific screenshot directory is unavailable",screenshots);
            try(OutputStream output=new FileOutputStream(new File(screenshots,"monitor.png"))){
                assertTrue("Could not encode monitor screenshot",image.compress(Bitmap.CompressFormat.PNG,100,output));
            }finally{image.recycle();}

            Object oldIdentity=Shell.connectionIdentity();assertNotNull(oldIdentity);
            killExactShellServer();
            assertSame("Interrupted handle is not the observed monitoring service",((IShellService)oldIdentity).asBinder(),interruptedBinder);
            assertNotNull(interruptedServerDead);
            assertTrue("The verified Shizuku server Binder did not die",interruptedServerDead.await(10,TimeUnit.SECONDS));
            assertFalse("The killed server Binder is still alive",interruptedServerBinder.isBinderAlive());
            awaitCondition("Killed monitoring server is still reachable",()->!Shell.running(),10);
            assertFalse("An orphan UserService must not keep privilege ready",Shell.ready());
            assertNull("A dead server must invalidate monitor identity",Shell.connectionIdentity());
            Shell.Result refused=io(()->Shell.runNow("/system/bin/id","-u"));
            assertFalse("Production executed through a handle whose server died: "+refused.output,refused.ok);
            assertTrue("Missing authorization was not explained: "+refused.output,refused.output.contains("Shizuku"));
            MonitorUiTestSupport.awaitAutomaticUpdates(screen,2,false,18);
            screen.onActivity(activity->{
                for(MonitorLoop.Topic topic:MonitorLoop.Topic.values())if(topic!=MonitorLoop.Topic.DEVICE&&topic!=MonitorLoop.Topic.NETWORK)
                    assertTrue("Old privileged data was not replaced by a disconnect reason for "+topic,
                            MonitorUiTestSupport.text(activity,topic,"body").contains("Shizuku"));
                String network=MonitorUiTestSupport.text(activity,MonitorLoop.Topic.NETWORK,"body");
                assertFalse("Old privileged network counters were retained",network.contains("/proc/net/dev"));
                if(android.net.TrafficStats.getTotalRxBytes()>=0&&android.net.TrafficStats.getTotalTxBytes()>=0)
                    assertTrue("Public counter fallback missing: "+network,network.contains("TrafficStats"));
            });
            // Shizuku 13.6's child may outlive its server: run 25 logged the
            // child's parent-Binder death recipient being released by GC before
            // this interruption. Test Modify's fail-closed behavior above first,
            // then clean only the exact service captured before the server died.
            closeInterruptedOwnedService();
            unlinkInterruptedService();restartIfNeeded();
            assertNotSame("Reconnect reused the interrupted service identity",oldIdentity,Shell.connectionIdentity());
            MonitorUiTestSupport.awaitAutomaticUpdates(screen,2,true,30);
            assertTrue("Monitoring did not retain the reconnected service",Shell.ready());
        }
        assertEquals("Live monitoring must remain read-only",before,ChangeLog.all(app).toString());
    }

    private interface Checked { void run() throws Exception; }
    private static final class Transfer implements Shell.TransferProgress {
        final AtomicBoolean cancel = new AtomicBoolean(), started = new AtomicBoolean(),commitStage=new AtomicBoolean();
        final AtomicLong maximum = new AtomicLong();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch injectionDone = new CountDownLatch(1);
        Checked firstChunk;
        @Override public void update(long done, long total, String stage) {
            if(stage.contains("提交"))commitStage.set(true);
            maximum.set(Math.max(maximum.get(), done));
            if (done > 0 && started.compareAndSet(false, true) && firstChunk != null) {
                try {
                    if (done >= total) throw new AssertionError("Fixture did not allow an in-flight interruption");
                    firstChunk.run();
                } catch (Throwable e) { failure.set(e); cancel.set(true); }
                finally { injectionDone.countDown(); }
            }
        }
        @Override public boolean cancelled() { return cancel.get(); }
        void assertHealthy() { if (failure.get() != null) throw new AssertionError("Transfer observation failed", failure.get()); }
    }
    private final class SessionProbe extends PackageInstaller.SessionCallback implements AutoCloseable {
        final AtomicInteger watched = new AtomicInteger(-1);
        final Map<Integer, Boolean> results = new ConcurrentHashMap<>();
        final CountDownLatch finished = new CountDownLatch(1);
        SessionProbe() { installer().registerSessionCallback(this, new Handler(Looper.getMainLooper())); }
        void watch(int id) { watched.set(id); if (results.containsKey(id)) finished.countDown(); }
        @Override public void onCreated(int id) {}
        @Override public void onBadgingChanged(int id) {}
        @Override public void onActiveChanged(int id, boolean active) {}
        @Override public void onProgressChanged(int id, float progress) {}
        @Override public void onFinished(int id, boolean success) {
            results.put(id, success); if (id == watched.get()) finished.countDown();
        }
        @Override public void close() { installer().unregisterSessionCallback(this); }
    }
    private PackageInstaller installer() { return app.getPackageManager().getPackageInstaller(); }
    private Set<Integer> sessionIds() {
        Set<Integer> ids = new HashSet<>();
        for (PackageInstaller.SessionInfo info : installer().getAllSessions()) ids.add(info.getSessionId());
        return ids;
    }
    private int observeNewSession(Set<Integer> baseline) {
        Set<Integer> created = sessionIds(); created.removeAll(baseline);
        if (created.size() != 1) throw new AssertionError("Expected one positively visible new session; found " + created);
        int id = created.iterator().next(); PackageInstaller.SessionInfo info = installer().getSessionInfo(id);
        if (info == null || (info.getAppPackageName() != null && !FIXTURE.equals(info.getAppPackageName())))
            throw new AssertionError("New session identity is not the test fixture");
        return id;
    }
    private Shell.Result install(Transfer progress) throws Exception {
        assertEquals(FIXTURE, fixture.pkg);
        CountDownLatch done = new CountDownLatch(1); AtomicReference<Shell.Result> value = new AtomicReference<>();
        ChangeLog.apply(app, fixture, progress, result -> { value.set(result); done.countDown(); });
        assertTrue("Production install did not return within 120 seconds", done.await(120, TimeUnit.SECONDS));
        assertNotNull(value.get()); return value.get();
    }
    private void removeFixture() throws Exception {
        if (!isInstalled()) return;
        assertTrue("Shizuku is required to clean only the fixture", Shell.ready());
        Shell.Result result = mutate("测试清理 " + FIXTURE, new String[]{"pm", "uninstall", "--user", "0", FIXTURE});
        assertTrue("Fixture cleanup failed: " + result.output, result.ok);
    }
    private void abandonInterruptedSession() throws Exception {
        int id = interruptedSession.get(); if (id < 0) return;
        PackageInstaller.SessionInfo info = installer().getSessionInfo(id); if (info == null) return;
        assertTrue("Refusing cleanup of a different package's session", info.getAppPackageName() == null || FIXTURE.equals(info.getAppPackageName()));
        assertTrue("Fixture must exist for the guarded cleanup scope", isInstalled());
        Shell.Result result = mutate("测试清理中断安装会话 " + FIXTURE + " #" + id,
                new String[]{"pm", "install-abandon", String.valueOf(id)});
        awaitCondition("Test session cleanup failed: " + result.output, () -> installer().getSessionInfo(id) == null, 10);
    }
    private Shell.Result mutate(String title, String[] command) throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<Shell.Result> value = new AtomicReference<>();
        ChangeLog.apply(app, title, FIXTURE, () -> new ChangeLog.Plan(command, null), result -> { value.set(result); done.countDown(); });
        assertTrue("Fixture-only cleanup timed out", done.await(60, TimeUnit.SECONDS)); assertNotNull(value.get()); return value.get();
    }
    private boolean isInstalled() {
        try { return (app.getPackageManager().getApplicationInfo(FIXTURE, 0).flags & ApplicationInfo.FLAG_INSTALLED) != 0; }
        catch (PackageManager.NameNotFoundException absent) { return false; }
    }
    private void assertInstalledFixture() throws Exception {
        PackageInfo info = app.getPackageManager().getPackageInfo(FIXTURE, PackageManager.GET_PERMISSIONS
                | PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS);
        assertEquals(FIXTURE, info.packageName);
        assertEquals(1L, Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode & 0xffffffffL);
        assertNotNull(info.applicationInfo); assertEquals(0, info.applicationInfo.flags & ApplicationInfo.FLAG_HAS_CODE);
        assertNotNull(info.requestedPermissions);
        assertEquals(new HashSet<>(java.util.Arrays.asList("android.permission.CAMERA","android.permission.WAKE_LOCK")),
                new HashSet<>(java.util.Arrays.asList(info.requestedPermissions)));
        assertEquals(2,info.requestedPermissions.length);
        assertTrue(info.activities == null || info.activities.length == 0); assertTrue(info.services == null || info.services.length == 0);
        assertTrue(info.receivers == null || info.receivers.length == 0); assertTrue(info.providers == null || info.providers.length == 0);
    }
    private void assertGuardSeparatesOrdinaryAndCriticalApps() throws Exception {
        io(() -> {
            String ordinary = Guard.protectionReason(app, FIXTURE);
            assertNull("A component-free fixture must remain manageable: " + ordinary, ordinary);
            for (String critical : new String[]{app.getPackageName(), "android", "moe.shizuku.privileged.api"})
                assertNotNull("Critical package lost protection: " + critical, Guard.protectionReason(app, critical));
            InputMethodManager input = app.getSystemService(InputMethodManager.class); assertNotNull(input);
            List<InputMethodInfo> enabled = input.getEnabledInputMethodList(); assertNotNull(enabled);
            assertFalse("Emulator must have an enabled keyboard for this regression", enabled.isEmpty());
            for (InputMethodInfo info : enabled) {
                String reason = Guard.protectionReason(app, info.getPackageName());
                assertNotNull("Enabled keyboard lost protection", reason);
                assertTrue("A keyboard must be positively protected, not blocked by a failed query: " + reason,
                        reason.startsWith("关键组件受到保护"));
            }
            Context unavailable = new ContextWrapper(app) {
                @Override public Object getSystemService(String name) {
                    return Context.INPUT_METHOD_SERVICE.equals(name) ? null : super.getSystemService(name);
                }
            };
            String unknown = Guard.protectionReason(unavailable, FIXTURE);
            assertNotNull("Missing input-method state must remain fail-closed", unknown);
            assertTrue(unknown, unknown.startsWith("无法核实已启用的输入法"));
            return null;
        });
    }
    private JSONObject lastFixtureRecord() throws Exception {
        JSONArray records = ChangeLog.all(app);
        for (int i = records.length() - 1; i >= 0; i--) {
            JSONObject item = records.getJSONObject(i); if (FIXTURE.equals(item.optString("package"))) return item;
        }
        throw new AssertionError("No durable fixture journal entry was written");
    }
    private static void awaitReady() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        Runnable observer = () -> { Shell.connect(); if (Shell.ready()) ready.countDown(); };
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { Shell.listen(observer); observer.run(); });
        boolean connected;
        try { connected = ready.await(35, TimeUnit.SECONDS); }
        finally { InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> Shell.unlisten(observer)); }
        assertTrue("Shizuku connection failed: running=" + Shell.running() + ", granted=" + Shell.granted() + ", ready=" + Shell.ready(), connected);
    }
    private static void assertShellIdentity() throws Exception {
        assertEquals("The test must use ADB-level Shizuku, never root", 2000, Shizuku.getUid());
        Shell.Result identity = io(() -> Shell.runNow("/system/bin/id", "-u"));
        assertTrue(identity.output, identity.ok); assertEquals("2000", identity.output.trim());
    }
    private static void awaitProducerCleanup() {
        // kill returning does not mean the remote installWrite has died yet.
        // Keep the first progress callback paused until writeSession's finally
        // closes both pipe ends and then interrupts this producer. No user
        // cancellation is injected and no remaining APK bytes can be supplied.
        try {
            new CountDownLatch(1).await(15, TimeUnit.SECONDS);
            throw new AssertionError("Production did not interrupt the paused producer after server death");
        } catch (InterruptedException productionClosedThePipe) {
            Thread.currentThread().interrupt();
        }
    }
    private void killExactShellServer() throws Exception {
        assertTrue(enabled); assertEquals(2000, Shizuku.getUid());
        String raw = shellCommand("/system/bin/pidof shizuku_server").trim();
        if (!raw.matches("[0-9]{1,10}")) throw new AssertionError("Expected one Shizuku server PID, found " + raw);
        long pid = Long.parseLong(raw); if (pid <= 1 || pid > Integer.MAX_VALUE) throw new AssertionError("Invalid server PID");
        String status = shellCommand("/system/bin/cat /proc/" + pid + "/status");
        String cmdline = shellCommand("/system/bin/cat /proc/" + pid + "/cmdline");
        if (!ServerIdentity.matches(pid, cmdline, status))
            throw new AssertionError("Refusing to stop an unverified shell Shizuku server: " + ServerIdentity.describe(pid, cmdline, status));
        android.util.Log.i("ModifyShizukuTest", "Verified interruption target: " + ServerIdentity.describe(pid, cmdline, status));
        // Observe the actual production UserService. Reading our own private
        // field is test-only; no binder, permission, or service is substituted.
        java.lang.reflect.Field field = Shell.class.getDeclaredField("service"); field.setAccessible(true);
        IShellService service = (IShellService) field.get(null); assertNotNull("Production UserService disappeared before the interruption", service);
        IBinder binder = service.asBinder(); CountDownLatch dead = new CountDownLatch(1);
        IBinder.DeathRecipient recipient = dead::countDown;
        binder.linkToDeath(recipient, 0);
        interruptedBinder = binder; interruptedRecipient = recipient; interruptedServiceDead = dead;
        // Keep the actual parent Binder strongly referenced as well. Killing a
        // verified server PID and observing this Binder's death proves the real
        // privilege service died even if its child process has an upstream leak.
        IBinder server = Shizuku.getBinder(); assertNotNull("Shizuku parent Binder disappeared before interruption",server);
        CountDownLatch serverDead = new CountDownLatch(1);IBinder.DeathRecipient serverRecipient=serverDead::countDown;
        server.linkToDeath(serverRecipient,0);
        interruptedServerBinder=server;interruptedServerRecipient=serverRecipient;interruptedServerDead=serverDead;
        assertEquals("Shizuku server PID changed before interruption", raw,
                shellCommand("/system/bin/pidof shizuku_server").trim());
        assertSame("Shizuku parent Binder changed before interruption",server,Shizuku.getBinder());
        serverKilled = true;
        try {
            shellCommand("/system/bin/kill -9 " + pid);
        } catch (InterruptedException productionCleanupInterruptedProducer) {
            // A dead installWrite triggers producer.cancel(true). The test
            // thread still requires actual Binder death and a stopped server.
            Thread.currentThread().interrupt();
        }
    }
    private static void assertServerIdentityChecks() {
        String status = "Name:\tmain\nTgid:\t37\nPid:\t37\nUid:\t2000\t2000\t2000\t2000\n";
        String cmdline = "shizuku_server\0";
        assertTrue(ServerIdentity.matches(37, cmdline, status));
        assertTrue(ServerIdentity.matches(37, cmdline, status.replace("main", "binder:37_4")));
        assertFalse(ServerIdentity.matches(37, cmdline, status.replace("2000", "0")));
        assertFalse(ServerIdentity.matches(37, cmdline, status.replace("2000\t2000\t2000\t2000", "2000\t2000\t2000\t1000")));
        assertFalse(ServerIdentity.matches(37, "unrelated\0", status));
        assertFalse(ServerIdentity.matches(37, "shizuku_server_other\0", status));
        assertFalse(ServerIdentity.matches(37, "shizuku_server", status));
        assertFalse(ServerIdentity.matches(38, cmdline, status));
        assertFalse(ServerIdentity.matches(37, cmdline, status.replace("Tgid:\t37", "Tgid:\t38")));
        assertFalse(ServerIdentity.matches(37, cmdline, status + "Uid:\t2000\t2000\t2000\t2000\n"));
    }
    /** Pure parser for the test-only, fixed-name shell process interruption. */
    static final class ServerIdentity {
        static boolean matches(long pid, String cmdline, String status) {
            if (pid <= 1 || pid > Integer.MAX_VALUE || cmdline == null || status == null) return false;
            // The official v13.6 starter uses --nice-name=shizuku_server, which
            // app_process writes to argv[0]. status Name is a mutable thread comm.
            int end = cmdline.indexOf('\0');
            if (end < 0 || !"shizuku_server".equals(cmdline.substring(0, end))) return false;
            String expectedPid = Long.toString(pid);
            if (!expectedPid.equals(field(status, "Pid")) || !expectedPid.equals(field(status, "Tgid"))) return false;
            String uid = field(status, "Uid");
            return uid != null && uid.matches("2000[ \\t]+2000[ \\t]+2000[ \\t]+2000");
        }
        static String field(String status, String name) {
            if (status == null) return null;
            String found = null;
            for (String line : status.split("\n")) if (line.startsWith(name + ":")) {
                if (found != null) return null; // Ambiguous or forged rows are never accepted.
                found = line.substring(name.length() + 1).trim();
            }
            return found;
        }
        static String describe(long pid, String cmdline, String status) {
            String first = cmdline == null ? "<null>" : cmdline;
            int end = first.indexOf('\0'); if (end >= 0) first = first.substring(0, end);
            if (first.length() > 160) first = first.substring(0, 160);
            String detail = "pid=" + pid + ", argv0=" + first.replace('\n', ' ').replace('\r', ' ')
                    + ", Name=" + field(status, "Name") + ", Pid=" + field(status, "Pid")
                    + ", Tgid=" + field(status, "Tgid") + ", Uid=" + field(status, "Uid");
            return detail.length() > 700 ? detail.substring(0, 700) : detail;
        }
    }
    private void unlinkInterruptedService() {
        IBinder binder = interruptedBinder; IBinder.DeathRecipient recipient = interruptedRecipient;
        interruptedBinder = null; interruptedRecipient = null;
        if (binder != null && recipient != null) {
            try { binder.unlinkToDeath(recipient, 0); }
            catch (java.util.NoSuchElementException alreadyRemovedAfterDeath) { /* callback already consumed */ }
        }
        IBinder server=interruptedServerBinder;IBinder.DeathRecipient serverRecipient=interruptedServerRecipient;
        interruptedServerBinder=null;interruptedServerRecipient=null;
        if(server!=null&&serverRecipient!=null){
            try{server.unlinkToDeath(serverRecipient,0);}
            catch(java.util.NoSuchElementException alreadyRemovedAfterDeath){ /* callback already consumed */ }
        }
    }
    private void closeInterruptedOwnedService() throws Exception {
        IBinder owned=interruptedBinder;assertNotNull("No exact old service was captured",owned);
        assertNotNull(interruptedServiceDead);
        if(owned.isBinderAlive()){
            android.util.Log.i("ModifyShizukuTest","Verified parent died; closing its still-live, exact captured UserService");
            ExecutorService closer=Executors.newSingleThreadExecutor(work->{
                Thread thread=new Thread(work,"modify-test-owned-service-cleanup");thread.setDaemon(true);return thread;
            });
            Future<?> closing=closer.submit(()->{
                try{IShellService.Stub.asInterface(owned).destroy();}
                catch(android.os.RemoteException exitedDuringReply){ /* Binder death below is the required proof. */ }
            });
            try{closing.get(10,TimeUnit.SECONDS);}
            finally{closing.cancel(true);closer.shutdownNow();}
        }
        assertTrue("Captured old UserService did not close",interruptedServiceDead.await(5,TimeUnit.SECONDS));
        assertFalse("Captured old UserService Binder remains alive",owned.isBinderAlive());
    }
    private void restartIfNeeded() throws Exception {
        assertTrue(enabled);
        if (!Shell.running()) {
            // UiAutomation may call Runtime.exec directly, so never depend on
            // shell variables, command substitution, quoting, or wildcard expansion.
            ApplicationInfo manager = app.getPackageManager().getApplicationInfo("moe.shizuku.privileged.api", 0);
            String directory = manager.nativeLibraryDir;
            if (!"moe.shizuku.privileged.api".equals(manager.packageName) || directory == null || manager.sourceDir == null)
                throw new AssertionError("Official Shizuku manager has no native starter directory");
            String executable = directory + "/libshizuku.so";
            String installedRoot = new File(manager.sourceDir).getParent();
            if (!executable.startsWith("/data/app/") || installedRoot == null
                    || !executable.startsWith(installedRoot + "/lib/")
                    || !executable.matches("[A-Za-z0-9_./=+~-]+")
                    || executable.contains("/../") || executable.contains("/./") || executable.contains("//"))
                throw new AssertionError("Refusing an unexpected Shizuku starter path");
            shellCommand(executable);
        }
        awaitReady(); assertShellIdentity();
    }
    private static String shellCommand(String command) throws Exception {
        // Test setup/lifecycle only. Production APK transfer always uses the real UserService above.
        ExecutorService worker = Executors.newSingleThreadExecutor(); AtomicReference<ParcelFileDescriptor> descriptor = new AtomicReference<>();
        Future<String> future = worker.submit(() -> {
            try (ParcelFileDescriptor fd = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command)) {
                descriptor.set(fd);
                try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(fd); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] bytes = new byte[4096]; for (int n; (n = input.read(bytes)) != -1;) {
                        if (output.size() + n > 65536) throw new AssertionError("Test shell output exceeded its bound");
                        output.write(bytes, 0, n);
                    }
                    return output.toString("UTF-8");
                }
            }
        });
        try { return future.get(20, TimeUnit.SECONDS); }
        finally {
            ParcelFileDescriptor fd = descriptor.get(); if (fd != null) try { fd.close(); } catch (Exception ignored) {}
            future.cancel(true); worker.shutdownNow();
        }
    }
    private static <T> T io(Callable<T> operation) throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<T> result = new AtomicReference<>(); AtomicReference<Throwable> error = new AtomicReference<>();
        Shell.background(() -> { try { result.set(operation.call()); } catch (Throwable e) { error.set(e); } finally { done.countDown(); } });
        assertTrue("Production IO queue timed out", done.await(40, TimeUnit.SECONDS));
        if (error.get() != null) throw new AssertionError("Production IO operation failed", error.get()); return result.get();
    }
    private static void awaitCondition(String message, Callable<Boolean> condition, int seconds) throws Exception {
        CountDownLatch satisfied = new CountDownLatch(1); AtomicReference<Throwable> failure = new AtomicReference<>();
        ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor();
        poller.scheduleWithFixedDelay(() -> { try { if (condition.call()) satisfied.countDown(); } catch (Throwable e) { failure.set(e); satisfied.countDown(); } }, 0, 50, TimeUnit.MILLISECONDS);
        try { assertTrue(message, satisfied.await(seconds, TimeUnit.SECONDS)); if (failure.get() != null) throw new AssertionError(message, failure.get()); }
        finally { poller.shutdownNow(); }
    }
}

