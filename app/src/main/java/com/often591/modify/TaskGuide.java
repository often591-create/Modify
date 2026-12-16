package com.often591.modify;

import android.app.*;
import android.content.SharedPreferences;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

final class TaskGuide {
    private static final String[] ROUTES={
        "BUG_REPORT,MONITOR,APPS,HISTORY","WORKBENCH,INTEGRITY,INSTALL",
        "CAPABILITIES,APPS,PRELOADED,HISTORY","WORKBENCH,FILES,RECYCLE",
        "NETWORK,DOWNLOAD,BLUETOOTH","PHOTO_GRADE,WORKBENCH,CONVERT","TV_REMOTE,CLOCK"
    };
    final Activity a;
    final SharedPreferences prefs;
    final Button entry;
    final Consumer<ToolCatalog.Tool> launch;
    final String[] titles,tips;
    final List<String> steps=new ArrayList<>();
    int active,done;
    AlertDialog dialog;
    TaskGuide(Activity a,LinearLayout parent,Consumer<ToolCatalog.Tool> launch){
        this.a=a;this.launch=launch;
        prefs=a.getSharedPreferences("task_guide",0);
        titles=a.getResources().getStringArray(R.array.path_names);
        tips=a.getResources().getStringArray(R.array.path_tips);
        active=prefs.getInt("active",-1);
        done=prefs.getInt("done",0);
        read(prefs.getString("steps",""));
        if(steps.isEmpty()||active>=titles.length)active=-1;
        entry=Ui.button(parent,"",v->{if(active<0)choose();else detail();});
        entry.setTag("guide.start");Desk.secondary(entry);update();
    }
    void read(String order){
        steps.clear();
        for(String key:order.split(","))if(ToolCatalog.byName(key)!=null&&!steps.contains(key))steps.add(key);
    }
    void update(){
        entry.setText(active<0?a.getString(R.string.path_start):
                a.getString(R.string.path_status,titles[active],Integer.bitCount(done),steps.size()));
    }
    void save(){
        prefs.edit().putInt("active",active).putInt("done",done).putString("steps",String.join(",",steps)).apply();
        update();
    }
    void close(){if(dialog!=null)dialog.dismiss();}
    void choose(){
        close();
        dialog=new AlertDialog.Builder(a).setTitle(R.string.path_start).setItems(titles,(d,i)->{
            if(i==ROUTES.length){edit();return;}
            active=i;done=0;read(ROUTES[i]);save();detail();
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    void edit(){
        close();
        List<String> order=new ArrayList<>();
        for(String key:prefs.getString("custom","").split(","))if(ToolCatalog.byName(key)!=null)order.add(key);
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=Desk.line(a,false);scroll.addView(box);Desk.pad(box,20,8);
        List<Button> buttons=new ArrayList<>();
        Runnable refresh=()->{
            for(int i=0;i<buttons.size();i++){
                Module tool=Module.values()[i];
                int pos=order.indexOf(tool.name());
                buttons.get(i).setText((pos<0?"":(pos+1)+"  ·  ")+tool.title(a));
                buttons.get(i).setTextColor(pos<0?Desk.ink(a):Desk.blue(a));
            }
        };
        for(Module tool:Module.values()){
            Button b=Ui.button(box,"",v->{
                if(!order.remove(tool.name()))order.add(tool.name());
                refresh.run();dialog.getButton(-1).setEnabled(!order.isEmpty());
            });
            Desk.secondary(b);buttons.add(b);
        }
        refresh.run();
        dialog=new AlertDialog.Builder(a).setTitle(R.string.path_custom).setView(scroll)
            .setPositiveButton(android.R.string.ok,(d,i)->{
                active=ROUTES.length;done=0;read(String.join(",",order));
                prefs.edit().putString("custom",String.join(",",order)).apply();save();detail();
            }).setNegativeButton(android.R.string.cancel,null).show();
        dialog.getButton(-1).setEnabled(!order.isEmpty());
    }
    void detail(){
        close();
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=Desk.line(a,false);scroll.addView(box);Desk.pad(box,20,8);
        Ui.text(box,a.getString(R.string.path_note),13);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(steps.size());bar.setProgress(Integer.bitCount(done));box.addView(bar);
        int index=0;
        for(String key:steps){
            int number=++index,bit=1<<(number-1);
            ToolCatalog.Tool tool=ToolCatalog.byName(key);
            LinearLayout row=Desk.line(a,true);box.addView(row);
            CheckBox check=new CheckBox(a);check.setText(number+"  "+a.getString(tool.title));
            check.setChecked((done&bit)!=0);check.setTextColor(Desk.ink(a));row.addView(check,Desk.flex());
            check.setOnCheckedChangeListener((v,on)->{
                done=on?done|bit:done&~bit;save();bar.setProgress(Integer.bitCount(done),Motion.speed(a)>0);
                dialog.setTitle(entry.getText());
            });
            Button go=Ui.button(row,a.getString(R.string.path_open),v->{close();launch.accept(tool);});
            go.setLayoutParams(Desk.lp(-2,-2));
            Ui.text(box,tips[tool.module.ordinal()],13);
        }
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(entry.getText()).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setNeutralButton(R.string.path_exit,(d,i)->{
                active=-1;done=0;steps.clear();save();
            });
        if(active==ROUTES.length)b.setPositiveButton(R.string.path_edit,(d,i)->edit());
        dialog=b.show();Motion.rows(box);
    }
}
