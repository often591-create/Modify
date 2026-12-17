package com.often591.modify;

import android.app.*;
import android.content.Intent;
import android.net.Uri;
import java.util.*;

/** Explicit in-app handoff of an already saved, single content URI. */
public final class DocumentNext {
    public static void show(Activity activity,Uri document,boolean fromEditor,boolean fromConvert){
        if(document==null||!"content".equals(document.getScheme()))return;
        List<Class<?>> screens=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        screens.add(WorkbenchActivity.class);labels.add(activity.getString(R.string.bench_title));
        screens.add(IntegrityActivity.class);labels.add(activity.getString(R.string.desk_integrity));
        if(!fromConvert){screens.add(ConvertActivity.class);labels.add(activity.getString(R.string.desk_convert));}
        if(!fromEditor){screens.add(PhotoGradeActivity.class);labels.add(activity.getString(R.string.handoff_image));}
        if(!fromEditor){screens.add(BugReportActivity.class);labels.add(activity.getString(R.string.share_diagnostic));}
        android.widget.LinearLayout header=Desk.line(activity,false);Desk.pad(header,18,10);
        Ui.text(header,activity.getString(R.string.handoff_more),18);
        Ui.text(header,activity.getString(R.string.handoff_notice),13);
        new AlertDialog.Builder(activity).setCustomTitle(header)
            .setItems(labels.toArray(new String[0]),(d,i)->{
                Class<?> target=screens.get(i);
                if(target==BugReportActivity.class){
                    new AlertDialog.Builder(activity).setTitle(R.string.share_diagnostic).setMessage(R.string.share_note)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.share_open,(c,w)->open(activity,target,document)).show();
                }else open(activity,target,document);
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private static void open(Activity a,Class<?> screen,Uri document){
        try{a.startActivity(new Intent(a,screen).setData(document));}
        catch(RuntimeException failed){
            android.widget.Toast.makeText(a,R.string.desk_unavailable,android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
