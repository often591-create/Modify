package com.often591.modify;

import android.app.*;
import android.content.SharedPreferences;
import android.widget.*;

final class HudOptions {
    static void show(Activity a){
        SharedPreferences prefs=PulseBoard.prefs(a);
        LinearLayout panel=Desk.line(a,false);
        Desk.pad(panel,20,8);
        String[] labels=a.getResources().getStringArray(R.array.hud_groups);
        int[] mask={prefs.getInt("hudGroups",31)};
        Runnable[] draw=new Runnable[1];
        LinearLayout groups=Desk.line(a,false);
        panel.addView(groups);
        java.util.List<Integer> order=order(prefs.getString("hudOrder",""));
        draw[0]=()->{
            groups.removeAllViews();
            for(int id:order){
                LinearLayout line=Desk.line(a,true);groups.addView(line);
                CheckBox option=new CheckBox(a);option.setText(labels[id]);option.setChecked((mask[0]&(1<<id))!=0);
                option.setEnabled(id!=0);
                option.setOnCheckedChangeListener((v,on)->mask[0]=on?mask[0]|(1<<id):mask[0]&~(1<<id));
                line.addView(option,Desk.flex());
                Button up=new Button(a);up.setText("↑");up.setEnabled(order.indexOf(id)>0);
                up.setContentDescription(a.getString(R.string.hud_up)+" "+labels[id]);
                up.setOnClickListener(v->{java.util.Collections.swap(order,order.indexOf(id),order.indexOf(id)-1);draw[0].run();});
                line.addView(up);
            }
        };
        draw[0].run();
        TextView size=Ui.text(panel,"",15);
        SeekBar scale=new SeekBar(a);scale.setMax(12);scale.setProgress(prefs.getInt("hudSize",12)-10);
        Runnable update=()->size.setText((10+scale.getProgress())+" sp");
        scale.setContentDescription(a.getString(R.string.hud_edit));
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int n,boolean user){update.run();}
        });
        update.run();panel.addView(scale);
        Ui.text(panel,a.getString(R.string.hud_hint),14);
        ScrollView scroll=new ScrollView(a);scroll.addView(panel);
        SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(R.string.hud_edit).setView(scroll)
            .setPositiveButton(android.R.string.ok,(d,w)->prefs.edit().putInt("hudGroups",mask[0]|1)
                .putInt("hudSize",10+scale.getProgress()).putString("hudOrder",android.text.TextUtils.join(",",order)).apply())
            .setNeutralButton(R.string.start_restore,(d,w)->prefs.edit().remove("hudSize").remove("hudGroups").remove("hudOrder").apply())
            .setNegativeButton(android.R.string.cancel,null).create(),false);
    }
    static java.util.List<Integer> order(String raw){
        java.util.List<Integer> result=new java.util.ArrayList<>();
        for(String s:(raw+",0,1,2,3,4").split(","))if(s.length()==1&&s.charAt(0)>='0'&&s.charAt(0)<='4'){
            int n=s.charAt(0)-'0';if(!result.contains(n))result.add(n);
        }
        return result;
    }
}
