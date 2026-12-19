package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RefreshDeviceTest {
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void repeatedPermissionIsUnknownEvenWhenFlagsAgree(){
        PackageInfo p=new PackageInfo();
        p.applicationInfo=new ApplicationInfo();
        p.applicationInfo.flags=ApplicationInfo.FLAG_INSTALLED;
        p.packageName="test.duplicate";
        String name=AccessPolicy.permission(0);
        p.requestedPermissions=new String[]{name,name,name,AccessPolicy.permission(1)};
        int grant=PackageInfo.REQUESTED_PERMISSION_GRANTED;
        p.requestedPermissionsFlags=new int[]{grant,grant,grant,grant};
        AccessPolicy.Row row=AccessStore.describe(app.getPackageManager(),p,false);
        assertTrue(row.has(0));
        assertFalse(row.known(0));
        assertFalse(row.granted(0));
        assertTrue(row.known(1));
        assertTrue(row.granted(1));
    }

    @Test public void onlySameOrderedInputsKeepBaseline() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("measure")));
        int slot=PlanService.LIMIT-1;
        assertFalse(PlanService.prefs(app).contains("p"+slot));
        List<String> docs=Arrays.asList("content://fixture/a","content://fixture/b");
        try{
            assertTrue(PlanService.save(app,slot,"A",docs,0,0,false));
            JSONObject stored=PlanService.get(app,slot).put("time",42L);
            assertTrue(PlanService.prefs(app).edit().putString("p"+slot,stored.toString()).commit());
            assertTrue(PlanService.save(app,slot,"B",docs,0,0,true));
            assertEquals(42L,PlanService.get(app,slot).getLong("time"));
            assertTrue(PlanService.save(app,slot,"C",Arrays.asList(docs.get(1),docs.get(0)),0,0,true));
            assertFalse(PlanService.get(app,slot).has("time"));
        }finally{PlanService.remove(app,slot);}
    }
}
