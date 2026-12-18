package com.often591.modify;

import android.app.*;
import android.content.SharedPreferences;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

/** A fixed number of standard-mode slots, independent of the favorites list. */
final class HomeShortcuts {
    static final String KEY="daily22";
    static List<Module> read(SharedPreferences prefs){
        List<Module> out=new ArrayList<>();
        for(String name:prefs.getString(KEY,"").split(",")){
            ToolCatalog.Tool t=ToolCatalog.byName(name);
            if(t!=null&&!t.advanced&&!out.contains(t.module))out.add(t.module);
            if(out.size()==Welcome.DAILY.length)return out;
        }
        return new ArrayList<>(Arrays.asList(Welcome.DAILY));
    }
    private final Activity a;
    private final List<Module> draft;
    private final LinearLayout rows;
    private AlertDialog picker;
    HomeShortcuts(Activity a,SharedPreferences prefs){
        this.a=a;draft=read(prefs);rows=line(a,false);
    }
    AlertDialog.Builder edit(SharedPreferences prefs,Runnable changed){
        ScrollView scroll=new ScrollView(a);scroll.addView(rows);pad(rows,18,6);draw();
        return new AlertDialog.Builder(a).setTitle(R.string.start_shortcuts).setView(scroll)
            .setOnDismissListener(d->{if(picker!=null)picker.dismiss();})
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,k)->{
                List<String> ids=new ArrayList<>();
                for(Module m:draft)ids.add(m.name());
                prefs.edit().putString(KEY,String.join(",",ids)).apply();
                changed.run();
            });
    }
    private void draw(){
        rows.removeAllViews();
        Ui.text(rows,a.getString(R.string.start_which),14);
        for(int i=0;i<draft.size();i++){
            int at=i;
            ToolCatalog.Tool t=ToolCatalog.byName(draft.get(i).name());
            gap(rows,7);LinearLayout row=line(a,true);
            surface(row,paper(a),14,true);pad(row,10,9);
            row.addView(ToolArtwork.badge(a,t,34),lp(dp(a,34),dp(a,34)));gap(row,10);
            row.addView(label(a,a.getString(t.title),15,ink(a),true),flex());
            row.addView(label(a,"›",21,blue(a),true));
            row.setTag("daily."+at);row.setOnClickListener(v->pick(at));Motion.press(row);
            rows.addView(row,lp(-1,-2));
        }
        secondary(Ui.button(rows,a.getString(R.string.start_restore),v->{
            draft.clear();Collections.addAll(draft,Welcome.DAILY);draw();
        }));
    }
    private void pick(int at){
        List<Module> ids=new ArrayList<>();List<String> names=new ArrayList<>();
        for(ToolCatalog.Tool tool:ToolCatalog.ALL)if(!tool.advanced&&tool.module!=draft.get(at)){
            ids.add(tool.module);
            int other=draft.indexOf(tool.module);
            names.add(a.getString(tool.title)+(other<0?"":"   ⇄  "+(other+1)));
        }
        picker=new AlertDialog.Builder(a).setTitle(R.string.start_replace)
            .setItems(names.toArray(new String[0]),(d,i)->{
                int existing=draft.indexOf(ids.get(i));
                if(existing<0)draft.set(at,ids.get(i));else Collections.swap(draft,at,existing);
                draw();
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
}