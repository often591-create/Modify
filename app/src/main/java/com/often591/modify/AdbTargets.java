package com.often591.modify;

import android.app.*;
import android.content.*;
import android.widget.*;
import org.json.*;
import java.util.*;

final class AdbTargets {
    static void attach(Activity a,LinearLayout page,EditText host,EditText port){
        SharedPreferences p=a.getSharedPreferences("adbTargets",0);
        Desk.secondary(Ui.button(page,a.getString(R.string.studio_devices),v->{
            List<String> labels=new ArrayList<>();
            List<JSONObject> saved=new ArrayList<>();
            for(Object raw:p.getAll().values()){
                try{
                    JSONObject o=new JSONObject((String)raw);
                    if(!AdbHostPolicy.isPrivate(o.getString("host"))||AdbHostPolicy.port(o.getString("port"))<0)continue;
                    saved.add(o);
                }catch(Exception ignored){}
            }
            saved.sort(Comparator.comparing(o->o.optString("name")));
            for(JSONObject o:saved)labels.add(o.optString("name")+"\n"+o.optString("host")+":"+o.optString("port"));
            LinearLayout form=Desk.line(a,false);Desk.pad(form,16,6);
            Ui.text(form,a.getString(R.string.studio_targets),14);
            EditText name=new EditText(a);name.setSingleLine();name.setHint(R.string.studio_alias);form.addView(name);
            ListView list=new ListView(a);
            list.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_list_item_1,labels));
            form.addView(list,Desk.lp(-1,Desk.dp(a,Math.min(240,saved.size()*78))));
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.studio_devices).setView(form)
                .setPositiveButton(R.string.studio_address,null).setNegativeButton(android.R.string.cancel,null).show();
            dialog.getButton(-1).setOnClickListener(save->{
                String ip=host.getText().toString().trim(),label=BenchPolicy.clean(name.getText().toString());
                int n=AdbHostPolicy.port(port.getText().toString());
                if(!AdbHostPolicy.isPrivate(ip)){name.setError(a.getString(R.string.ad_bad_host));return;}
                if(n<0){name.setError(a.getString(R.string.ad_bad_port));return;}
                String key=ip+":"+n;
                if(label.isEmpty()||label.length()>40||(!p.contains(key)&&saved.size()>=12)){
                    name.setError(a.getString(R.string.studio_targets));return;
                }
                try{
                    JSONObject data=new JSONObject().put("name",label).put("host",ip).put("port",String.valueOf(n));
                    p.edit().putString(key,data.toString()).apply();dialog.dismiss();
                    Toast.makeText(a,R.string.studio_saved,Toast.LENGTH_SHORT).show();
                }catch(JSONException e){name.setError(a.getString(R.string.studio_failed));}
            });
            list.setOnItemClickListener((parent,row,index,id)->{
                JSONObject o=saved.get(index);
                new AlertDialog.Builder(a).setTitle(o.optString("name")).setMessage(labels.get(index))
                    .setPositiveButton(R.string.studio_apply,(d,w)->{
                        host.setText(o.optString("host"));port.setText(o.optString("port"));dialog.dismiss();
                    }).setNeutralButton(R.string.studio_delete,(d,w)->{
                        p.edit().remove(o.optString("host")+":"+o.optString("port")).apply();dialog.dismiss();
                    }).setNegativeButton(android.R.string.cancel,null).show();
            });
        }));
    }
}