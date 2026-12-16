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
    private static void requireSession(Context app,Object session){
        if(session==null||session!=Shell.connectionIdentity()||!ChangeLog.primaryUser())
            throw new IllegalStateException(app.getString(R.string.pa_session));
    }
    private static void foreground(Context app){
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
                }catch(Exception stopped){return Shell.refused(String.valueOf(stopped.getMessage()));}
                Shell.Result result=Shell.runNow("pm",current?"revoke":"grant","--user","0",pkg,permission);
                if(!result.ok)return new Shell.Result(false,AppCommandPolicy.permissionFailure(result.output));
                try{
                    requireSession(app,connection);
                    int expected=current?PackageManager.PERMISSION_DENIED:PackageManager.PERMISSION_GRANTED;
                    if(observed.sameBuild(AccessStore.read(app,pkg))&&pm.checkPermission(permission,pkg)==expected)
                        return new Shell.Result(true,app.getString(current?R.string.perm_43:R.string.perm_42));
                }catch(Exception ignored){}
                return new Shell.Result(false,app.getString(R.string.perm_44,result.output));
            },new String[]{"pm",current?"grant":"revoke","--user","0",pkg,permission}).withOwner(fresh);
        },callback);
    }

    static boolean supportedOp(String op){return "VIBRATE".equals(op)||"PLAY_AUDIO".equals(op);}
    static String readOp(String pkg,String op){
        if(!supportedOp(op)||!Guard.validPackage(pkg))return null;
        Shell.Result r=Shell.runNow("cmd","appops","get","--user","0",pkg,op);
        if(!r.ok)return null;
        try{return AppCommandPolicy.operationMode(r.output,op);}
        catch(IllegalArgumentException denied){return null;}
    }
    /** No allow switch. The journal can restore only a verified original mode for this installation. */
    static void restrict(Context context,AccessPolicy.Row observed,String op,String old,Object session,Shell.Callback cb){
        Context app=context.getApplicationContext();
        if(!supportedOp(op)||!"allow".equals(old)||observed==null||observed.system){
            cb.done(new Shell.Result(false,app.getString(R.string.pa_cannot)));return;
        }
        String pkg=observed.pkg;
        ChangeLog.apply(app,app.getString(R.string.pa_restrict,op),pkg,()->{
            AccessPolicy.Row checked=checked(app,observed,session);
            if(checked.system||!old.equals(readOp(pkg,op)))throw new IllegalStateException(app.getString(R.string.pa_cannot));
            return new ChangeLog.Plan(()->{
                try{
                    foreground(app);checked(app,observed,session);
                    if(!old.equals(readOp(pkg,op)))return Shell.refused(app.getString(R.string.pa_cannot));
                    requireSession(app,session);
                }catch(Exception stopped){return Shell.refused(String.valueOf(stopped.getMessage()));}
                Shell.Result result=Shell.runNow("cmd","appops","set","--user","0",pkg,op,"ignore");
                if(!result.ok)return result;
                try{
                    if("ignore".equals(readOp(pkg,op))&&observed.sameBuild(AccessStore.read(app,pkg))
                            &&session==Shell.connectionIdentity())return new Shell.Result(true,app.getString(R.string.pa_verified,op));
                }catch(Exception ignored){}
                return new Shell.Result(false,app.getString(R.string.pa_unclear));
            },new String[]{"cmd","appops","set","--user","0",pkg,op,old}).withOwner(checked);
        },cb);
    }
}
