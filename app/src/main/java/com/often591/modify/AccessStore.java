package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Private opt-in baseline. Never use a saved observation to authorize a write. */
final class AccessStore {
    static final class Sample {
        final Map<String,AccessPolicy.Row> current=new LinkedHashMap<>(),baseline=new LinkedHashMap<>();
        long time,sampled;
        int skipped;
        boolean broken;
    }
    private AccessStore(){}
    static AccessPolicy.Row describe(PackageManager pm,PackageInfo p,boolean loadName){
        return describe(pm,p,loadName,false);
    }
    static AccessPolicy.Row describe(PackageManager pm,PackageInfo p,boolean loadName,boolean special){
        ApplicationInfo app=p.applicationInfo;
        if(app==null||(app.flags&ApplicationInfo.FLAG_INSTALLED)==0||!AccessPolicy.validPackage(p.packageName))return null;
        String label=p.packageName;
        long declared=0,known=0,granted=0;
        Set<Integer> seen=new HashSet<>();
        if(p.requestedPermissions!=null)for(int i=0;i<p.requestedPermissions.length;i++){
            int n=AccessPolicy.index(p.requestedPermissions[i]);
            if(n<0)continue;
            long bit=1L<<n;declared|=bit;
            if(!seen.add(n)){known&=~bit;granted&=~bit;continue;}
            if(p.requestedPermissionsFlags==null||i>=p.requestedPermissionsFlags.length)continue;
            known|=bit;
            if((p.requestedPermissionsFlags[i]&PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0)granted|=bit;
        }
        if(loadName&&(special||declared!=0))try{
            String safe=AccessPolicy.cleanLabel(app.loadLabel(pm).toString());
            if(!safe.isEmpty())label=safe;
        }catch(RuntimeException ignored){}
        return new AccessPolicy.Row(p.packageName,label,app.uid,app.targetSdkVersion,
                (app.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0,
                p.firstInstallTime,p.lastUpdateTime,declared,known,granted);
    }
    static AccessPolicy.Row read(Context app,String pkg)throws PackageManager.NameNotFoundException{
        PackageManager pm=app.getPackageManager();
        AccessPolicy.Row r=describe(pm,pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS),false);
        if(r==null||!pkg.equals(r.pkg))throw new PackageManager.NameNotFoundException(pkg);
        return r;
    }
    private static SharedPreferences prefs(Context app){return app.getSharedPreferences("permission.baseline.v1",Context.MODE_PRIVATE);}
    static Sample scan(Context app){
        PackageManager pm=app.getPackageManager();
        Sample s=new Sample();
        for(PackageInfo p:pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)){
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException();
            try{
                AccessPolicy.Row r=describe(pm,p,true);
                if(r==null){s.skipped++;continue;}
                s.current.put(r.pkg,r);
            }catch(RuntimeException bad){s.skipped++;}
        }
        if(!s.current.containsKey(app.getPackageName()))throw new IllegalStateException();
        s.sampled=System.currentTimeMillis();
        try{
            SharedPreferences pref=prefs(app);
            s.time=pref.getLong("at",0);
            if(s.time>0){
                Set<String> values=pref.getStringSet("rows",null);
                if(values==null||values.isEmpty())throw new IllegalStateException();
                for(String raw:values){
                    AccessPolicy.Row row=AccessPolicy.Row.decode(raw);
                    if(s.baseline.put(row.pkg,row)!=null)throw new IllegalStateException();
                }
            }
        }catch(RuntimeException corrupt){s.broken=true;s.time=0;s.baseline.clear();}
        return s;
    }
    static boolean store(Context app,Sample s){
        if(s==null)return prefs(app).edit().clear().commit();
        if(s.skipped!=0||s.current.isEmpty())return false;
        Set<String> rows=new HashSet<>();
        for(AccessPolicy.Row r:s.current.values())rows.add(r.encode());
        return prefs(app).edit().putLong("at",s.sampled).putStringSet("rows",rows).commit();
    }
    static final class Pair {
        final AccessPolicy.Row before,now,row;
        final List<Integer> changes;
        final boolean tracking;
        Pair(AccessPolicy.Row before,AccessPolicy.Row now,boolean tracking){
            this.before=before;this.now=now;this.row=now==null?before:now;
            this.tracking=tracking;changes=AccessPolicy.changed(before,now,tracking);
        }
        boolean matches(int permission,boolean grantedOnly,boolean changedOnly){
            if(permission<0){
                if(grantedOnly&&(now==null||now.granted==0))return false;
                return changedOnly?!changes.isEmpty():row.declared!=0||!changes.isEmpty();
            }
            if(grantedOnly&&(now==null||!now.granted(permission)))return false;
            if(changedOnly)return changes.contains(permission);
            return row.has(permission)||changes.contains(permission);
        }
    }
    static List<Pair> pairs(Sample sample){
        ArrayList<Pair> pairs=new ArrayList<>();
        for(AccessPolicy.Row row:sample.current.values()){
            AccessPolicy.Row old=sample.baseline.get(row.pkg);
            if(row.declared!=0||old!=null&&old.declared!=0)pairs.add(new Pair(old,row,sample.time>0));
        }
        for(AccessPolicy.Row old:sample.baseline.values())
            if(!sample.current.containsKey(old.pkg)&&old.declared!=0)pairs.add(new Pair(old,null,true));
        pairs.sort((a,b)->{
            int c=Boolean.compare(!a.changes.isEmpty(),!b.changes.isEmpty());
            if(c!=0)return -c;
            c=Integer.compare(Long.bitCount(b.row.granted),Long.bitCount(a.row.granted));
            return c!=0?c:a.row.label.compareToIgnoreCase(b.row.label);
        });
        return pairs;
    }
    static void export(Context app,Uri uri,List<Pair> pairs,int filter,boolean grants,boolean changes)throws IOException{
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException();
        try(OutputStream raw=app.getContentResolver().openOutputStream(uri,"wt")){
            if(raw==null)throw new IOException();
            try(BufferedWriter out=new BufferedWriter(new OutputStreamWriter(raw,StandardCharsets.UTF_8))){
                out.write("package,uid,target_sdk,source,permission,grant,change\r\n");
                for(Pair pair:pairs)for(int i=0;i<AccessPolicy.NAMES.length;i++){
                    if(filter>=0&&i!=filter||!pair.matches(i,grants,changes))continue;
                    out.write(AccessPolicy.csv(pair.before,pair.now,i,pair.tracking));
                }
            }
        }
    }
}
