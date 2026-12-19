package com.often591.modify;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.os.Build;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** Read-only snapshot of one installed build; do not claim an exported component is exploitable. */
final class AppDiagnostics {
    private AppDiagnostics(){}
    static final class Component {
        final String kind,name,process,gate,state;final boolean exported;
        Component(String kind,String name,String process,String gate,String state,boolean exported){
            this.kind=kind;this.name=name;this.process=process;this.gate=gate;this.state=state;this.exported=exported;
        }
    }
    static final class Snapshot {
        final AccessPolicy.Row owner;final String versionName,installer;
        final long version,apkBytes;final int minSdk,splitCount;
        final boolean debug,backup;final List<String> certs,uidOwners;
        final int componentCount,exportedCount;final List<Component> components;
        Snapshot(AccessPolicy.Row owner,String versionName,String installer,long version,long apkBytes,
                 int minSdk,int splitCount,boolean debug,boolean backup,List<String> certs,List<String> uidOwners,
                 int componentCount,int exportedCount,List<Component> components){
            this.owner=owner;this.versionName=versionName;this.installer=installer;this.version=version;this.apkBytes=apkBytes;
            this.minSdk=minSdk;this.splitCount=splitCount;this.debug=debug;this.backup=backup;this.certs=certs;this.uidOwners=uidOwners;
            this.componentCount=componentCount;this.exportedCount=exportedCount;this.components=components;
        }
    }
    static Snapshot read(Context context,String pkg)throws Exception{
        if(!Guard.validPackage(pkg))throw new IllegalArgumentException("Invalid package");
        PackageManager pm=context.getPackageManager();
        int flags=PackageManager.GET_ACTIVITIES|PackageManager.GET_RECEIVERS|PackageManager.GET_SERVICES|
                PackageManager.GET_PROVIDERS|PackageManager.GET_PERMISSIONS|PackageManager.MATCH_DISABLED_COMPONENTS|
                (Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES);
        PackageInfo p=pm.getPackageInfo(pkg,flags);ApplicationInfo a=p.applicationInfo;
        AccessPolicy.Row owner=AccessStore.describe(pm,p,true,true);
        if(owner==null||!pkg.equals(owner.pkg))throw new PackageManager.NameNotFoundException(pkg);
        long version=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode & 0xffffffffL;
        List<String> certs=new ArrayList<>();Signature[] signers=Build.VERSION.SDK_INT>=28?
                (p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
        if(signers!=null)for(Signature signer:signers){
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(signer.toByteArray());
            StringBuilder hex=new StringBuilder(64);for(byte b:digest)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            certs.add(hex.toString());
        }
        String installer=null;
        try{installer=Build.VERSION.SDK_INT>=30?pm.getInstallSourceInfo(pkg).getInstallingPackageName():pm.getInstallerPackageName(pkg);}
        catch(Exception ignored){}
        String[] peers=pm.getPackagesForUid(owner.uid);
        List<String> owners=new ArrayList<>();
        if(peers!=null)for(String peer:peers)if(Guard.validPackage(peer))owners.add(peer);
        String[] split=a.splitSourceDirs;long bytes=apkBytes(a.sourceDir,split);
        List<Component> list=new ArrayList<>();int count=0,exported=0;
        ComponentInfo[][] groups={p.activities,p.services,p.receivers,p.providers};
        String[] kinds={"Activity","Service","Receiver","Provider"};
        for(int i=0;i<groups.length;i++){
            ComponentInfo[] group=groups[i];if(group==null)continue;
            for(ComponentInfo c:group){
                if(c==null)continue;count++;if(c.exported)exported++;
                if(list.size()>=512)continue;
                String state="?",gate;
                try{int mode=pm.getComponentEnabledSetting(new ComponentName(pkg,c.name));
                    state=mode==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT?(c.enabled?"default / enabled":"default / disabled"):Integer.toString(mode);}
                catch(RuntimeException ignored){}
                if(c instanceof ProviderInfo){ProviderInfo provider=(ProviderInfo)c;
                    gate="read="+safe(provider.readPermission)+"; write="+safe(provider.writePermission)+
                            "; URI grants="+provider.grantUriPermissions+"; path permissions="+(provider.pathPermissions==null?0:provider.pathPermissions.length);
                }else gate=safe(c instanceof ActivityInfo?((ActivityInfo)c).permission:c instanceof ServiceInfo?((ServiceInfo)c).permission:null);
                list.add(new Component(kinds[i],AccessPolicy.cleanDescription(c.name),AccessPolicy.cleanLabel(c.processName),
                        AccessPolicy.cleanDescription(gate),state,c.exported));
            }
        }
        if(!owner.sameBuild(AccessStore.read(context,pkg)))throw new IllegalStateException("Application changed during inspection");
        return new Snapshot(owner,AccessPolicy.cleanLabel(p.versionName),AccessPolicy.cleanLabel(installer),version,bytes,a.minSdkVersion,
                split==null?0:split.length,(a.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0,(a.flags&ApplicationInfo.FLAG_ALLOW_BACKUP)!=0,
                certs,owners,count,exported,list);
    }
    private static String safe(String s){return s==null||s.isEmpty()?"—":AccessPolicy.cleanLabel(s);}
    static long apkBytes(String base,String[] split){
        if(base==null)return -1;
        // Read type and length from one filesystem snapshot per APK.
        long total=0;
        try {
            for(int i=-1;i<(split==null?0:split.length);i++){
                String path=i<0?base:split[i];
                if(path==null||path.indexOf('\0')>=0)return -1;
                StructStat stat=Os.stat(path);
                if(!OsConstants.S_ISREG(stat.st_mode)||stat.st_size<=0)return -1;
                total=Math.addExact(total,stat.st_size);
            }
            return total;
        } catch(android.system.ErrnoException|RuntimeException inaccessible){return -1;}
    }
    static AppMemoryPolicy.Sample readMemory(Context context,AccessPolicy.Row owner,Object session)throws Exception{
        PermissionControl.requireSession(context,session);PermissionControl.foreground(context);
        if(!owner.sameBuild(AccessStore.read(context,owner.pkg)))throw new IllegalStateException("Application changed");
        Shell.Result r=Shell.runNow("dumpsys","meminfo",owner.pkg);
        PermissionControl.requireSession(context,session);PermissionControl.foreground(context);
        if(!owner.sameBuild(AccessStore.read(context,owner.pkg)))throw new IllegalStateException("Application changed");
        PermissionControl.requireSession(context,session);
        if(!r.ok)throw new IllegalStateException(r.output);
        return AppMemoryPolicy.parse(r.output,owner.pkg);
    }
}
