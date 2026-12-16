package com.often591.modify;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;

/** Private inventory built on demand, never added to the permission baseline. */
final class SpecialAccess {
    final EnumMap<SpecialPolicy,List<AccessPolicy.Row>> groups=new EnumMap<>(SpecialPolicy.class);
    int skipped;
    private SpecialAccess(){}
    static SpecialAccess scan(Context app){
        SpecialAccess audit=new SpecialAccess();
        PackageManager pm=app.getPackageManager();
        for(SpecialPolicy policy:SpecialPolicy.values())
            if(policy.available(Build.VERSION.SDK_INT))audit.groups.put(policy,new ArrayList<>());
        for(PackageInfo info:pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)){
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException();
            try{
                AccessPolicy.Row row=null;
                for(SpecialPolicy policy:audit.groups.keySet()){
                    if(!policy.declared(info.requestedPermissions))continue;
                    if(row==null){
                        row=AccessStore.describe(pm,info,true,true);
                        if(row==null){audit.skipped++;break;}
                    }
                    audit.groups.get(policy).add(row);
                }
            }catch(RuntimeException invalid){audit.skipped++;}
        }
        for(List<AccessPolicy.Row> group:audit.groups.values())group.sort(
                Comparator.comparing((AccessPolicy.Row item)->item.system)
                        .thenComparing(item->item.label,String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(item->item.pkg));
        return audit;
    }
    static AccessPolicy.Mode read(Context app,Object session,SpecialPolicy policy,AccessPolicy.Row observed){
        if(!ChangeLog.primaryUser()||session==null||session!=Shell.connectionIdentity()||observed==null
                ||policy==null||!policy.available(Build.VERSION.SDK_INT))return AccessPolicy.Mode.UNKNOWN;
        try{
            PackageManager pm=app.getPackageManager();
            PackageInfo info=pm.getPackageInfo(observed.pkg,PackageManager.GET_PERMISSIONS);
            if(!policy.declared(info.requestedPermissions)||!observed.sameBuild(AccessStore.describe(pm,info,false))
                    ||!PermissionControl.singleOwner(pm,observed))return AccessPolicy.Mode.UNKNOWN;
            Shell.Result user=Shell.runNow("am","get-current-user");
            if(!user.ok||!"0".equals(user.output.trim())||session!=Shell.connectionIdentity())return AccessPolicy.Mode.UNKNOWN;
            Shell.Result result=Shell.runNow("cmd","appops","get","--user","0",observed.pkg,policy.op);
            if(!result.ok||session!=Shell.connectionIdentity()||!observed.sameBuild(AccessStore.read(app,observed.pkg))
                    ||!PermissionControl.singleOwner(pm,observed))return AccessPolicy.Mode.UNKNOWN;
            return policy.parse(result.output);
        }catch(Exception unavailable){return AccessPolicy.Mode.UNKNOWN;}
    }
}
