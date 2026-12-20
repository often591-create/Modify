package com.often591.modify;

import android.app.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

final class PermissionMatrix {
    private final Activity a;
    private final String[] names,states;
    private final List<AccessPolicy.Row> source=new ArrayList<>(),hits=new ArrayList<>();
    private long mask=3,excluded;
    private CheckBox strict;
    private Button veto;
    private Button pick,browse,compare;
    private CheckBox all;
    private Spinner mode;
    PermissionMatrix(Activity activity,String[] labels,List<AccessStore.Pair> visible){
        a=activity;names=labels;
        states=a.getResources().getStringArray(R.array.matrix_states);
        for(AccessStore.Pair pair:visible)if(pair.now!=null)source.add(pair.now);
    }
    void show(){
        ScrollView scroll=new ScrollView(a);
        LinearLayout sheet=line(a,false);scroll.addView(sheet);pad(sheet,16,6);
        Ui.text(sheet,a.getString(R.string.matrix_note),14);
        mode=new Spinner(a);
        mode.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,
                a.getResources().getStringArray(R.array.matrix_modes)));sheet.addView(mode);
        all=new CheckBox(a);all.setText(R.string.matrix_all);all.setChecked(true);sheet.addView(all);
        Button presets=Ui.button(sheet,a.getString(R.string.matrix_quick_label),v->
            new AlertDialog.Builder(a).setItems(R.array.matrix_quick,(d,i)->{
                mask=new long[]{3L,20L,96L,3L<<18}[i];refresh();
            }).show());
        secondary(presets);
        pick=Ui.button(sheet,"",v->{
            boolean[] checked=new boolean[names.length];
            for(int i=0;i<names.length;i++)checked[i]=(mask&(1L<<i))!=0;
            new AlertDialog.Builder(a).setTitle(R.string.matrix_title).setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
                .setPositiveButton(android.R.string.ok,(d,w)->{
                    mask=0;for(int i=0;i<checked.length;i++)if(checked[i])mask|=1L<<i;
                    refresh();
                }).setNegativeButton(android.R.string.cancel,null).show();
        });
        secondary(pick);
        veto=Ui.button(sheet,"",v->{
            boolean[] checked=new boolean[names.length];
            for(int i=0;i<checked.length;i++)checked[i]=(excluded&(1L<<i))!=0;
            new AlertDialog.Builder(a).setTitle(R.string.depth_veto).setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
                .setPositiveButton(android.R.string.ok,(d,w)->{
                    excluded=0;
                    for(int i=0;i<checked.length;i++)if(checked[i])excluded|=1L<<i;
                    refresh();
                }).setNeutralButton(R.string.loaded_reset,(d,i)->{excluded=0;refresh();})
                .setNegativeButton(android.R.string.cancel,null).show();
        });
        secondary(veto);
        strict=new CheckBox(a);strict.setText(R.string.depth_veto_unknown);strict.setChecked(true);
        sheet.addView(strict);strict.setOnCheckedChangeListener((b,on)->refresh());
        browse=Ui.button(sheet,"",v->choose(false));
        compare=Ui.button(sheet,a.getString(R.string.matrix_compare),v->choose(true));
        secondary(compare);
        all.setOnCheckedChangeListener((v,value)->refresh());
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,android.view.View v,int pos,long id){refresh();}
            public void onNothingSelected(AdapterView<?> p){}
        });
        refresh();
        SearchPicker.owned(a,new AlertDialog.Builder(a).setTitle(R.string.matrix_title).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null));
        Motion.rows(sheet);
    }
    private void refresh(){
        List<String> active=new ArrayList<>();
        for(int i=0;i<names.length;i++)if((mask&(1L<<i))!=0)active.add(names[i]);
        pick.setText(a.getString(R.string.session_picked,a.getString(R.string.matrix_pick,active.size()),String.join(" · ",active)));
        active.clear();
        for(int i=0;i<names.length;i++)if((excluded&(1L<<i))!=0)active.add(names[i]);
        veto.setText(String.format(java.util.Locale.getDefault(),"%s · %d  %s",a.getString(R.string.depth_veto),active.size(),String.join(" · ",active)));
        strict.setEnabled(excluded!=0);
        hits.clear();
        for(AccessPolicy.Row row:source)if(!PermissionIntersection.excludes(row,excluded,strict.isChecked())&&PermissionIntersection.matches(row,mask,mode.getSelectedItemPosition(),all.isChecked()))hits.add(row);
        browse.setText(a.getString(R.string.matrix_hits,hits.size(),source.size()));
        browse.setEnabled(!hits.isEmpty());compare.setEnabled(source.size()>1);
        Motion.reveal(browse,4,0);
    }
    private String label(AccessPolicy.Row row){return row.label+"\n"+row.pkg;}
    private void choose(boolean both){
        List<AccessPolicy.Row> pool=new ArrayList<>(both?source:hits);
        List<String> labels=new ArrayList<>();for(AccessPolicy.Row r:pool)labels.add(label(r)+"\nUID "+r.uid+" · SDK "+r.target);
        SearchPicker.show(a,both?R.string.matrix_compare:R.string.matrix_title,labels,index->{
            AccessPolicy.Row first=pool.remove(index);labels.remove(index);
            if(both)SearchPicker.show(a,R.string.matrix_second,labels,second->detail(first,pool.get(second)));
            else detail(first,null);
        });
    }
    private void detail(AccessPolicy.Row first,AccessPolicy.Row second){
        ScrollView scroll=new ScrollView(a);LinearLayout body=line(a,false);scroll.addView(body);pad(body,16,6);
        Ui.text(body,"A · "+label(first)+"\nUID "+first.uid+" · SDK "+first.target,15);
        if(second!=null)Ui.text(body,"B · "+label(second)+"\nUID "+second.uid+" · SDK "+second.target,15);
        CheckBox only=new CheckBox(a);
        if(second!=null){only.setText(R.string.matrix_diff);body.addView(only);}
        TextView view=Ui.text(body,"",14);view.setTextIsSelectable(true);
        Runnable render=()->{
            StringBuilder text=new StringBuilder();
            int changed=0;
            for(int i=0;i<names.length;i++){
                int x=PermissionIntersection.state(first,i),y=second==null?-1:PermissionIntersection.state(second,i);
                if(x!=y)changed++;
                if(only.isChecked()&&x==y)continue;
                text.append((mask&(1L<<i))==0?"":"● ").append(names[i]).append("\nA · ").append(states[x]);
                if(second!=null)text.append("    B · ").append(states[y]);
                text.append("\n\n");
            }
            if(second!=null)text.insert(0,"Δ "+changed+" / "+names.length+"\n\n");
            view.setText(text.length()==0?"0":text.toString());
        };
        only.setOnCheckedChangeListener((v,on)->render.run());render.run();
        new AlertDialog.Builder(a).setTitle(R.string.matrix_title).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
    }
}
