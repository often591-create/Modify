package com.often591.modify;

import android.app.*;
import android.widget.*;
import java.util.*;

/** Preserve the original index even when labels repeat or results are filtered. */
public final class SearchPicker {
    // Window ownership follows the Activity. Never retain labels, callbacks or typed queries across rotation.
    private static final String RESTORE="modify.find.open";
    private static final Map<Activity,Set<AlertDialog>> windows=new IdentityHashMap<>();
    private static final Set<Activity> finders=Collections.newSetFromMap(new IdentityHashMap<>());
    public static void owned(Activity owner,AlertDialog.Builder builder){
        present(owner,builder.create(),false);
    }
    static void present(Activity a,AlertDialog d,boolean finder){
        if(a.isFinishing()||a.isDestroyed())return;
        d.show();
        windows.computeIfAbsent(a,key->new LinkedHashSet<>()).add(d);
        if(finder)finders.add(a);
        d.setOnDismissListener(ignored->{
            Set<AlertDialog> active=windows.get(a);
            if(active==null||!active.remove(d))return;
            if(finder)finders.remove(a);
            if(active.isEmpty())windows.remove(a);
        });
    }
    static void save(Activity a,android.os.Bundle state){
        if(finders.contains(a))state.putBoolean(RESTORE,true);
    }
    private static final Set<Activity> pending=new HashSet<>();
    static void restore(Activity a,android.os.Bundle state){
        if(state!=null&&state.getBoolean(RESTORE))pending.add(a);
    }
    static void resume(Activity a){
        if(!pending.remove(a))return;
        a.getWindow().getDecorView().post(()->{
            if(a.isFinishing()||a.isDestroyed()||finders.contains(a))return;
            android.view.View search=a.getWindow().getDecorView().findViewWithTag(ToolFinder.TAG);
            if(search!=null)search.performClick();
        });
    }
    static void close(Activity a){
        pending.remove(a);
        finders.remove(a);
        Set<AlertDialog> active=windows.remove(a);
        if(active!=null)for(AlertDialog d:active)if(d.isShowing())d.dismiss();
    }
    public static void show(Activity a,int title,List<String> labels,java.util.function.IntConsumer choose){
        show(a,title,labels,labels,choose);
    }
    static void show(Activity a,int title,List<String> labels,List<String> details,java.util.function.IntConsumer choose){
        if(labels.size()!=details.size())throw new IllegalArgumentException();
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText search=new EditText(a);
        search.setHint(android.R.string.search_go);
        search.setSingleLine(true);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        Desk.pad(box,12,4);
        boolean finder=title==R.string.field_find;
        if(finder)Ui.text(box,a.getString(R.string.field_jump),13);
        LinearLayout entry=Desk.searchBox(box,search);
        Desk.action(entry,R.drawable.desk_clear,a.getString(R.string.desk_clear),v->search.setText(""));
        int[] sort={0};
        TextView count;
        if(labels.size()>1){
            LinearLayout row=Desk.line(a,true);box.addView(row);
            count=Ui.text(row,"",13);count.setLayoutParams(Desk.flex());
            String[] choices={a.getString(R.string.field_order),a.getString(R.string.field_reverse),
                a.getString(R.string.field_abc),a.getString(R.string.field_unique)};
            TextView order=Desk.label(a,a.getString(R.string.field_sort),13,Desk.blue(a),true);
            order.setMinHeight(Ui.dp(a,48));order.setGravity(android.view.Gravity.CENTER);
            Desk.pad(order,8,4);row.addView(order);order.setTag("picker.order");
            order.setOnClickListener(v->present(a,new AlertDialog.Builder(a).setTitle(R.string.field_sort)
                .setSingleChoiceItems(choices,sort[0],(d,i)->{
                    sort[0]=i;d.dismiss();order.setText(choices[i]);
                    int cursor=search.getSelectionStart();search.setText(search.getText().toString());
                    search.setSelection(Math.max(0,Math.min(cursor,search.length())));
                }).setNegativeButton(android.R.string.cancel,null).create(),false));
        }else count=Ui.text(box,"",13);
        TextView empty=Ui.text(box,a.getString(R.string.field_empty),14);empty.setVisibility(android.view.View.GONE);
        int[] anchor={-1};

        ListView list=new ListView(a);
        int height=Math.max(96,Math.min(390,a.getResources().getConfiguration().screenHeightDp-(title==R.string.field_find?314:240)));
        box.addView(list,new LinearLayout.LayoutParams(-1,Ui.dp(a,height)));
        ArrayAdapter<String> results=new ArrayAdapter<String>(a,android.R.layout.simple_list_item_1){
            @Override public android.view.View getView(int position,android.view.View reuse,android.view.ViewGroup parent){
                TextView view=(TextView)super.getView(position,reuse,parent);
                if(finder){
                    view.getLayoutParams().height=android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
                    view.setMinHeight(Ui.dp(a,48));
                    view.setSingleLine(false);
                    Desk.pad(view,16,10);
                }
                return view;
            }
        };
        list.setAdapter(results);
        List<Integer> indices=new ArrayList<>();
        Runnable summary=()->{
            String note=indices.size()+" / "+labels.size();
            if(!finder&&labels.size()>1)note+="   ·   "+(anchor[0]<0?a.getString(R.string.compare_rows):
                    "A #"+(anchor[0]+1)+"   "+a.getString(R.string.compare_next));
            count.setText(note);
            count.setClickable(anchor[0]>=0);
        };
        count.setOnClickListener(v->{anchor[0]=-1;summary.run();});
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int after){}
            public void onTextChanged(CharSequence s,int i,int before,int count){}
            public void afterTextChanged(android.text.Editable s){
                SmartQuery query=new SmartQuery(s.toString(),false,false);
                results.setNotifyOnChange(false);
                results.clear();indices.clear();
                for(int i=0;i<labels.size();i++)if(query.matches(details.get(i),-1,-1,-1,-1)){
                    indices.add(i);
                }
                if(sort[0]==1)Collections.reverse(indices);
                if(sort[0]==2)indices.sort((i,j)->String.CASE_INSENSITIVE_ORDER.compare(labels.get(i),labels.get(j)));
                if(sort[0]==3){
                    Map<String,Integer> seen=new HashMap<>();
                    for(int index:indices)seen.merge(labels.get(index).trim().toLowerCase(Locale.ROOT),1,Integer::sum);
                    indices.removeIf(i->seen.get(labels.get(i).trim().toLowerCase(Locale.ROOT))<2);
                }
                empty.setVisibility(indices.isEmpty()?android.view.View.VISIBLE:android.view.View.GONE);
                for(int i:indices){
                    results.add(labels.get(i));
                }
                results.notifyDataSetChanged();list.setSelection(0);
                summary.run();
            }
        });
        search.setText("");
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setNegativeButton(android.R.string.cancel,null).create();
        if(!finder&&labels.size()>1)list.setOnItemLongClickListener((parent,v,pos,id)->{
            if(pos<0||pos>=indices.size())return true;
            int current=indices.get(pos);
            if(anchor[0]<0||anchor[0]==current){
                anchor[0]=anchor[0]==current?-1:current;
                summary.run();
                count.announceForAccessibility(count.getText());
                return true;
            }
            String delta=RowComparison.report(details,anchor[0],current,
                    a.getString(R.string.depth_same),a.getString(R.string.compare_limit));
            AlertDialog preview=new AlertDialog.Builder(a).setTitle(R.string.compare_title)
                    .setMessage(delta).setPositiveButton(android.R.string.ok,null).create();
            preview.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            present(a,preview,false);
            return true;
        });
        list.setOnItemClickListener((parent,v,pos,id)->{
            if(pos<0||pos>=indices.size())return;
            int original=indices.get(pos);
            dialog.dismiss();choose.accept(original);
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if(title==R.string.field_find||a instanceof AdbHostActivity||a instanceof IntegrityActivity||a instanceof InstallActivity||a instanceof ReportOverviewActivity||(a.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0)
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        present(a,dialog,title==R.string.field_find);Motion.reveal(box,8,0);
    }
}
