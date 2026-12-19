package com.often591.modify;

import android.view.View;
import android.os.Bundle;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import org.junit.Test;
import static org.junit.Assert.*;

/** Launch in a fresh instrumentation process per trial. Never persist the control override. */
public class ClockLayersTest {
    private static final String[] TAGS={"clock.settings","clock.timer","clock.world",ToolFinder.TAG};
    @Test public void coldStart()throws Exception{
        Bundle options=InstrumentationRegistry.getArguments();
        org.junit.Assume.assumeTrue("true".equals(options.getString("measure")));
        boolean grouped="true".equals(options.getString("grouped"));
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        ActivityLifecycleMonitor monitor=ActivityLifecycleMonitorRegistry.getInstance();
        boolean[] observed={false};
        ActivityLifecycleCallback listener=(a,state)->{
            if(!(a instanceof ClockActivity)||state!=Stage.CREATED)return;
            View root=a.getWindow().getDecorView();
            for(String tag:TAGS){
                View button=root.findViewWithTag(tag);
                assertNotNull(button);
                if(grouped)button.forceHasOverlappingRendering(true);
                assertEquals(grouped,button.getHasOverlappingRendering());
            }
            observed[0]=true;
        };
        inst.runOnMainSync(()->monitor.addLifecycleCallback(listener));
        String label=grouped?"grouped":"direct";
        CostListener.Reading load=new CostListener.Reading();
        try(ActivityScenario<ClockActivity> scene=ActivityScenario.launch(ClockActivity.class)){
            scene.onActivity(a->{
                assertTrue(observed[0]);
                View root=a.getWindow().getDecorView();
                for(String tag:TAGS)assertEquals(.31f,root.findViewWithTag(tag).getAlpha(),.01f);
            });
            inst.waitForIdleSync();
            load.finish(label+".clock");
            CostListener.Reading rest=new CostListener.Reading();
            SystemClock.sleep(2000);
            rest.finish(label+".after");
            scene.onActivity(a->{
                View root=a.getWindow().getDecorView();
                View digits=root.findViewWithTag("clock.time");
                assertTrue(((View)digits.getParent()).performClick());
            });
            SystemClock.sleep(500);
            scene.onActivity(a->{
                for(String tag:TAGS)assertTrue(a.getWindow().getDecorView().findViewWithTag(tag).getAlpha()>.9f);
            });
        }finally{inst.runOnMainSync(()->monitor.removeLifecycleCallback(listener));}
    }
}
