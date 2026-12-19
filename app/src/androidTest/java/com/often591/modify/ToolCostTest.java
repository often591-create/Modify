package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Run explicitly on an isolated emulator, with -e measure true. */
public final class ToolCostTest {
    @Test public void focusedTour() throws Exception {
        android.os.Bundle args=InstrumentationRegistry.getArguments();
        org.junit.Assume.assumeTrue("true".equals(args.getString("focus")));
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Module[] tools={Module.FILES,Module.APPS,Module.TV_REMOTE,Module.MONITOR};
        int offset=Integer.parseInt(args.getString("offset","0"));
        // Warm the process on an unrelated screen, as in the complete tour.
        try(ActivityScenario<IntegrityActivity> warm=ActivityScenario.launch(IntegrityActivity.class)){
            warm.onActivity(a->assertFalse(a.isFinishing()));
        }
        for(int pass=0;pass<3;pass++)for(int i=0;i<tools.length;i++){
            Module m=tools[(offset+pass+i)%tools.length];
            Intent intent=new Intent(c,m.screen()).putExtra("module",m.name()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            CostListener.Reading launch=new CostListener.Reading();
            try(ActivityScenario<Activity> page=ActivityScenario.launch(intent)){
                page.onActivity(a->assertEquals(m,ToolProfiles.owner(a)));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                launch.finish("open."+m.name());
                if(pass==0 || m==Module.MONITOR){
                    Thread.sleep(1000);
                    CostListener.Reading idle=new CostListener.Reading();
                    Thread.sleep(4000);
                    idle.finish("stay."+m.name());
                }
                page.onActivity(a->assertFalse(a.isFinishing()));
            }
        }
    }

    @Test public void apkSizeIncludesSplitsAndRejectsIncompleteData() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.io.File part=java.io.File.createTempFile("split",".apk",c.getCacheDir());
        String base=c.getApplicationInfo().sourceDir;
        long bytes=new java.io.File(base).length();
        try {
            assertTrue(bytes>0);
            assertEquals(bytes,AppDiagnostics.apkBytes(base,null));
            assertEquals(-1,AppDiagnostics.apkBytes(base,new String[]{part.getPath()}));
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(part)){out.write(new byte[17]);}
            assertEquals(bytes+17,AppDiagnostics.apkBytes(base,new String[]{part.getPath()}));
            assertEquals(-1,AppDiagnostics.apkBytes(c.getCacheDir().getPath(),null));
            assertEquals(-1,AppDiagnostics.apkBytes(base,new String[]{null}));
        } finally {assertTrue(part.delete());}
        assertEquals(-1,AppDiagnostics.apkBytes(base,new String[]{part.getPath()}));
    }

    @Test public void workload() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        for (Module m : Module.ALL) {
            Intent intent = new Intent(c, m.screen()).putExtra("module",m.name())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            CostListener.Reading launch = new CostListener.Reading();
            try (ActivityScenario<Activity> page = ActivityScenario.launch(intent)) {
                page.onActivity(a -> assertEquals(m, ToolProfiles.owner(a)));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                launch.finish("open." + m.name());
                Thread.sleep(1000);
                CostListener.Reading idle = new CostListener.Reading();
                Thread.sleep(4000);
                idle.finish("stay." + m.name());
                page.onActivity(a -> assertFalse(a.isFinishing()));
            }
        }
        Intent studio = new Intent(c, StudioActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try (ActivityScenario<StudioActivity> page = ActivityScenario.launch(studio)) {
            page.onActivity(a -> {
                assertTrue(a.getWindow().getDecorView().findViewWithTag("studio.tab.1").performClick());
                assertTrue(a.watching());
                FrameProfiler.start(a);
            });
            try {
                CostListener.Reading live = new CostListener.Reading();
                Thread.sleep(10000);
                live.finish("live.dashboard");
            } finally { page.onActivity(a -> FrameProfiler.stop()); }
        }
        android.content.SharedPreferences prefs=PulseBoard.prefs(c);
        boolean had=prefs.contains("float2"),old=prefs.getBoolean("float2",false);
        prefs.edit().putBoolean("float2",true).apply();
        try (ActivityScenario<Activity> page = ActivityScenario.launch(
                new Intent(c, IntegrityActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            page.onActivity(a -> assertNotNull(a.getWindow().getDecorView().findViewWithTag("pulse.hud")));
            CostListener.Reading hud = new CostListener.Reading();
            Thread.sleep(10000);
            hud.finish("live.hud");
        } finally {
            if(had)prefs.edit().putBoolean("float2",old).apply();
            else prefs.edit().remove("float2").apply();
        }
        kernels();
        java.io.File temp=java.io.File.createTempFile("digest", ".bin", c.getCacheDir());
        try (java.io.RandomAccessFile file=new java.io.RandomAccessFile(temp,"rw")) {
            file.write(new byte[4096]);
            for(int i=0;i<6;i++){
                CostListener.Reading r=new CostListener.Reading();
                for(int n=0;n<160;n++)
                    assertEquals("ad7facb2586fc6e966c004d7d1d16b024f5805ff7cb47c7a85dabd8b48892ca7",
                            com.often591.modify.wifi.core.Downloader.sha256(file.getChannel(),4096));
                r.finish("download."+i);
            }
        } finally { assertTrue(temp.delete()); }
    }

    @Test public void tvScanStopsAndCanRestart() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        try(ActivityScenario<com.often591.modify.tv.MainActivity> page =
                ActivityScenario.launch(com.often591.modify.tv.MainActivity.class)){
            Thread.sleep(21500);
            page.onActivity(a->assertNotNull(a.getWindow().getDecorView().findViewWithTag("remote.rescan")));
            CostListener.Reading idle=new CostListener.Reading();
            Thread.sleep(4000);
            idle.finish("stay.TV_AFTER_SCAN");
            page.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                assertTrue(root.findViewWithTag("remote.rescan").performClick());
                assertNull(root.findViewWithTag("remote.rescan"));
            });
        }
    }

    private static void kernels() throws Exception {
        byte[] data = new byte[4096];
        new java.util.Random(19).nextBytes(data);
        BatchFlow.Source source = new BatchFlow.Source() {
            public String name(int i) { return "part" + i + ".bin"; }
            public ByteArrayInputStream open(int i) { return new ByteArrayInputStream(data); }
        };
        for (int round=0;round<6;round++) {
            CostListener.Reading batch = new CostListener.Reading();
            for (int n=0;n<8;n++) {
                List<BatchFlow.Row> rows = BatchFlow.run(source,48,15, Collections.emptyMap(),()->false,i->{});
                assertEquals(48, rows.size());
                assertEquals(1, rows.get(47).duplicate);
                assertEquals(128, rows.get(0).extra.length());
                assertTrue(BatchFlow.csv(rows).contains("part47.bin"));
            }
            batch.finish("batch." + round);
            CostListener.Reading digest = new CostListener.Reading();
            for (int n=0;n<384;n++) {
                FileIntegrity.Result result = FileIntegrity.read(source.open(n),()->false,i->{});
                assertEquals(data.length,result.bytes);
                assertEquals(64,result.sha256.length());
            }
            digest.finish("hash." + round);
            CostListener.Reading clock = new CostListener.Reading();
            for (int n=0;n<10000;n++) assertFalse(SessionClock.label(n*100L).isEmpty());
            clock.finish("clock." + round);
        }
    }
}
