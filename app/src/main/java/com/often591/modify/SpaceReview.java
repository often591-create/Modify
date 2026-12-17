package com.often591.modify;

import android.app.*;
import android.text.format.Formatter;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

final class SpaceReview {
    private static String size(Activity a,ApkSpace.Size s){
        return Formatter.formatFileSize(a,s.packed)+" → "+Formatter.formatFileSize(a,s.raw)+"  ·  "+s.count;
    }
    static void show(Activity a,ApkSpace data){
        LinearLayout body=line(a,false);pad(body,16,8);
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        Ui.text(body,Formatter.formatFileSize(a,data.bytes)+"  ·  "+data.parts.size()+" APK",20);
        Ui.text(body,a.getString(R.string.apk_account),13);
        String[] groups=a.getResources().getStringArray(R.array.apk_groups);
        for(int i=0;i<groups.length;i++){
            ApkSpace.Size s=data.groups[i];if(s.count==0)continue;
            String portion=String.format(Locale.ROOT,"%.1f%%",s.packed*100d/data.bytes);
            Ui.text(body,groups[i]+"  ·  "+portion+"\n"+size(a,s),14);
            ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);bar.setProgress((int)Math.round(s.packed*1000d/data.bytes));body.addView(bar);
        }
        Ui.text(body,a.getString(R.string.apk_meta)+"  "+Formatter.formatFileSize(a,data.bytes-data.total.packed),13);
        for(Map.Entry<String,ApkSpace.Size> item:data.abi.entrySet())Ui.text(body,item.getKey()+"  ·  "+size(a,item.getValue()),14);
        Ui.button(body,a.getString(R.string.apk_largest),v->{
            List<String> labels=new ArrayList<>();List<ApkSpace.Item> list=data.largest();
            for(ApkSpace.Item e:list)labels.add(Formatter.formatFileSize(a,e.packed)+"  ·  "+e.part+"\n"+e.name);
            SearchPicker.show(a,R.string.apk_largest,labels,i->{
                ApkSpace.Item e=list.get(i);
                new AlertDialog.Builder(a).setTitle(e.part).setMessage(e.name+"\n\n"+e.packed+" B → "+e.raw+" B")
                    .setPositiveButton(android.R.string.ok,null).show();
            });
        });
        secondary(Ui.button(body,a.getString(R.string.apk_parts),v->{
            List<String> parts=new ArrayList<>();
            for(Map.Entry<String,ApkSpace.Size> p:data.parts.entrySet())parts.add(p.getKey()+"\n"+size(a,p.getValue()));
            SearchPicker.show(a,R.string.apk_parts,parts,i->new AlertDialog.Builder(a).setMessage(parts.get(i))
                .setPositiveButton(android.R.string.ok,null).show());
        }));
        new AlertDialog.Builder(a).setTitle(R.string.apk_space).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
        Motion.rows(body);
    }
    static void processes(Activity a,AppDiagnostics.Snapshot data){
        Map<String,List<String>> byProcess=new TreeMap<>();
        for(AppDiagnostics.Component c:data.components)
            byProcess.computeIfAbsent(c.process,k->new ArrayList<>()).add(c.kind+" · "+c.state+"\n"+c.name);
        List<String> labels=new ArrayList<>();
        List<List<String>> rows=new ArrayList<>(byProcess.values());
        for(String name:byProcess.keySet())labels.add(name+"  × "+byProcess.get(name).size());
        new AlertDialog.Builder(a).setTitle(a.getString(R.string.apk_process_note,data.components.size(),data.componentCount))
            .setItems(labels.toArray(new String[0]),(dialog,i)->SearchPicker.show(a,R.string.apk_processes,rows.get(i),j->
                new AlertDialog.Builder(a).setTitle(labels.get(i)).setMessage(rows.get(i).get(j))
                    .setPositiveButton(android.R.string.ok,null).show()))
            .setNegativeButton(android.R.string.cancel,null).show();
    }
}
