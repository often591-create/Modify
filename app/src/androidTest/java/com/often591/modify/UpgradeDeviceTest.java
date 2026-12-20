package com.often591.modify;

import android.content.*;
import android.view.View;
import android.graphics.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class UpgradeDeviceTest {
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test public void allChecklistsAndHomeModes(){
        String[] items=context.getResources().getStringArray(R.array.page_checks);
        assertEquals(19,items.length);
        for(Module m:Module.values())assertEquals(m.name(),3,items[m.ordinal()].split("\\|").length);
        for(int i=0;i<3;i++){
            List<Module> layout=HomeShortcuts.layout(i);
            assertEquals(6,new HashSet<>(layout).size());
            for(Module t:layout)assertFalse(t.advanced);
        }
        SharedPreferences p=context.getSharedPreferences("upgradeTest",0);
        try{
            p.edit().clear().putString("pin2","MONITOR").putInt("dailyCount",2).commit();
            assertEquals(2,HomeShortcuts.visible(p).size());
            p.edit().putString("recent","DOWNLOAD,CLOCK").commit();
            assertEquals(Module.INTEGRITY,HomeStrip.next(p));
            p.edit().putBoolean("remember",false).commit();
            assertNull(HomeStrip.next(p));
            assertFalse(HomeStrip.suggest(p,false,50,60,100).advanced);
            assertEquals(Module.MONITOR,HomeStrip.suggest(p,true,50,60,100));
        }finally{p.edit().clear().commit();}
    }
    @Test public void workflowDraftsAndFailureIsolation(){
        BatchFlow.Row good=new BatchFlow.Row(),bad=new BatchFlow.Row();
        good.sha="known";
        org.json.JSONArray docs=new org.json.JSONArray().put("a").put("b");
        assertEquals(Collections.singletonList("b"),WorkflowView.failed(docs,Arrays.asList(good,bad)));
        assertTrue(WorkflowView.failed(docs,Collections.singletonList(bad)).isEmpty());
        try(ActivityScenario<StudioActivity> scene=ActivityScenario.launch(StudioActivity.class)){
            scene.onActivity(a->{
                int slot=0;
                while(slot<PlanService.LIMIT&&PlanService.get(a,slot).has("docs"))slot++;
                assertTrue(slot<PlanService.LIMIT);
                a.flows.draft(slot,2,"weekly");
                assertEquals(168,a.flows.hours);assertTrue(a.flows.charge);
                assertTrue(a.flows.backoff);assertFalse(a.flows.run);
                assertFalse(PlanService.get(a,slot).has("docs"));
                a.flows.draft(slot,1,"duplicate");
                assertEquals(0,a.flows.hours);assertFalse(a.flows.backoff);
            });
        }
    }
    @Test public void workflowPreviewAndOverlayControls(){
        try(ActivityScenario<StudioActivity> scene=ActivityScenario.launch(StudioActivity.class)){
            scene.onActivity(a->{
                a.tab=0;a.flows.edit(0);
                assertTrue(a.page.findViewWithTag("workflow.preview").performClick());
                a.flows.editing=false;a.tab=1;a.draw();
                assertNotNull(a.page.findViewWithTag("monitor.external"));
                HudOptions.show(a);
            });
        }
    }
    @Test public void monitorUsesLocalBatteryUnits(){
        MonitorReader reader=new MonitorReader(context);
        for(int i=0;i<2;i++){
            MonitorLoop.Sample s=reader.read(MonitorLoop.Topic.DEVICE,new java.util.concurrent.atomic.AtomicBoolean());
            assertTrue(s.text,s.ok);
            assertTrue(s.text.contains(context.getString(R.string.read_sign)));
            assertTrue(s.text.contains(context.getString(R.string.read_watts)));
            assertTrue(s.secondary.contains("GiB"));
            assertNotNull(s.memoryPercent);
        }
    }
    @Test public void interruptedDialogStackReleasesEveryWindow(){
        android.app.AlertDialog[] windows=new android.app.AlertDialog[2];
        try(ActivityScenario<StudioActivity> scene=ActivityScenario.launch(StudioActivity.class)){
            scene.onActivity(a->{
                for(int i=0;i<windows.length;i++){
                    windows[i]=new android.app.AlertDialog.Builder(a).setTitle("test "+i).create();
                    SearchPicker.present(a,windows[i],false);
                    assertTrue(windows[i].isShowing());
                }
            });
            scene.recreate();
            scene.onActivity(a->{for(android.app.AlertDialog d:windows)assertFalse(d.isShowing());});
        }
    }
    @Test public void traceWithMissingValues(){
        try(ActivityScenario<StudioActivity> scene=ActivityScenario.launch(StudioActivity.class)){
            scene.onActivity(a->{
                double[] row=new double[PulseBoard.LABEL.length];Arrays.fill(row,Double.NaN);
                double[] next=row.clone();next[18]=30;next[24]=70;next[14]=2;next[3]=32;
                SyncPlot plot=new SyncPlot(a,Arrays.asList(0L,1000L),Arrays.asList(row,next),PulseBoard.GAME|PulseBoard.POWER|14);
                plot.layout(0,0,480,800);
                Bitmap output=Bitmap.createBitmap(480,800,Bitmap.Config.ARGB_8888);
                plot.draw(new Canvas(output));
                assertEquals(0xff122037,output.getPixel(0,0));
                assertNotEquals(output.getPixel(0,0),output.getPixel(456,400));
                output.recycle();
            });
        }
    }
}
