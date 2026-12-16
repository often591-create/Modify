package com.often591.modify;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import java.util.Arrays;

/** Shared preflight and write path for individual decisions and a reviewed withdrawal queue. */
final class PermissionControl {
    private PermissionControl(){}
    static boolean singleOwner(PackageManager pm,AccessPolicy.Row app){
        String[] owners=pm.getPackagesForUid(app.uid);
        return owners!=null&&owners.length==1&&app.pkg.equals(owners[0]);
    }
    static void requireSession(Context app,Object session){
        if(session==null||session!=Shell.connectionIdentity()||!ChangeLog.primaryUser())
            throw new IllegalStateException(app.getString(R.string.pa_session));
    }
    static void foreground(Context app){
        Shell.Result user=Shell.runNow("am","get-current-user");
        if(!user.ok||!"0".equals(user.output.trim()))throw new IllegalStateException(app.getString(R.string.perm_11));
    }
    static String reason(Context app,AccessPolicy.Row observed){
        if(observed==null||observed.first<=0||observed.uid<10000||observed.uid>=100000)
            return app.getString(R.string.pa_identity);
        if(!singleOwner(app.getPackageManager(),observed))return app.getString(R.string.pa_shared);
        return Guard.protectionReason(app,observed.pkg);
    }
    private static AccessPolicy.Row checked(Context app,AccessPolicy.Row observed,Object session)throws Exception{
        requireSession(app,session);
        AccessPolicy.Row now=AccessStore.read(app,observed.pkg);
        if(!observed.sameBuild(now))throw new IllegalStateException(app.getString(R.string.pa_identity));
        String issue=reason(app,now);
        if(issue!=null)throw new IllegalStateException(issue);
        return now;
    }
    static void change(Context context,AccessPolicy.Row observed,String permission,boolean current,
                       boolean batch,Object connection,Shell.Callback callback){
        Context app=context.getApplicationContext();
        if(observed==null||!AppCommandPolicy.validPermission(permission)
                ||batch&&(!current||!observed.eligible(AccessPolicy.index(permission),app.getPackageName()))){
            callback.done(new Shell.Result(false,app.getString(R.string.perm_36)));return;
        }
        String pkg=observed.pkg;
        ChangeLog.apply(app,app.getString(current?R.string.perm_35:R.string.perm_34)+permission,pkg,()->{
            AccessPolicy.Row fresh=checked(app,observed,connection);
            if(batch&&!fresh.eligible(AccessPolicy.index(permission),app.getPackageName()))
                throw new IllegalStateException(app.getString(R.string.perm_39));
            PackageManager pm=app.getPackageManager();
            PackageInfo info=pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS);
            PermissionInfo def=pm.getPermissionInfo(permission,0);
            if(info.requestedPermissions==null||!Arrays.asList(info.requestedPermissions).contains(permission)
                    ||(def.protectionLevel&PermissionInfo.PROTECTION_MASK_BASE)!=PermissionInfo.PROTECTION_DANGEROUS
                    ||fresh.target<23||batch&&!"android".equals(def.packageName))
                throw new IllegalStateException(app.getString(R.string.perm_36));
            if(pm.checkPermission(permission,pkg)!=(current?PackageManager.PERMISSION_GRANTED:PackageManager.PERMISSION_DENIED))
                throw new IllegalStateException(app.getString(R.string.perm_39));
            foreground(app);
            Shell.Result dump=Shell.runNow("dumpsys","package",pkg);
            if(!dump.ok)throw new IllegalStateException(app.getString(R.string.perm_40,dump.output));
            AppPermissionPolicy.State state=AppPermissionPolicy.parse(dump.output,pkg,permission);
            if(state.granted!=current)throw new IllegalStateException(app.getString(R.string.perm_41));
            String blocked=state.blockedReason();
            if(blocked!=null)throw new IllegalStateException(blocked);
            return new ChangeLog.Plan(()->{
                try{
                    foreground(app);checked(app,observed,connection);
                    if(pm.checkPermission(permission,pkg)!=(current?PackageManager.PERMISSION_GRANTED:PackageManager.PERMISSION_DENIED))
                        return Shell.refused(app.getString(R.string.perm_39));
                    Shell.Result freshDump=Shell.runNow("dumpsys","package",pkg);
                    if(!freshDump.ok||!state.same(AppPermissionPolicy.parse(freshDump.output,pkg,permission)))
                        return Shell.refused(app.getString(R.string.perm_39));
                    requireSession(app,connection);
                    checked(app,observed,connection);
                }catch(Exception stopped){return Shell.refused(String.valueOf(stopped.getMessage()));}
                Shell.Result result=Shell.runNow("pm",current?"revoke":"grant","--user","0",pkg,permission);
                if(!result.ok)return new Shell.Result(false,AppCommandPolicy.permissionFailure(result.output));
                try{
                    requireSession(app,connection);
                    int expected=current?PackageManager.PERMISSION_DENIED:PackageManager.PERMISSION_GRANTED;
                    Shell.Result verified=Shell.runNow("dumpsys","package",pkg);
                    AppPermissionPolicy.State after=verified.ok?AppPermissionPolicy.parse(verified.output,pkg,permission):null;
                    if(observed.sameBuild(AccessStore.read(app,pkg))&&pm.checkPermission(permission,pkg)==expected
                            &&after!=null&&after.granted==!current&&state.sameFlags(after)
                            &&connection==Shell.connectionIdentity())
                        return new Shell.Result(true,app.getString(current?R.string.perm_43:R.string.perm_42));
                }catch(Exception ignored){}
                return new Shell.Result(false,app.getString(R.string.perm_44,result.output));
            },new String[]{"pm",current?"grant":"revoke","--user","0",pkg,permission}).withOwner(fresh);
        },callback);
    }

    static boolean supportedOp(String op){return AppOpPolicy.supported(op);}
    static AppOpPolicy.Observation readObservation(String pkg,String op){
        if(!AppOpPolicy.available(op,android.os.Build.VERSION.SDK_INT)||!Guard.validPackage(pkg))
            return AppOpPolicy.UNKNOWN;
        Shell.Result r=Shell.runNow("cmd","appops","get","--user","0",pkg,op);
        return r.ok?AppOpPolicy.single(r.output,op):AppOpPolicy.UNKNOWN;
    }
    static String readOp(String pkg,String op){return readObservation(pkg,op).mode;}
    static AppOpPolicy.Inventory audit(Context app,AccessPolicy.Row observed,Object session)throws Exception{
        requireSession(app,session);foreground(app);
        if(!observed.sameBuild(AccessStore.read(app,observed.pkg)))throw new IllegalStateException(app.getString(R.string.pa_identity));
        Shell.Result r=Shell.runNow("cmd","appops","get","--user","0",observed.pkg);
        requireSession(app,session);foreground(app);
        if(!observed.sameBuild(AccessStore.read(app,observed.pkg)))throw new IllegalStateException(app.getString(R.string.pa_identity));
        requireSession(app,session);
        if(!r.ok)throw new IllegalStateException(r.output);
        return AppOpPolicy.inventory(r.output);
    }
    static AppOpPolicy.Observation inspect(Context app,AccessPolicy.Row observed,String op,Object session)throws Exception{
        requireSession(app,session);foreground(app);
        AccessPolicy.Row now=checked(app,observed,session);
        if(now.system)return AppOpPolicy.UNKNOWN;
        AppOpPolicy.Observation value=readObservation(now.pkg,op);
        foreground(app);checked(app,observed,session);requireSession(app,session);
        return value;
    }
    /** No arbitrary allow switch. Restore the exact package policy or reset to the original platform default. */
    static void restrict(Context context,AccessPolicy.Row observed,String op,AppOpPolicy.Observation old,Object session,Shell.Callback cb){
        Context app=context.getApplicationContext();
        if(!AppOpPolicy.available(op,android.os.Build.VERSION.SDK_INT)||old==null||!old.canRestrict()
                ||observed==null||observed.system){
            cb.done(new Shell.Result(false,app.getString(R.string.pa_cannot)));return;
        }
        String pkg=observed.pkg;
        ChangeLog.apply(app,app.getString(R.string.pa_restrict,op),pkg,()->{
            AccessPolicy.Row initial=checked(app,observed,session);
            foreground(app);
            if(initial.system||!old.same(readObservation(pkg,op)))throw new IllegalStateException(app.getString(R.string.pa_cannot));
            return new ChangeLog.Plan(()->{
                try{
                    foreground(app);checked(app,observed,session);
                    if(!old.same(readObservation(pkg,op)))return Shell.refused(app.getString(R.string.pa_cannot));
                    checked(app,observed,session);requireSession(app,session);
                }catch(Exception stopped){return Shell.refused(String.valueOf(stopped.getMessage()));}
                Shell.Result result=Shell.runNow("cmd","appops","set","--user","0",pkg,op,"ignore");
                if(!result.ok)return result;
                try{
                    foreground(app);
                    if(readObservation(pkg,op).confirms("ignore")&&observed.sameBuild(AccessStore.read(app,pkg))
                            &&singleOwner(app.getPackageManager(),observed)&&session==Shell.connectionIdentity())
                        return new Shell.Result(true,app.getString(R.string.pa_verified,op));
                }catch(Exception ignored){}
                return new Shell.Result(false,app.getString(R.string.pa_unclear));
            },new String[]{"cmd","appops","set","--user","0",pkg,op,old.inverse()}).withOwner(initial);
        },cb);
    }
}
