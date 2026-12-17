package com.often591.modify;

import android.app.*;
import android.content.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;
import com.often591.modify.ToolCatalog.Tool;

final class ToolProfiles {
    private static final Map<Class<?>,Module> pages=new HashMap<>();
    static {for(Module module:Module.values())pages.put(module.screen(),module);}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("home",0);}
    private static String key(Module m,String field){return "tool."+m.name()+"."+field;}
    static int choice(Context c,String field,int fallback){
        SharedPreferences p=prefs(c);
        int global=p.getInt(field,fallback);
        Module m=pages.get(c.getClass());
        return m==null?global:p.getInt(key(m,field),global);
    }
    static String[] styles(Context c){
        List<String> names=new ArrayList<>(Arrays.asList(c.getResources().getStringArray(R.array.path_styles)));
        Collections.addAll(names,c.getResources().getStringArray(R.array.profile_more));
        return names.toArray(new String[0]);
    }
    static Tool bound(Context c,int slot){
        String name=prefs(c).getString("slot."+slot,"");
        for(Tool t:ToolCatalog.ALL)if(t.module.name().equals(name))return t;
        return null;
    }
    static int slot(Context c,Tool t){
        for(int i=1;i<=9;i++)if(bound(c,i)==t)return i;
        return 0;
    }
    static void show(Activity a){
        List<String> rows=new ArrayList<>();
        for(Tool t:ToolCatalog.ALL){
            int n=slot(a,t),style=prefs(a).getInt(key(t.module,"style"),-1);
            int speed=prefs(a).getInt(key(t.module,"motion"),-1);
            String label=a.getString(t.title)+(n==0?"":"   Ctrl + "+n);
            if(style>=0)label+=" · "+styles(a)[style];
            if(speed>=0)label+=" · "+a.getResources().getStringArray(R.array.exp_choices)[speed];
            rows.add(label);
        }
        SearchPicker.show(a,R.string.profile_title,rows,i->edit(a,ToolCatalog.ALL[i]));
    }
    private static Spinner spinner(Activity a,LinearLayout box,String[] choices,int selection,int hint){
        List<String> names=new ArrayList<>();names.add(a.getString(hint));Collections.addAll(names,choices);
        Spinner s=new Spinner(a);box.addView(s);
        s.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,names));
        s.setSelection(selection);return s;
    }
    private static void edit(Activity a,Tool t){
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=line(a,false);pad(box,16,8);scroll.addView(box);
        Ui.text(box,a.getString(R.string.profile_help),13);
        SharedPreferences p=prefs(a);
        String motion=key(t.module,"motion"),style=key(t.module,"style");
        Ui.section(box,a.getString(R.string.exp_speed));
        Spinner speed=spinner(a,box,a.getResources().getStringArray(R.array.exp_choices),p.getInt(motion,-1)+1,R.string.profile_global);
        Ui.section(box,a.getString(R.string.path_style));
        Spinner effect=spinner(a,box,styles(a),p.getInt(style,-1)+1,R.string.profile_global);
        Button sample=Ui.button(box,a.getString(t.title)+"   ▶",v->{
            int s=speed.getSelectedItemPosition()-1,e=effect.getSelectedItemPosition()-1;
            Motion.enter(v,e<0?p.getInt("style",0):e,s<0?p.getInt("motion",1):s);
        });
        sample.setTag("profiles.preview");
        String[] slots=new String[9];
        int previous=slot(a,t);
        for(int i=1;i<=9;i++){
            Tool assigned=bound(a,i);
            slots[i-1]="Ctrl + "+i+(assigned==null?"":" · "+a.getString(assigned.title));
        }
        Spinner binding=spinner(a,box,slots,previous,R.string.profile_unbound);
        new AlertDialog.Builder(a).setTitle(t.title).setView(scroll).setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton(R.string.profile_reset,(d,w)->{
                SharedPreferences.Editor change=p.edit().remove(motion).remove(style);
                if(previous>0)change.remove("slot."+previous);
                change.apply();show(a);
            }).setPositiveButton(android.R.string.ok,(d,w)->{
                int n=binding.getSelectedItemPosition(),s=speed.getSelectedItemPosition()-1,e=effect.getSelectedItemPosition()-1;
                SharedPreferences.Editor change=p.edit().remove(motion).remove(style);
                if(s>=0)change.putInt(motion,s);
                if(e>=0)change.putInt(style,e);
                if(previous>0)change.remove("slot."+previous);
                if(n>0)change.putString("slot."+n,t.module.name());
                Tool other=n>0?bound(a,n):null;
                if(other!=null&&other!=t)new AlertDialog.Builder(a).setTitle("Ctrl + "+n)
                    .setMessage(a.getString(other.title)+" → "+a.getString(t.title))
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(android.R.string.ok,(c,j)->{change.apply();show(a);}).show();
                else {change.apply();show(a);}
            }).show();
        Motion.rows(box);
    }
}
