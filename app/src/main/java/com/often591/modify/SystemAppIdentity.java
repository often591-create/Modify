package com.often591.modify;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.security.MessageDigest;

/** Reads an APK identity, including current signers, even if uninstalled for user 0. */
final class SystemAppIdentity {
    private SystemAppIdentity(){}
    static SystemUndoPolicy.State read(Context context,String pkg)throws Exception{
        if(!Guard.validPackage(pkg))throw new IllegalArgumentException("Invalid package");
        PackageManager pm=context.getPackageManager();
        int flags=PackageManager.MATCH_UNINSTALLED_PACKAGES|(Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES);
        PackageInfo p=pm.getPackageInfo(pkg,flags);
        ApplicationInfo a=p.applicationInfo;
        if(a==null||!pkg.equals(p.packageName)||!AppOperations.system(a))throw new IllegalStateException("Not an identified system APK");
        Signature[] signatures=Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
        if(signatures==null||signatures.length==0||signatures.length>32)throw new IllegalStateException("No verified signers");
        String[] signers=new String[signatures.length];
        for(int i=0;i<signatures.length;i++)signers[i]=SystemUndoPolicy.hex(MessageDigest.getInstance("SHA-256").digest(signatures[i].toByteArray()));
        long version=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode&0xffffffffL;
        String identity=SystemUndoPolicy.fingerprint(pkg,a.uid,version,p.lastUpdateTime,a.sourceDir,
                a.splitSourceDirs==null?new String[0]:a.splitSourceDirs,signers);
        boolean installed=AppOperations.installed(a);
        return new SystemUndoPolicy.State(identity,installed,installed?pm.getApplicationEnabledSetting(pkg):-1);
    }
}
