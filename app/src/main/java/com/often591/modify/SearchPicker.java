package com.often591.modify;

import android.app.*;
import android.widget.*;
import java.util.*;

/** Preserve the original index even when labels repeat or results are filtered. */
public final class SearchPicker {
    public static void show(Activity a,int title,List<String> labels,java.util.function.IntConsumer choose){
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText search=new EditText(a);
        search.setHint(android.R.string.search_go);
        search.setSingleLine(true);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(search);
        ListView list=new ListView(a);
        box.addView(list,new LinearLayout.LayoutParams(-1,Ui.dp(a,320)));
        TextView empty=new TextView(a);
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setText("0 / "+labels.size());
        box.addView(empty);
        list.setEmptyView(empty);
        ArrayAdapter<String> results=new ArrayAdapter<>(a,android.R.layout.simple_list_item_1);
        list.setAdapter(results);
        List<Integer> indices=new ArrayList<>();
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int after){}
            public void onTextChanged(CharSequence s,int i,int before,int count){}
            public void afterTextChanged(android.text.Editable s){
                SmartQuery query=new SmartQuery(s.toString(),false,false);
                results.setNotifyOnChange(false);
                results.clear();indices.clear();
                for(int i=0;i<labels.size();i++)if(query.matches(labels.get(i),-1,-1,-1,-1)){
                    results.add(labels.get(i));indices.add(i);
                }
                results.notifyDataSetChanged();list.setSelection(0);
            }
        });
        search.setText("");
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setNegativeButton(android.R.string.cancel,null).create();
        list.setOnItemClickListener((parent,v,pos,id)->{
            int original=indices.get(pos);
            dialog.dismiss();choose.accept(original);
        });
        dialog.show();
    }
}
