package com.often591.modify;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.provider.Settings;
import org.json.*;
import java.util.*;

final class PlanAlerts {
    static final int CHANGE=8,FAILURE=16,DUPLICATE=32,ARCHIVE=64;
    static final int ALERTS=CHANGE|FAILURE|DUPLICATE;
    static final String CHANNEL="workflow_events";
    private static final int BASE=23600;
    static boolean enabled(Context c){
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    static void request(Activity a){
        if(Build.VERSION.SDK_INT>=33&&a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},230);
            return;
        }
        try{
            a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName()));
        }catch(RuntimeException denied){android.widget.Toast.makeText(a,R.string.field_alerts_off,android.widget.Toast.LENGTH_LONG).show();}
    }
    static int events(int options,int failed,int changed,int duplicate){
        return options&((failed>0?FAILURE:0)|(changed>0?CHANGE:0)|(duplicate>0?DUPLICATE:0));
    }
    static void clear(Context c,int slot){
        try{c.getSystemService(NotificationManager.class).cancel(BASE+slot);}catch(RuntimeException ignored){}
    }
    static void notifyResult(Context c,int slot,JSONObject plan){
        int options=plan.optInt("options");
        if((options&ALERTS)==0)return;
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
        try{
            boolean failure="FAILED".equals(plan.optString("state"));
            int failed=0,changed=0,dups=0;
            if(!failure)for(BatchFlow.Row row:PlanService.read(plan)){
                if(!row.ok())failed++;
                if("CHANGED".equals(row.status))changed++;
                if(row.duplicate>0)dups++;
            }
            if(events(options,failure?1:failed,changed,dups)==0||!enabled(c))return;
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,c.getString(R.string.field_alerts),NotificationManager.IMPORTANCE_DEFAULT));
            Intent intent=new Intent(c,StudioActivity.class).putExtra("reportSlot",slot)
                .putExtra("reportTime",failure?-1L:plan.optLong("time"));
            PendingIntent pending=PendingIntent.getActivity(c,BASE+slot,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            String text=failure?c.getString(R.string.studio_failedstate):"Δ "+changed+"   ·   ≡ "+dups+"   ·   × "+failed;
            Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle(c.getString(R.string.field_alerts)+"  #"+(slot+1)).setContentText(text)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(pending).setAutoCancel(true).build();
            nm.notify(BASE+slot,n);
        }catch(RuntimeException ignored){/* A denied alert never invalidates the report. */}
    }
    static void remember(JSONObject plan)throws JSONException{
        if((plan.optInt("options")&ARCHIVE)==0||!plan.has("rows")||!plan.has("time"))return;
        JSONArray previous=plan.optJSONArray("past"),next=new JSONArray();
        next.put(new JSONObject().put("time",plan.optLong("time")).put("rows",plan.getJSONArray("rows")));
        if(previous!=null)for(int i=0;i<Math.min(2,previous.length());i++)next.put(previous.get(i));
        plan.put("past",next);
    }
    static int[] compare(List<BatchFlow.Row> older,List<BatchFlow.Row> latest){
        int counted=0,changed=0;
        for(int i=0;i<Math.min(older.size(),latest.size());i++){
            BatchFlow.Row a=older.get(i),b=latest.get(i);
            if(!a.ok()||!b.ok())continue;
            counted++;if(!a.sha.equals(b.sha))changed++;
        }
        return new int[]{counted,changed,Math.max(older.size(),latest.size())-counted};
    }
    static void browse(StudioActivity a,JSONObject plan){
        JSONArray history=plan.optJSONArray("past");
        if(history==null||history.length()==0)return;
        List<String> labels=new ArrayList<>();
        for(int i=0;i<history.length();i++)labels.add("#"+(i+1)+"   "+new Date(history.optJSONObject(i).optLong("time")));
        SearchPicker.show(a,R.string.field_past,labels,i->{
            JSONObject old=history.optJSONObject(i);
            List<BatchFlow.Row> rows=PlanService.read(old);
            int[] diff=compare(rows,PlanService.read(plan));
            StringBuilder text=new StringBuilder(a.getString(R.string.field_versus)).append("\n")
                .append(a.getString(R.string.field_inspected)).append("  ").append(diff[0]).append("   Δ ").append(diff[1])
                .append("\n").append(a.getString(R.string.field_skipped)).append("  ").append(diff[2]);
            int n=0;
            for(BatchFlow.Row row:rows)text.append("\n\n#").append(++n).append("  ").append(row.name)
                .append("\n").append(row.status).append(row.ok()?"  "+row.bytes+" B":"");
            long at=old.optLong("time");
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(labels.get(i)).setMessage(text)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton("HTML",(d,w)->a.export("Modify-"+at+".html","text/html",BatchFlow.report(plan.optString("title"),at,rows)))
                .setNeutralButton("CSV",(d,w)->a.export("Modify-"+at+".csv","text/csv",BatchFlow.csv(rows))).create();
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        });
    }
}