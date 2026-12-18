package com.often591.modify;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.provider.Settings;
import android.os.*;
import android.widget.*;
import java.util.*;
import org.json.*;

final class SystemReview {
    static final String[] GLOBAL={"window_animation_scale","transition_animation_scale","animator_duration_scale","low_power","airplane_mode_on","stay_on_while_plugged_in"};
    static final String[] SYSTEM={"screen_brightness","screen_brightness_mode","screen_off_timeout","accelerometer_rotation","font_scale"};
    static Map<String,String> state(Context c){
        Map<String,String> data=new TreeMap<>();
        for(boolean global:new boolean[]{true,false})for(String key:global?GLOBAL:SYSTEM){
            String v=null;
            try{v=global?Settings.Global.getString(c.getContentResolver(),key):Settings.System.getString(c.getContentResolver(),key);}
            catch(RuntimeException unavailable){}
            data.put(key,v==null?"—":v);
        }
        Object session=Shell.connectionIdentity();
        if(session!=null&&PulseBoard.prefs(c).getBoolean("pro",false)){
            for(String key:new String[]{"density","size"}){
                Shell.Result result=Shell.runNow("wm",key);
                if(result.ok&&Shell.connectionIdentity()==session)data.put("wm "+key,result.output.trim());
            }
        }
        return data;
    }
    static void open(StudioActivity a){
        Shell.background(()->{
            long captured=System.currentTimeMillis();
            Map<String,String> now=state(a);
            SharedPreferences p=a.getSharedPreferences("system2",0);
            Map<String,?> before=p.getAll();
            List<String> tracked=new ArrayList<>(),ids=new ArrayList<>();
            if(a.prefs.getBoolean("pro",false)&&p.contains("when")){
                try{
                    JSONArray log=ChangeLog.all(a);
                    for(int i=log.length()-1;i>=0;i--){
                        JSONObject row=log.optJSONObject(i);
                        if(row==null||row.optLong("time")<p.getLong("when",0)||row.optString("id").isEmpty())continue;
                        tracked.add(new Date(row.optLong("time"))+"  ·  "+row.optString("state")+"\n"+
                            row.optString("title")+"\n"+row.optString("package"));
                        ids.add(row.optString("id"));
                    }
                }catch(RuntimeException unavailable){tracked.clear();ids.clear();}
            }
            List<String> all=new ArrayList<>(),diff=new ArrayList<>();
            for(String key:now.keySet()){
                String current=now.get(key);
                Object was=before.get(key);
                String item=key+"\n"+(was==null?"":was+"  →  ")+current;
                all.add(item);
                if(was!=null&&!was.equals(current)&&!"—".equals(was)&&!"—".equals(current))diff.add(item);
            }
            Shell.ui(()->{
                if(a.isDestroyed()||a.isFinishing())return;
                ScrollView scroll=new ScrollView(a);LinearLayout page=Desk.line(a,false);scroll.addView(page);Desk.pad(page,16,8);
                a.note(page,R.string.studio_safety);
                if(before.containsKey("when"))Ui.text(page,new Date(p.getLong("when",0)).toString(),14);
                if(!tracked.isEmpty()){
                    a.note(page,R.string.studio_verify);
                    a.button(page,R.string.studio_since,()->SearchPicker.show(a,R.string.studio_since,tracked,i->{
                        if(a.prefs.getBoolean("pro",false))a.startActivity(new Intent(a,ModuleActivity.class)
                            .putExtra("module","HISTORY").putExtra("review.id",ids.get(i)));
                    }));
                }
                Ui.text(page,"Δ "+diff.size()+" / "+all.size(),15);
                CheckBox filter=new CheckBox(a);filter.setText(R.string.studio_compare);page.addView(filter);
                TextView values=Ui.text(page,String.join("\n\n",all),14);values.setTextIsSelectable(true);
                filter.setOnCheckedChangeListener((v,only)->values.setText(only&&diff.isEmpty()?a.getString(R.string.depth_none):
                    String.join("\n\n",only?diff:all)));
                new AlertDialog.Builder(a).setTitle(R.string.studio_snap).setView(scroll)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setNeutralButton(R.string.studio_restore,(d,w)->a.jump("HISTORY"))
                    .setPositiveButton(R.string.studio_capture,(d,w)->{
                        SharedPreferences.Editor e=p.edit().clear().putLong("when",captured);
                        now.forEach(e::putString);e.apply();a.toast(R.string.studio_saved);
                    }).show();
            });
        });
    }
    static void audit(StudioActivity a){
        if(!a.prefs.getBoolean("pro",false)){a.toast(R.string.studio_prohint);return;}
        PackageManager pm=a.getPackageManager();
        Shell.background(()->{
            List<String> labels=new ArrayList<>(),packages=new ArrayList<>();
            try{
                for(ApplicationInfo info:pm.getInstalledApplications(0)){
                    if(info.uid/100000!=android.os.Process.myUid()/100000)continue;
                    packages.add(info.packageName);
                    labels.add(BenchPolicy.clean(String.valueOf(info.loadLabel(pm)))+"\n"+info.packageName+"\nUID "+info.uid+" · SDK "+info.targetSdkVersion);
                }
            }catch(RuntimeException ignored){}
            Shell.ui(()->{
                if(a.isDestroyed()||a.isFinishing())return;
                if(labels.isEmpty()){a.toast(R.string.studio_unavailable);return;}
                SearchPicker.show(a,R.string.studio_audit,labels,i->inspect(a,packages.get(i)));
            });
        });
    }
    static void inspect(StudioActivity a,String pkg){
        Object identity=Shell.connectionIdentity();
        Shell.background(()->{
            StringBuilder result=new StringBuilder(pkg);
            try{
                PackageInfo info=a.getPackageManager().getPackageInfo(pkg,PackageManager.GET_PERMISSIONS);
                int granted=0;
                StringBuilder names=new StringBuilder();
                int n=info.requestedPermissions==null?0:info.requestedPermissions.length;
                for(int i=0;i<n;i++){
                    boolean known=info.requestedPermissionsFlags!=null&&info.requestedPermissionsFlags.length>i;
                    boolean yes=known&&(info.requestedPermissionsFlags[i]&PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0;
                    if(yes)granted++;
                    names.append(!known?"? ":yes?"✓ ":"× ").append(info.requestedPermissions[i]).append('\n');
                }
                result.append("\nUID ").append(info.applicationInfo.uid).append(" · SDK ").append(info.applicationInfo.targetSdkVersion);
                result.append("\n\n").append(a.getString(R.string.studio_apphealth)).append("\n\n").append(BackgroundPolicy.OP).append("\n");
                if(identity!=null&&a.prefs.getBoolean("pro",false)&&info.applicationInfo.uid<100000&&android.os.Process.myUid()<100000){
                    Shell.Result r=Shell.runNow("cmd","appops","get","--user","0",pkg,BackgroundPolicy.OP);
                    AppOpPolicy.Observation op=r.ok?BackgroundPolicy.parse(r.output):AppOpPolicy.UNKNOWN;
                    if(identity==Shell.connectionIdentity())result.append(op.source).append("  ").append(op.mode==null?"—":op.mode);
                    else result.append("—");
                    if(identity==Shell.connectionIdentity()){
                        result.append("\n\n").append(a.getString(R.string.field_ops)).append("\n");
                        for(String opName:new String[]{"RUN_ANY_IN_BACKGROUND","RUN_IN_BACKGROUND","CAMERA","RECORD_AUDIO","FINE_LOCATION"}){
                            if(identity!=Shell.connectionIdentity()||!a.prefs.getBoolean("pro",false))break;
                            Shell.Result entry=opName.equals(BackgroundPolicy.OP)?r:Shell.runNow("cmd","appops","get","--user","0",pkg,opName);
                            if(identity!=Shell.connectionIdentity())break;
                            result.append("\n").append(opName).append("\n").append(entry.ok?MonitorData.bounded(entry.output,500):"—").append("\n");
                        }
                    }
                }else result.append("— · Shizuku");
                result.append("\n\n✓ ").append(granted).append(" / ").append(n).append("\n\n").append(names);
            }catch(Exception error){result.append("\n").append(a.getString(R.string.studio_unavailable));}
            Shell.ui(()->{
                if(a.isDestroyed()||a.isFinishing())return;
                new AlertDialog.Builder(a).setTitle(R.string.studio_audit).setMessage(result)
                    .setPositiveButton(R.string.desk_capabilities,(d,n)->a.jump("CAPABILITIES"))
                    .setNeutralButton(R.string.desk_apps,(d,n)->a.jump("APPS")).setNegativeButton(android.R.string.cancel,null).show();
            });
        });
    }
}