package com.often591.modify;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.BiConsumer;
import static com.often591.modify.Desk.*;

final class HomeStrip {
    static ToolCatalog.Tool suggest(SharedPreferences prefs,boolean pro,int battery,long free,long total){
        String id=prefs.getString("pin2","");
        if(ToolCatalog.byName(id)!=null)return ToolCatalog.byName(id);
        if(pro&&battery>=0&&battery<18)return ToolCatalog.byName("MONITOR");
        if(total>0&&free<total/10)return ToolCatalog.byName("WORKBENCH");
        List<String> choices=new ArrayList<>();
        Set<String> stars=prefs.getStringSet("stars",Collections.emptySet());
        for(String key:prefs.getString("pinOrder","").split(","))if(stars.contains(key))choices.add(key);
        if(prefs.getBoolean("remember",true))Collections.addAll(choices,prefs.getString("recent","").split(","));
        for(String key:choices){
            ToolCatalog.Tool t=ToolCatalog.byName(key);
            if(t!=null&&(pro||!t.advanced))return t;
        }
        return ToolCatalog.byName("CONVERT");
    }
    static void fill(MainActivity a,LinearLayout box,SharedPreferences prefs,boolean pro,BiConsumer<ToolCatalog.Tool,View> launch){
        if(box.getChildCount()>0&&box.getChildAt(0).hasTransientState())return;
        StatFs disk=new StatFs(a.getFilesDir().getPath());
        ToolCatalog.Tool t=suggest(prefs,pro,a.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                disk.getAvailableBytes(),disk.getTotalBytes());
        if(box.getChildCount()>0&&Objects.equals(box.getTag(),t.module.name()+prefs.contains("pin2")))return;
        box.removeAllViews();box.setTag(t.module.name()+prefs.contains("pin2"));
        LinearLayout row=line(a,true);box.addView(row,lp(-1,-2));gap(box,10);
        LinearLayout quick=line(a,true);surface(quick,tint(a),17,false);pad(quick,10,10);
        quick.setTag("suggest."+t.module.name());quick.setOnClickListener(v->launch.accept(t,v));Motion.press(quick);
        quick.addView(ToolArtwork.badge(a,t,32),lp(dp(a,32),dp(a,32)));gap(quick,9);
        LinearLayout labels=line(a,false);
        labels.addView(label(a,a.getString(prefs.contains("pin2")?R.string.studio_pinned:R.string.studio_smart),12,blue(a),false));
        labels.addView(single(label(a,a.getString(t.title),15,ink(a),true)));
        quick.addView(labels,flex());row.addView(quick,flex());gap(row,8);
        TextView hub=label(a,a.getString(R.string.studio_studio)+"  ›",15,android.graphics.Color.WHITE,true);
        surface(hub,bright(a),17,false);hub.setTag("studio.open");hub.setGravity(Gravity.CENTER);
        hub.setMinHeight(dp(a,58));pad(hub,8,10);Motion.press(hub);
        hub.setOnClickListener(v->a.startActivityForResult(new Intent(a,StudioActivity.class),2000));
        row.addView(hub,new LinearLayout.LayoutParams(0,-1,.8f));
    }
}