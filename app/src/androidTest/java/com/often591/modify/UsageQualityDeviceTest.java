package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.EnumMap;
import org.junit.Test;
import static org.junit.Assert.*;

public class UsageQualityDeviceTest {
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void clockDigitsFitSmallAndLargeScreens(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            android.widget.FrameLayout host=new android.widget.FrameLayout(app);
            ClockDigits clock=new ClockDigits(app);
            clock.setIncludeFontPadding(false);
            clock.setMaxLines(1);
            clock.setGravity(android.view.Gravity.CENTER);
            clock.setFontFeatureSettings("tnum");
            host.addView(clock,new android.widget.FrameLayout.LayoutParams(-1,-1));
            for(int w:new int[]{480,1080,2400})for(String text:new String[]{"23:59:59","12:59:59 PM","99:59:59.9","下午 11:59:59"}){
                clock.setText(text);
                int height=w/3;
                host.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                host.layout(0,0,w,height);
                android.text.Layout layout=clock.getLayout();
                assertEquals(text,text.length(),layout.getLineEnd(0));
                assertEquals(text,0,layout.getEllipsisCount(0));
                assertTrue(text,layout.getLineWidth(0)<=w+1);
                assertTrue(text,layout.getHeight()<=height+1);
            }
        });
    }

    @Test public void everydaySearchUsesTheRealIndex(){
        EnumMap<Module,String> index=new EnumMap<>(Module.class);
        for(Module m:Module.ALL)index.put(m,m.index(app));
        assertEquals(Module.NETWORK,Module.ranked(app,index,"家裡網路很慢").get(0));
        assertEquals(Module.PHOTO_GRADE,Module.ranked(app,index,"照片太暗怎么办").get(0));
        assertEquals(Module.CLOCK,Module.ranked(app,index,"Start a countdown timer").get(0));
        assertEquals(Module.RECYCLE,Module.ranked(app,index,"找回刪除的檔案").get(0));
        assertTrue(Module.RECYCLE.advanced);
        assertTrue(Module.ranked(app,index,"unrelated-938-opaque").isEmpty());
    }

    @Test public void presetsAndPausedReferenceSurviveRotation(){
        SharedPreferences prefs=PulseBoard.prefs(app);
        int oldMask=prefs.getInt("metrics2",-1),oldPeriod=prefs.getInt("cadence2",-1);
        try(ActivityScenario<StudioActivity> page=ActivityScenario.launch(StudioActivity.class)){
            page.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertTrue(root.findViewWithTag("studio.tab.1").performClick());
                a.choosePreset(1);
                assertNotNull(root.findViewWithTag("metric.5"));
                assertNull(root.findViewWithTag("metric.2"));
                assertEquals(1000,PulseBoard.period(a));
                a.choosePreset(0);
                assertNull(root.findViewWithTag("metric.5"));
                assertEquals(5000,PulseBoard.period(a));
                a.sample(new double[]{7,50,80,29});
                assertTrue(root.findViewWithTag("studio.baseline").performClick());
                a.sample(new double[]{12,51,80,29});
                assertTrue(root.findViewWithTag("studio.pause").performClick());
            });
            page.recreate();
            page.onActivity(a->{
                assertFalse(a.watching());
                View root=a.getWindow().getDecorView();
                TextView cpu=root.findViewWithTag("metric.0");
                assertTrue(cpu.getText().toString().contains("Δ 5.0"));
                assertTrue(root.findViewWithTag("studio.live_clear_reference").performClick());
                assertFalse(cpu.getText().toString().contains("Δ"));
                a.choosePreset(2);
                assertEquals(PulseBoard.DEFAULT,prefs.getInt("metrics2",0));
                assertNotNull(root.findViewWithTag("metric.8"));
            });
        }finally{
            SharedPreferences.Editor e=prefs.edit();
            if(oldMask<0)e.remove("metrics2");else e.putInt("metrics2",oldMask);
            if(oldPeriod<0)e.remove("cadence2");else e.putInt("cadence2",oldPeriod);
            e.apply();
        }
    }
}
