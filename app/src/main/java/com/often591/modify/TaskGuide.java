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
    private int slot;
    private boolean returning;
    AlertDialog dialog;
    TaskGuide(Activity a,LinearLayout parent,Consumer<ToolCatalog.Tool> launch){
        this.a=a;this.launch=launch;
        prefs=a.getSharedPreferences("task_guide",0);
        titles=a.getResources().getStringArray(R.array.path_names);
        tips=a.getResources().getStringArray(R.array.path_tips);
        active=prefs.getInt("active",-1);
        slot=prefs.getInt("slot",0);
        done=prefs.getInt("done",0);
        read(prefs.getString("steps",""));
        if(steps.isEmpty()||active>=titles.length)active=-1;
        entry=Ui.button(parent,"",v->{if(active<0)choose();else detail();});
        entry.setTag("guide.start");Desk.secondary(entry);
        entry.setLayoutParams(Desk.lp(-2,Ui.dp(a,44)));entry.setMinWidth(0);entry.setMinimumWidth(0);
        entry.setTextSize(14);Desk.pad(entry,11,0);entry.setSingleLine(true);
        entry.setMaxWidth(Ui.dp(a,108));save();
    }
    private String custom(int index){return index==0?"custom":"custom"+index;}
    private String progressKey(int route,int index){return "checked_"+route+"_"+(route==ROUTES.length?index:0);}
    private String title(){
        return active==ROUTES.length?a.getString(R.string.guide_custom_slot,slot+1):titles[active];
    }
    private void open(ToolCatalog.Tool tool){
        returning=prefs.getBoolean("reopen",false);
        close();launch.accept(tool);
    }
    void resume(){
        if(!returning)return;
        returning=false;
        if(active>=0&&!a.isFinishing())detail();
    }
    void read(String order){
        steps.clear();
        for(String key:order.split(","))if(ToolCatalog.byName(key)!=null&&!steps.contains(key))steps.add(key);
    }
    void update(){
        entry.setText(active<0?a.getString(R.string.field_guide):a.getString(R.string.field_steps)+" "+Integer.bitCount(done)+"/"+steps.size());
        entry.setContentDescription(active<0?a.getString(R.string.path_start):
                a.getString(R.string.path_status,title(),Integer.bitCount(done),steps.size()));
    }
    void save(){
        SharedPreferences.Editor store=prefs.edit().putInt("active",active).putInt("slot",slot)
            .putInt("done",done).putString("steps",String.join(",",steps));
        if(active>=0)store.putInt(progressKey(active,slot),done);
        store.apply();
        update();
    }
    void close(){if(dialog!=null)dialog.dismiss();}
    void choose(){
        close();
        String[] names=Arrays.copyOf(titles,ROUTES.length+3);
        for(int i=0;i<names.length;i++){
            int which=i-ROUTES.length;
            String order=which<0?ROUTES[i]:prefs.getString(custom(which),"");
            if(which>=0)names[i]=a.getString(R.string.guide_custom_slot,which+1);
            int n=Integer.bitCount(prefs.getInt(progressKey(Math.min(i,ROUTES.length),which),0));
            if(!order.isEmpty())names[i]+="  ·  "+n+"/"+order.split(",").length;
        }
        dialog=new AlertDialog.Builder(a).setTitle(R.string.path_start).setItems(names,(d,i)->{
            int chosen=Math.max(0,i-ROUTES.length);
            String order=i<ROUTES.length?ROUTES[i]:prefs.getString(custom(chosen),"");
            if(order.isEmpty()){edit(chosen);return;}
            active=Math.min(i,ROUTES.length);slot=chosen;read(order);
            done=prefs.getInt(progressKey(active,slot),0)&((1<<steps.size())-1);
            save();detail();
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    void edit(int chosen){
        close();
        List<String> order=new ArrayList<>();
        String previous=prefs.getString(custom(chosen),"");
        for(String key:previous.split(","))if(ToolCatalog.byName(key)!=null)order.add(key);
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
                active=ROUTES.length;slot=chosen;
                done=remap(previous,prefs.getInt(progressKey(active,slot),0),order);
                read(String.join(",",order));
                prefs.edit().putString(custom(slot),String.join(",",order)).apply();save();detail();
            }).setNegativeButton(android.R.string.cancel,null).show();
        dialog.getButton(-1).setEnabled(!order.isEmpty());
    }
    static int remap(String previous,int bits,List<String> order){
        List<String> keys=Arrays.asList(previous.split(","));
        int kept=0;
        for(int i=0;i<order.size();i++){
            int old=keys.indexOf(order.get(i));
            if(old>=0&&(bits&(1<<old))!=0)kept|=1<<i;
        }
        return kept;
    }
    private ToolCatalog.Tool nextTool(){
        for(int i=0;i<steps.size();i++)if((done&(1<<i))==0)return ToolCatalog.byName(steps.get(i));
        return null;
    }
    void detail(){
        close();
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=Desk.line(a,false);scroll.addView(box);Desk.pad(box,20,8);
        Ui.text(box,a.getString(R.string.path_note),13);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(steps.size());bar.setProgress(Integer.bitCount(done));box.addView(bar);
        Button next=Ui.button(box,"",v->{ToolCatalog.Tool t=nextTool();if(t!=null)open(t);});
        Runnable updateNext=()->{
            ToolCatalog.Tool t=nextTool();
            next.setEnabled(t!=null);
            next.setText(t==null?a.getString(R.string.guide_complete):a.getString(R.string.guide_next,a.getString(t.title)));
        };
        updateNext.run();
        CheckBox reopen=new CheckBox(a);reopen.setText(R.string.guide_continue);
        reopen.setChecked(prefs.getBoolean("reopen",false));reopen.setTextColor(Desk.ink(a));box.addView(reopen);
        reopen.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("reopen",on).apply());
        int index=0;
        for(String key:steps){
            int number=++index,bit=1<<(number-1);
            ToolCatalog.Tool tool=ToolCatalog.byName(key);
            LinearLayout row=Desk.line(a,true);box.addView(row);
            CheckBox check=new CheckBox(a);check.setText(number+"  "+a.getString(tool.title));
            check.setChecked((done&bit)!=0);check.setTextColor(Desk.ink(a));row.addView(check,Desk.flex());
            check.setOnCheckedChangeListener((v,on)->{
                done=on?done|bit:done&~bit;save();bar.setProgress(Integer.bitCount(done),Motion.speed(a)>0);
                dialog.setTitle(entry.getContentDescription());
                updateNext.run();Motion.reveal(next,5,0);
            });
            Button go=Ui.button(row,a.getString(R.string.path_open),v->open(tool));
            go.setLayoutParams(Desk.lp(-2,-2));
            Ui.text(box,tips[tool.module.ordinal()],13);
        }
        Desk.secondary(Ui.button(box,a.getString(R.string.guide_switch),v->choose()));
        Desk.secondary(Ui.button(box,a.getString(R.string.guide_clear),v->
            new AlertDialog.Builder(a).setTitle(R.string.guide_reset).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(d,i)->{done=0;save();detail();}).show()));
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(entry.getContentDescription()).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setNeutralButton(R.string.path_exit,(d,i)->{
                active=-1;done=0;steps.clear();save();
            });
        if(active==ROUTES.length)b.setPositiveButton(R.string.path_edit,(d,i)->edit(slot));
        dialog=b.show();Motion.rows(box);
    }
}
