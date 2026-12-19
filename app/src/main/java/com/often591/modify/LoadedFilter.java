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
    private String group;
    private boolean byBand;
    private final String[] bands;
    private final Function<T,String> category;
    private final ToLongFunction<T> timestamp;
    private final String[] windows;
    private int window;
    private LoadedViewState pending;
    private AlertDialog open;
    private int extraLabel;
    private Runnable extra;
    void review(int label,Runnable action){extraLabel=label;extra=action;}
    LoadedFilter(LinearLayout parent,List<T> loaded,Function<T,String> name,ToLongFunction<T> size,Function<T,String> category,
                 ToLongFunction<T> timestamp,int title,Runnable apply){
        this.timestamp=timestamp;windows=parent.getResources().getStringArray(R.array.time_windows);
        this.category=category;bands=parent.getResources().getStringArray(R.array.storage_bands);
        this.loaded=loaded;this.name=name;this.size=size;
        List<String> sorts=new ArrayList<>(Arrays.asList(parent.getResources().getStringArray(R.array.loaded_modes)));
        Collections.addAll(sorts,parent.getResources().getStringArray(R.array.time_sort));modes=sorts.toArray(new String[0]);
        button=Ui.button(parent,"",v->{
            android.content.Context c=v.getContext();
            EditText field=new EditText(c);field.setSingleLine(true);
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
            field.setHint(R.string.power_files);field.setText(query);
            LinearLayout form=Desk.line(c,false);Desk.pad(form,14,4);form.addView(field);
            ScrollView scroll=new ScrollView(c);scroll.addView(form);
            Ui.text(form,c.getString(title),13);
            Spinner time=new Spinner(c);form.addView(time);
            time.setAdapter(new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,windows));time.setSelection(window);
            Spinner sort=new Spinner(c);form.addView(sort);
            sort.setAdapter(new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,modes));sort.setSelection(order);
            Runnable use=()->{
                pending=null;
                query=field.getText().toString().trim();order=Math.max(0,sort.getSelectedItemPosition());
                window=Math.max(0,time.getSelectedItemPosition());apply.run();
            };
            AlertDialog dialog=new AlertDialog.Builder(c).setTitle(R.string.loaded_title).setView(scroll)
                    .setNeutralButton(R.string.loaded_reset,(d,i)->{reset();order=0;apply.run();})
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(android.R.string.ok,(d,i)->use.run()).create();
            Desk.secondary(Ui.button(form,c.getString(R.string.storage_profile),tap->{
                dialog.dismiss();use.run();profile(apply);
            }));
            if(extra!=null)Desk.secondary(Ui.button(form,c.getString(extraLabel),tap->{
                dialog.dismiss();extra.run();
            }));
            open=dialog;dialog.show();
        });
        button.setTag("loaded.filter");
        Desk.secondary(button);update();
    }
    void close(){if(open!=null){open.dismiss();open=null;}}
    LoadedViewState snapshot(ListView list,Function<T,String> id){
        int first=list.getFirstVisiblePosition();
        android.view.View row=list.getChildAt(0);
        String anchor=row!=null&&first>=0&&first<visible.size()?id.apply(visible.get(first)):null;
        int top=row==null?0:row.getTop()-list.getPaddingTop();
        if(pending!=null){anchor=pending.anchor;top=pending.top;}
        int groupIndex=byBand?Arrays.asList(bands).indexOf(group):-1;
        if(!byBand&&group!=null){
            if(group.equals(button.getContext().getString(R.string.storage_directory)))groupIndex=-2;
            else if(group.equals(button.getContext().getString(R.string.storage_other)))groupIndex=-3;
        }
        return new LoadedViewState(query,order,window,group,byBand,groupIndex,anchor,top);
    }
    void restore(LoadedViewState state){
        pending=state;
        if(state==null){reset();update();return;}
        query=state.query;order=state.order;window=state.window;byBand=state.byBand;
        group=state.groupFor(bands,button.getContext().getString(R.string.storage_directory),
                button.getContext().getString(R.string.storage_other));update();
    }
    void align(ListView list,Function<T,String> id){align(list,id,false);}
    boolean align(ListView list,Function<T,String> id,boolean more){
        if(pending==null)return false;
        int index=pending.locate(visible,id);
        if(index>=0)list.setSelectionFromTop(index,pending.top);
        else if(more&&pending.anchor!=null)return true;
        else list.setSelection(0);
        pending=null;
        return false;
    }
    void reset(){query="";group=null;window=0;pending=null;}
    boolean active(){return !query.isEmpty()||group!=null||window!=0;}
    private String key(T item,boolean band){
        if(band)return bands[StorageProfile.band(size.applyAsLong(item))];
        String text=category.apply(item);
        return text==null||text.isEmpty()?button.getContext().getString(R.string.storage_other):text;
    }
    private void profile(Runnable apply){
        android.content.Context c=button.getContext();
        LinearLayout head=Desk.line(c,false);Desk.pad(head,16,4);
        Ui.text(head,c.getString(R.string.storage_note),13);
        Spinner mode=new Spinner(c);head.addView(mode);
        mode.setAdapter(new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,
            new String[]{c.getString(R.string.storage_group),c.getString(R.string.storage_span)}));
        mode.setSelection(byBand?1:0);
        CheckBox count=new CheckBox(c);count.setText(R.string.storage_sort);head.addView(count);
        ListView table=new ListView(c);table.addHeaderView(head,null,false);
        List<StorageProfile.Group> data=new ArrayList<>();
        ArrayAdapter<StorageProfile.Group> adapter=new ArrayAdapter<StorageProfile.Group>(c,android.R.layout.simple_list_item_1,data){
            @Override public android.view.View getView(int i,android.view.View recycled,android.view.ViewGroup parent){
                LinearLayout row=recycled instanceof LinearLayout?(LinearLayout)recycled:Desk.line(c,false);
                if(row.getChildCount()==0){
                    Desk.pad(row,16,9);Ui.text(row,"",14);
                    ProgressBar bar=new ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(1000);row.addView(bar,Desk.lp(-1,Ui.dp(c,12)));
                }
                StorageProfile.Group g=getItem(i);
                String amount=g.overflow?"—":android.text.format.Formatter.formatShortFileSize(c,g.bytes);
                ((TextView)row.getChildAt(0)).setText(c.getString(R.string.storage_count,g.key,g.items,amount,g.unknown));
                boolean n=count.isChecked();
                long max=Math.max(1,data.get(0).weight(n));
                ((ProgressBar)row.getChildAt(1)).setProgress((int)Math.round(1000.0*g.weight(n)/max));
                return row;
            }
        };
        table.setAdapter(adapter);
        Runnable render=()->{
            StorageProfile stats=new StorageProfile();SmartQuery terms=new SmartQuery(query,false,true);
            long now=System.currentTimeMillis();
            for(T item:loaded){
                if(!FileWindow.matches(timestamp.applyAsLong(item),now,window))continue;
                long bytes=size.applyAsLong(item);
                if(terms.matches(name.apply(item),bytes,-1,-1,-1))stats.add(key(item,mode.getSelectedItemPosition()==1),bytes);
            }
            data.clear();data.addAll(stats.sorted(count.isChecked()));adapter.notifyDataSetChanged();table.setSelection(0);
        };
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,android.view.View v,int i,long id){render.run();}
            public void onNothingSelected(AdapterView<?> p){}
        });
        count.setOnCheckedChangeListener((v,on)->render.run());render.run();
        AlertDialog dialog=new AlertDialog.Builder(c).setTitle(R.string.storage_profile).setView(table)
            .setNeutralButton(R.string.storage_every,(d,w)->{group=null;apply.run();})
            .setNegativeButton(android.R.string.cancel,null).show();
        open=dialog;
        table.setOnItemClickListener((p,v,pos,id)->{
            int i=pos-table.getHeaderViewsCount();if(i<0||i>=data.size())return;
            byBand=mode.getSelectedItemPosition()==1;group=data.get(i).key;
            dialog.dismiss();apply.run();Motion.reveal(button,5,0);
        });
        Motion.rows(head);
    }
    void update(){
        visible.clear();
        SmartQuery term=query.isEmpty()?null:new SmartQuery(query,false,true);
        long bytes=0,now=System.currentTimeMillis();
        for(T item:loaded){
            if(!FileWindow.matches(timestamp.applyAsLong(item),now,window))continue;
            long amount=size.applyAsLong(item);
            if((group==null||group.equals(key(item,byBand)))&&(term==null||term.matches(name.apply(item),amount,-1,-1,-1))){
                visible.add(item);
                if(amount>0&&amount<=Long.MAX_VALUE-bytes)bytes+=amount;
            }
        }
        if(order==1)visible.sort(Comparator.comparing(name,String.CASE_INSENSITIVE_ORDER));
        if(order==2)visible.sort(Comparator.comparingLong(size).reversed());
        if(order==3||order==4)visible.sort((a,b)->FileWindow.compare(timestamp.applyAsLong(a),timestamp.applyAsLong(b),now,order==3));
        String label=button.getContext().getString(R.string.loaded_count,modes[order],visible.size(),loaded.size());
        if(bytes>0)label+=" · "+android.text.format.Formatter.formatShortFileSize(button.getContext(),bytes);
        String summary=group==null?query:group+" "+query;
        if(window>0)summary=windows[window]+" "+summary;
        String caption=active()?button.getContext().getString(R.string.loaded_term,label,summary):label;
        if(!caption.contentEquals(button.getText()))button.setText(caption);
        button.setMaxLines(2);
    }
}
