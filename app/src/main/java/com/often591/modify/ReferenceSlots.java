package com.often591.modify;

import android.app.*;
import java.util.*;
import java.util.function.*;

final class ReferenceSlots {
    static String prefix(int slot){return slot==0?"":"s"+slot+".";}
    static String label(Activity a,int i,long date){
        return a.getResources().getStringArray(R.array.ref_slots)[i]+" · "+
            (date>0?java.text.DateFormat.getDateTimeInstance().format(new Date(date)):a.getString(R.string.ref_empty));
    }
    static AlertDialog choose(Activity a,int title,IntToLongFunction date,IntConsumer choice,Runnable compare){
        List<String> labels=new ArrayList<>();
        int filled=0;
        for(int i=0;i<3;i++){
            long time=date.applyAsLong(i);
            labels.add(label(a,i,time));
            if(time>0)filled++;
        }
        if(compare!=null&&filled>=2)labels.add(a.getString(R.string.ref_compare));
        return new AlertDialog.Builder(a).setTitle(title).setItems(labels.toArray(new String[0]),(d,i)->{
            if(i<3)choice.accept(i);else if(compare!=null)compare.run();
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    static void save(Activity a,boolean replace,Runnable write){
        if(!replace){write.run();return;}
        new AlertDialog.Builder(a).setMessage(R.string.ref_confirm).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,i)->write.run()).show();
    }
}
