package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.ScrollView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

/** Opt-in diagnostic. The second pass isolates scroll indicator animation in test windows only. */
public final class IdleFramesTest {
    private static void fixedBars(View view){
        if(view instanceof ScrollView||view instanceof AbsListView)view.setScrollbarFadingEnabled(false);
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)fixedBars(group.getChildAt(i));
        }
    }
    @Test public void compare() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        for(boolean fixed:new boolean[]{false,true}){
            for(Module m:new Module[]{Module.WORKBENCH,Module.NETWORK,Module.PRELOADED,Module.TV_REMOTE,Module.HISTORY}){
                probe(m,fixed);
            }
        }
    }
    @Test public void opening()throws Exception{
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("openTest")));
        Module[] pages={Module.CONVERT,Module.INTEGRITY,Module.NETWORK,Module.BLUETOOTH,Module.BUG_REPORT,
            Module.APPS,Module.MONITOR,Module.PRELOADED,Module.ADB_HOST};
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        for(int i=0;i<5;i++)for(int k=0;k<pages.length;k++){
            Module m=pages[(i*4+k)%pages.length];
            Intent intent=new Intent(inst.getTargetContext(),m.screen()).putExtra("module",m.name())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            long[] times={0,0};
            long start=SystemClock.elapsedRealtimeNanos();
            long cpu=android.os.Process.getElapsedCpuTime();
            ActivityLifecycleMonitor monitor=ActivityLifecycleMonitorRegistry.getInstance();
            ActivityLifecycleCallback hook=(a,state)->{
                if(state!=Stage.CREATED||!m.screen().isInstance(a))return;
                a.getWindow().getDecorView().getViewTreeObserver().addOnDrawListener(()->{
                    if(times[0]==0){
                        times[0]=SystemClock.elapsedRealtimeNanos()-start;
                        times[1]=android.os.Process.getElapsedCpuTime()-cpu;
                    }
                });
            };
            inst.runOnMainSync(()->monitor.addLifecycleCallback(hook));
            try(ActivityScenario<Activity> page=ActivityScenario.launch(intent)){
                page.onActivity(a->assertEquals(m,ToolProfiles.owner(a)));
                inst.waitForIdleSync();
                assertTrue(times[0]>0);
                Bundle b=new Bundle();
                b.putString("opening",m.name()+","+i+","+(times[0]/1000)+","+times[1]);
                inst.sendStatus(2,b);
            }finally{inst.runOnMainSync(()->monitor.removeLifecycleCallback(hook));}
        }
    }
    private void probe(Module m,boolean fixed)throws Exception{
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        AtomicInteger draws=new AtomicInteger();
        AtomicInteger layouts=new AtomicInteger();
        long[] first={0};
        ActivityLifecycleMonitor monitor=ActivityLifecycleMonitorRegistry.getInstance();
        ActivityLifecycleCallback hook=(a,state)->{
            if(state!=Stage.CREATED||!m.screen().isInstance(a))return;
            View root=a.getWindow().getDecorView();
            if(fixed)fixedBars(root);
            root.getViewTreeObserver().addOnGlobalLayoutListener(layouts::incrementAndGet);
            root.getViewTreeObserver().addOnDrawListener(()->{
                if(draws.getAndIncrement()==0)first[0]=SystemClock.elapsedRealtime();
            });
        };
        inst.runOnMainSync(()->monitor.addLifecycleCallback(hook));
        Intent intent=new Intent(inst.getTargetContext(),m.screen()).putExtra("module",m.name()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String name=(fixed?"static.":"normal.")+m.name();
        long start=SystemClock.elapsedRealtime();
        CostListener.Reading load=new CostListener.Reading();
        try(ActivityScenario<Activity> page=ActivityScenario.launch(intent)){
            page.onActivity(a->assertEquals(m,ToolProfiles.owner(a)));
            inst.waitForIdleSync();
            load.finish(name+".open");
            Thread.sleep(1000);
            int before=draws.get(),l=layouts.get();
            CostListener.Reading stay=new CostListener.Reading();
            Thread.sleep(4000);
            stay.finish(name+".stay");
            int middle=draws.get(),ml=layouts.get();
            CostListener.Reading rest=new CostListener.Reading();
            Thread.sleep(4000);
            rest.finish(name+".rest");
            Bundle b=new Bundle();
            b.putString("drawing",name+" firstMs="+(first[0]-start)+" draws="+before+","+(middle-before)+","+(draws.get()-middle)
                +" layouts="+l+","+(ml-l)+","+(layouts.get()-ml));
            inst.sendStatus(2,b);
            assertTrue(first[0]>=start);
        }finally{inst.runOnMainSync(()->monitor.removeLifecycleCallback(hook));}
    }
}
