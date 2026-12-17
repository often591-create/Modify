package com.often591.modify;

import android.app.*;
import android.content.Intent;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import static com.often591.modify.Desk.*;

final class QuickLaunch {
    static AlertDialog show(Activity a,Map<Module,String> indexes,Consumer<ToolCatalog.Tool> open){
        LinearLayout box=line(a,false);pad(box,12,4);
        EditText search=new EditText(a);
        search.setTag("quick.search");
        search.setSingleLine();search.setHint(R.string.desk_search);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(144)});
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO|
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout entry=searchBox(box,search);
        action(entry,R.drawable.desk_clear,a.getString(R.string.desk_clear),v->search.setText(""));
        ListView list=new ListView(a);
        list.setTag("quick.list");list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        box.addView(list,new LinearLayout.LayoutParams(-1,dp(a,Math.min(410,Math.max(145,a.getResources().getConfiguration().screenHeightDp-280)))));
        TextView hint=label(a,a.getString(R.string.quick_help)+"\ncase:com.example.app · "+a.getString(R.string.case_owner),13,Ui.muted(a),false);pad(hint,10,6);
        list.addHeaderView(hint,null,false);
        hint.append("\n"+a.getString(R.string.quick_log_help));
        Button settings=new Button(a);settings.setText(R.string.profile_title);settings.setAllCaps(false);
        list.addHeaderView(settings,null,false);
        List<Runnable> targets=new ArrayList<>();
        ArrayAdapter<String> rows=new ArrayAdapter<>(a,android.R.layout.simple_list_item_activated_1);list.setAdapter(rows);
        int[] selection={-1};
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.quick_title).setView(box)
            .setNegativeButton(android.R.string.cancel,null).create();
        Runnable update=()->{
            String raw=search.getText().toString().trim();
            String q=raw.replace('：',':');
            ReportShortcut shortcut=ReportShortcut.parse(raw);
            selection[0]=-1;list.clearChoices();
            hint.setVisibility(q.isEmpty()?View.VISIBLE:View.GONE);
            settings.setVisibility(q.isEmpty()?View.VISIBLE:View.GONE);
            String[] terms=ToolSearch.terms(q);
            rows.setNotifyOnChange(false);rows.clear();targets.clear();
            int colon=q.indexOf(':');
            String prefix=colon>0?q.substring(0,colon).toLowerCase(Locale.ROOT):"";
            String value=colon>0?q.substring(colon+1).trim():"";
            if(shortcut!=null){
                if(shortcut.valid()){
                    rows.add(a.getString(shortcut.kind==ReportShortcut.Kind.LINE?R.string.scan_line_jump:R.string.lookup_title)
                            +"\n"+shortcut.value);
                    targets.add(()->{
                        if(!new java.io.File(a.getCacheDir(),"report-current/"+ReportBundle.INDEX_FILE).isFile()){
                            Toast.makeText(a,R.string.case_absent,Toast.LENGTH_LONG).show();
                            a.startActivity(new Intent(a,BugReportActivity.class));return;
                        }
                        a.startActivity(new Intent(a,ReportOverviewActivity.class).putExtra(ReportShortcut.EXTRA,raw));
                    });
                }
            }else if(prefix.equals("case")){
                if(Guard.validPackage(value)){
                    rows.add(a.getString(R.string.case_owner)+"\n"+value);
                    targets.add(()->{
                        if(!new java.io.File(a.getCacheDir(),"report-current/"+ReportBundle.INDEX_FILE).isFile()){
                            Toast.makeText(a,R.string.case_absent,Toast.LENGTH_LONG).show();
                            a.startActivity(new Intent(a,BugReportActivity.class));return;
                        }
                        a.startActivity(new Intent(a,ReportOverviewActivity.class).putExtra("case.pkg",value));
                    });
                }
            }else if(prefix.equals("app")||prefix.equals("history")||prefix.equals("pkg")){
                if(!value.isEmpty()&&(!prefix.equals("pkg")||Guard.validPackage(value))){
                    Class<?> type=prefix.equals("app")?AppsActivity.class:prefix.equals("pkg")?AppDiagnosticsActivity.class:ModuleActivity.class;
                    rows.add(a.getString(type==AppsActivity.class?R.string.mod_apps_t:type==ModuleActivity.class?R.string.mod_history_t:R.string.appdiag_title)+"\n"+value);
                    targets.add(()->{
                        if(type==AppDiagnosticsActivity.class)try{a.getPackageManager().getApplicationInfo(value,0);}
                        catch(Exception missing){Toast.makeText(a,R.string.inc_missing,Toast.LENGTH_SHORT).show();return;}
                        a.startActivity(new Intent(a,type).putExtra(type==AppDiagnosticsActivity.class?"package":"quick.query",value));
                    });
                }
            }else{
                if(!q.isEmpty()&&ToolSearch.matches(ToolSearch.key(a.getString(R.string.profile_title)+" animation shortcut motion 動畫 动画 快捷鍵 快捷键"),terms)){
                    rows.add(a.getString(R.string.profile_title));targets.add(()->ToolProfiles.show(a));
                }
                Set<Module> shown=EnumSet.noneOf(Module.class);
                for(int slot=1;slot<=9;slot++){
                    ToolCatalog.Tool pinned=ToolProfiles.bound(a,slot);
                    if(pinned!=null&&(q.isEmpty()||q.equals(String.valueOf(slot)))){
                        shown.add(pinned.module);
                        rows.add("Ctrl + "+slot+"    "+a.getString(pinned.title));targets.add(()->open.accept(pinned));
                    }
                }
                String[] names={a.getString(R.string.lab_title),a.getString(R.string.sensor_title),a.getString(R.string.quick_frames),a.getString(R.string.dev_title)};
                String[] aliases={"lab cpu ram battery thermal csv 電池 电池","sensor gyro light motion 陀螺儀 陀螺仪","frames fps jank p95 卡頓 卡顿","dev base64 json unix timestamp 時間戳 时间戳 unicode utf8 hex url 編碼 编码 endian"};
                Runnable[] actions={()->a.startActivity(new Intent(a,LabActivity.class)),
                    ()->a.startActivity(new Intent(a,SensorScopeActivity.class)),()->FrameProfiler.show(a),
                    ()->a.startActivity(new Intent(a,DeveloperToolsActivity.class))};
                for(int i=0;i<names.length;i++)if(q.isEmpty()||ToolSearch.matches(ToolSearch.key(names[i]+aliases[i]),terms)){
                    rows.add(names[i]);targets.add(actions[i]);
                }
                List<ToolCatalog.Tool> tools=q.isEmpty()?Arrays.asList(ToolCatalog.ALL):ToolCatalog.ranked(a,indexes,q);
                for(ToolCatalog.Tool t:tools)if(!shown.contains(t.module)){
                    rows.add(a.getString(t.title)+"  ·  "+t.module.name());targets.add(()->open.accept(t));
                }
            }
            if(targets.isEmpty())rows.add(a.getString(shortcut==null?R.string.quick_no:
                    shortcut.kind==ReportShortcut.Kind.LINE?R.string.quick_line_invalid:R.string.scan_length));
            rows.notifyDataSetChanged();list.setSelection(q.isEmpty()?0:list.getHeaderViewsCount());
        };
        java.util.function.IntConsumer choose=i->{
            if(i<0||i>=targets.size())return;
            Runnable run=targets.get(i);dialog.dismiss();run.run();
        };
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){update.run();}
        });
        search.setOnKeyListener((v,key,event)->{
            if(key!=KeyEvent.KEYCODE_DPAD_DOWN&&key!=KeyEvent.KEYCODE_DPAD_UP)return false;
            if(event.getAction()!=KeyEvent.ACTION_DOWN||targets.isEmpty())return true;
            int delta=key==KeyEvent.KEYCODE_DPAD_DOWN?1:-1;
            selection[0]=selection[0]<0?(delta>0?0:targets.size()-1):
                Math.floorMod(selection[0]+delta,targets.size());
            int position=selection[0]+list.getHeaderViewsCount();
            list.setItemChecked(position,true);list.setSelection(position);
            return true;
        });
        search.setOnEditorActionListener((v,action,event)->{
            if(event!=null&&event.getAction()!=KeyEvent.ACTION_DOWN)return true;
            choose.accept(Math.max(0,selection[0]));return true;
        });
        list.setOnItemClickListener((p,v,i,id)->choose.accept(i-list.getHeaderViewsCount()));
        settings.setOnClickListener(v->{dialog.dismiss();ToolProfiles.show(a);});
        update.run();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();search.requestFocus();Motion.reveal(box,8,0);
        return dialog;
    }
}
