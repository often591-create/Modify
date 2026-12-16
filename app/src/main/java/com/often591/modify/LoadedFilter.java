package com.often591.modify;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;
import java.util.function.*;

/** Keep the original page order and the operation targets independent of the visible order. */
final class LoadedFilter<T> {
    final List<T> visible=new ArrayList<>();
    private final List<T> loaded;
    private final Function<T,String> name;
    private final ToLongFunction<T> size;
    private final Button button;
    private final String[] modes;
    private String query="";
    private int order;
    LoadedFilter(LinearLayout parent,List<T> loaded,Function<T,String> name,ToLongFunction<T> size,Runnable apply){
        this.loaded=loaded;this.name=name;this.size=size;
        modes=parent.getResources().getStringArray(R.array.loaded_modes);
        button=Ui.button(parent,"",v->{
            android.content.Context c=v.getContext();
            EditText field=new EditText(c);field.setSingleLine(true);
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
            field.setHint(R.string.power_files);field.setText(query);
            int[] choice={order};
            new AlertDialog.Builder(c).setTitle(R.string.loaded_title).setView(field)
                    .setSingleChoiceItems(modes,order,(d,i)->choice[0]=i)
                    .setNeutralButton(R.string.loaded_reset,(d,i)->{reset();order=0;apply.run();})
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(android.R.string.ok,(d,i)->{
                        query=field.getText().toString().trim();order=choice[0];apply.run();
                    }).show();
        });
        Desk.secondary(button);update();
    }
    void reset(){query="";}
    boolean active(){return !query.isEmpty();}
    void update(){
        visible.clear();
        SmartQuery term=new SmartQuery(query,false,true);
        long bytes=0;
        for(T item:loaded){
            long amount=size.applyAsLong(item);
            if(term.matches(name.apply(item),amount,-1,-1,-1)){
                visible.add(item);
                if(amount>0&&amount<=Long.MAX_VALUE-bytes)bytes+=amount;
            }
        }
        if(order==1)visible.sort(Comparator.comparing(name,String.CASE_INSENSITIVE_ORDER));
        if(order==2)visible.sort(Comparator.comparingLong(size).reversed());
        String label=button.getContext().getString(R.string.loaded_count,modes[order],visible.size(),loaded.size());
        if(bytes>0)label+=" · "+android.text.format.Formatter.formatShortFileSize(button.getContext(),bytes);
        button.setText(active()?button.getContext().getString(R.string.loaded_term,label,query):label);
        button.setMaxLines(2);
    }
}
