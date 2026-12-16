package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

/** Obtain a fresh PackageManager identity; shell and app package states are checked separately. */
final class AppTargetSnapshot {
    final AppTargetPolicy.Target target;
    final int enabledSetting;
    private AppTargetSnapshot(AppTargetPolicy.Target target,int enabledSetting){this.target=target;this.enabledSetting=enabledSetting;}
    static AppTargetPolicy.Target describe(PackageInfo p){
        if(p==null||p.applicationInfo==null)throw new IllegalArgumentException("Missing app identity");
        ApplicationInfo a=p.applicationInfo;
        long version=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode & 0xffffffffL;
        return new AppTargetPolicy.Target(p.packageName,a.uid,p.firstInstallTime,p.lastUpdateTime,version,
                AppOperations.installed(a),AppOperations.system(a),a.enabled);
    }
    static AppTargetSnapshot read(Context c,String pkg)throws PackageManager.NameNotFoundException {
        if(!Guard.validPackage(pkg))throw new IllegalArgumentException("Invalid package");
        PackageManager pm=c.getPackageManager();
        AppTargetPolicy.Target target=describe(pm.getPackageInfo(pkg,PackageManager.MATCH_UNINSTALLED_PACKAGES));
        if(!pkg.equals(target.pkg)||!target.confirmedIdentity())throw new IllegalStateException("Unconfirmed install identity");
        int enabled=target.installed?pm.getApplicationEnabledSetting(pkg):-1;
        return new AppTargetSnapshot(target,enabled);
    }
    boolean matches(AppTargetSnapshot other){
        return other!=null&&target.sameReviewedState(other.target)&&enabledSetting==other.enabledSetting;
    }
}
