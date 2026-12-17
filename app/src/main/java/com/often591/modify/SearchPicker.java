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
        Desk.pad(box,12,4);
        LinearLayout entry=Desk.searchBox(box,search);
        Desk.action(entry,R.drawable.desk_clear,a.getString(R.string.desk_clear),v->search.setText(""));
        TextView count=Ui.text(box,"",13);
        ListView list=new ListView(a);
        int height=Math.max(96,Math.min(390,a.getResources().getConfiguration().screenHeightDp-240));
        box.addView(list,new LinearLayout.LayoutParams(-1,Ui.dp(a,height)));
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
                String summary=indices.size()+" / "+labels.size();
                count.setText(summary);
            }
        });
        search.setText("");
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setNegativeButton(android.R.string.cancel,null).create();
        list.setOnItemClickListener((parent,v,pos,id)->{
            if(pos<0||pos>=indices.size())return;
            int original=indices.get(pos);
            dialog.dismiss();choose.accept(original);
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if(a instanceof AdbHostActivity||a instanceof IntegrityActivity||a instanceof InstallActivity||a instanceof ReportOverviewActivity||(a.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0)
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();Motion.reveal(box,8,0);
    }
}
