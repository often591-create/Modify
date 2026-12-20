package com.often591.modify;

import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.View;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

/** Separate, opt-in emulator exercise. Save only a newly created test document. */
@android.annotation.TargetApi(29)
public class DeviceRunTest {
    private static View find(String tag){
        for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
            View child=root.findViewWithTag(tag);
            if(child!=null && child.isShown())return child;
        }
        throw new AssertionError(tag);
    }
    @Test public void timedReport() throws Exception{
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT>=29 && "1".equals(
                InstrumentationRegistry.getArguments().getString("timed")));
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        c.getSharedPreferences("home",0).edit().putBoolean("pro",false).apply();
        ContentResolver resolver=c.getContentResolver();
        ContentValues values=new ContentValues();
        values.put("_display_name","Modify-check-test-"+System.nanoTime()+".json");
        values.put("mime_type","application/json");
        values.put("is_pending",1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        assertNotNull(uri);
        try(ActivityScenario<MainActivity> s=ActivityScenario.launch(MainActivity.class)){
            s.onActivity(DeviceCheck::show);
            Thread.sleep(500);
            s.onActivity(a->assertTrue(find("trust.begin.1").performClick()));
            Thread.sleep(63000);
            s.onActivity(a->{
                assertEquals("elapsed",DeviceCheck.snapshot().optString("state"));
                assertNotNull(find("trust.export"));
                a.onActivityResult(DeviceCheck.EXPORT,-1,new Intent().setData(uri));
            });
            JSONObject saved=null;
            for(int j=0;j<30&&saved==null;j++){
                Thread.sleep(250);
                try(InputStream input=resolver.openInputStream(uri);Scanner sc=new Scanner(input,"UTF-8")){
                    sc.useDelimiter("\\A");
                    if(sc.hasNext())saved=new JSONObject(sc.next());
                }catch(JSONException pending){}
            }
            assertNotNull(saved);
            JSONArray rows=saved.getJSONArray("samples");
            assertTrue(rows.length()>=6);
            assertTrue(rows.getJSONObject(rows.length()-1).getLong("elapsed_ms")>=60000);
            assertFalse(saved.getBoolean("calibrated"));
            assertTrue(rows.getJSONObject(0).has("device_W"));
            try(Writer w=new OutputStreamWriter(new FileOutputStream(
                    new File(c.getExternalFilesDir(null),"device-run.json")),"UTF-8")){w.write(saved.toString(2));}
        }finally{resolver.delete(uri,null,null);}
    }
}
