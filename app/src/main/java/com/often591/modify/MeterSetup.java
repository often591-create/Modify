package com.often591.modify;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.widget.*;
import java.util.*;

/** Opt-in choices for the next session, kept in process only. */
final class MeterSetup {
    static String target="";
    static boolean power;
    static void show(StudioActivity a){
        LinearLayout form=Desk.line(a,false);Desk.pad(form,18,8);
        CheckBox battery=new CheckBox(a);battery.setText(R.string.meter_energy);battery.setChecked(power);form.addView(battery);
        Ui.text(form,a.getString(R.string.meter_hint),14);
        EditText pkg=new EditText(a);
        pkg.setHint("com.example.game");pkg.setSingleLine(true);
        pkg.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(255)});
        pkg.setText(target);pkg.setTag("meter.package");form.addView(pkg);
        Button pick=Ui.button(form,a.getString(R.string.meter_pick),v->{
            v.setEnabled(false);
            Shell.background(()->{
                List<String> packages=new ArrayList<>();
                try{
                    Set<String> names=new TreeSet<>();
                    Intent launch=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                    for(ResolveInfo item:a.getPackageManager().queryIntentActivities(launch,0))
                        if(item.activityInfo!=null&&!a.getPackageName().equals(item.activityInfo.packageName))
                            names.add(item.activityInfo.packageName);
                    packages.addAll(names);
                }catch(RuntimeException ignored){}
                Shell.ui(()->{
                    if(!pkg.isAttachedToWindow()||a.isFinishing()||a.isDestroyed())return;
                    v.setEnabled(true);
                    if(packages.isEmpty()){a.toast(R.string.studio_nodata);return;}
                    SearchPicker.show(a,R.string.meter_pick,packages,i->pkg.setText(packages.get(i)));
                });
            });
        });
        Desk.secondary(pick);
        Ui.text(form,a.getString(R.string.meter_scope)+"\n"+a.getString(R.string.meter_explain),13);
        Ui.text(form,a.getString(R.string.trust_note),13);
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.meter_setup).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton(R.string.meter_reset,(d,w)->{target="";power=false;})
            .setPositiveButton(android.R.string.ok,null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String id=pkg.getText().toString().trim();
            if(!id.isEmpty()&&(!AccessPolicy.validPackage(id)||!id.contains(".")||id.equals(a.getPackageName()))){
                pkg.setError(a.getString(R.string.meter_invalid));return;
            }
            if(!id.isEmpty()&&(!a.prefs.getBoolean("pro",false)||!Shell.ready())){
                pkg.setError(a.getString(R.string.meter_shell));Shell.connect();return;
            }
            target=id;power=battery.isChecked();dialog.dismiss();
        });
    }
}
