package com.often591.modify;

import static com.often591.modify.Desk.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Read-only AppOps audit. Every page read is user-initiated. No privileged settings writes. */
public final class SpecialAccessActivity extends Activity {
    private static final int SIZE=8;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private int generation,offset;
    private boolean visible,reading;
    private Future<?> scan;
    private SpecialAccess audit;
    private SpecialPolicy selected=SpecialPolicy.INSTALL;
    private Object session;
    private String[] names,modes;
    private Button picker,read,back,forward;
    private TextView status,caption;
    private CheckBox system;
    private LinearLayout list;
    private ScrollView scroll;
    private EditText search;
    private AlertDialog dialog;
    private final ArrayList<AccessPolicy.Row> targets=new ArrayList<>();
    private final ArrayList<TextView> values=new ArrayList<>();
    private final Runnable listener=()->{
        if(!visible)return;
        Object next=Shell.connectionIdentity();
        if(session!=next){
            session=next;
            if(audit!=null)render();
        }
    };

    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        names=getResources().getStringArray(R.array.pa_links);
        modes=getResources().getStringArray(R.array.pa_modes);
        LinearLayout root=Ui.page(this);
        scroll=searchViewport(root);
        root.setPadding(dp(this,16),dp(this,6),dp(this,16),dp(this,20));
        top(this,root,getString(R.string.pa_audit),v->show(new AlertDialog.Builder(this)
                .setTitle(R.string.pa_audit).setMessage(R.string.pa_audit_help).setPositiveButton(android.R.string.ok,null)));
        LinearLayout hero=panel(root);
        LinearLayout header=line(this,true);hero.addView(header,lp(-1,-2));
        header.addView(icon(this,R.drawable.desk_capabilities,blue(this)),lp(dp(this,24),dp(this,24)));gap(header,9);
        header.addView(label(this,getString(R.string.pa_audit_intro),14,ink(this),true),flex());
        gap(hero,6);
        picker=Ui.button(hero,"",v->choose());picker.setTag("special.picker");secondary(picker);
        caption=Ui.text(hero,"",12);caption.setTextIsSelectable(true);
        gap(root,12);
        search=new EditText(this);search.setTag("special.search");search.setHint(R.string.pa_search);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        LinearLayout field=searchBox(root,search);searchDone(search,scroll);
        action(field,R.drawable.desk_clear,getString(R.string.desk_clear),v->search.setText(""));
        LinearLayout options=line(this,true);root.addView(options,lp(-1,-2));
        system=new CheckBox(this);system.setTag("special.system");system.setText(R.string.pa_system);
        system.setTextColor(ink(this));system.setMinHeight(dp(this,48));options.addView(system,flex());
        TextView again=label(this,getString(R.string.pa_refresh),14,blue(this),true);
        pad(again,8,12);again.setGravity(Gravity.CENTER);again.setMinHeight(dp(this,48));options.addView(again);
        again.setOnClickListener(v->load());
        read=Ui.button(root,getString(R.string.pa_read),v->{if(reading)stop();else begin();});read.setTag("special.read");
        status=Ui.text(root,"",13);status.setTag("special.status");
        list=line(this,false);root.addView(list,lp(-1,-2));
        LinearLayout pages=tileRow(this);root.addView(pages,lp(-1,-2));
        back=Ui.button(pages,getString(R.string.pa_prev),v->move(-SIZE));back.setLayoutParams(flex());secondary(back);
        gap(pages,8);
        forward=Ui.button(pages,getString(R.string.pa_next),v->move(SIZE));forward.setLayoutParams(flex());secondary(forward);
        if(saved!=null){
            try{selected=SpecialPolicy.valueOf(saved.getString("type",SpecialPolicy.INSTALL.name()));}
            catch(IllegalArgumentException ignored){}
            system.setChecked(saved.getBoolean("system"));
            offset=saved.getInt("offset");search.setText(saved.getString("query",""));
        }
        system.setOnCheckedChangeListener((b,value)->moveToStart());
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){moveToStart();}
        });
        render();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putBoolean("system",system.isChecked());out.putInt("offset",offset);
        out.putString("query",search.getText().toString());out.putString("type",selected.name());
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){
        super.onResume();visible=true;
        Shell.listen(listener);Shell.connect();session=Shell.connectionIdentity();load();
    }
    @Override protected void onPause(){
        visible=false;generation++;reading=false;Shell.unlisten(listener);
        if(scan!=null)scan.cancel(true);
        if(dialog!=null)dialog.dismiss();
        super.onPause();
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
    private void show(AlertDialog.Builder builder){
        if(!visible||isFinishing()||isDestroyed())return;
        if(dialog!=null)dialog.dismiss();
        dialog=builder.show();
    }
    private void load(){
        if(!visible)return;
        if(scan!=null)scan.cancel(true);
        audit=null;render();
        int token=generation;
        Context app=getApplicationContext();
        scan=worker.submit(()->{
            try{
                SpecialAccess next=SpecialAccess.scan(app);
                Shell.ui(()->{
                    if(!visible||generation!=token)return;
                    audit=next;
                    if(!audit.groups.containsKey(selected))selected=SpecialPolicy.INSTALL;
                    render();
                });
            }catch(RuntimeException unavailable){
                Shell.ui(()->{if(visible&&generation==token)status.setText(R.string.pa_failed);});
            }
        });
    }
    private void moveToStart(){offset=0;if(audit!=null)render();}
    private void move(int distance){
        if(audit==null)return;
        offset=Math.max(0,offset+distance);render();scroll.scrollTo(0,0);
    }
    private void choose(){
        if(audit==null)return;
        List<SpecialPolicy> types=new ArrayList<>(audit.groups.keySet());
        String[] labels=new String[types.size()];
        for(int i=0;i<types.size();i++){
            SpecialPolicy p=types.get(i);
            int count=0;for(AccessPolicy.Row row:audit.groups.get(p))if(system.isChecked()||!row.system)count++;
            labels[i]=getString(R.string.pa_group,names[p.page],count);
        }
        show(new AlertDialog.Builder(this).setTitle(R.string.pa_audit_choose)
                .setSingleChoiceItems(labels,types.indexOf(selected),(d,i)->{
                    d.dismiss();selected=types.get(i);moveToStart();
                }).setNegativeButton(android.R.string.cancel,null));
    }
    private boolean ready(){return session!=null&&Shell.connectionIdentity()==session&&ChangeLog.primaryUser();}
    private void render(){
        generation++;reading=false;
        targets.clear();values.clear();list.removeAllViews();picker.setEnabled(audit!=null);
        read.setEnabled(false);read.setText(R.string.pa_read);
        back.setEnabled(false);forward.setEnabled(false);
        picker.setText(names[selected.page]);caption.setText(selected.permission);
        if(audit==null){status.setText(R.string.pa_scanning);return;}
        String query=ToolSearch.key(search.getText().toString());
        List<AccessPolicy.Row> matches=new ArrayList<>();
        for(AccessPolicy.Row row:audit.groups.get(selected)){
            if(row.system&&!system.isChecked())continue;
            if(query.isEmpty()||ToolSearch.key(row.label+" "+row.pkg).contains(query))matches.add(row);
        }
        if(offset>=matches.size()||offset<0)offset=0;
        int end=Math.min(offset+SIZE,matches.size());
        targets.addAll(matches.subList(offset,end));
        String line=getString(R.string.pa_range,targets.isEmpty()?0:offset+1,end,matches.size());
        if(audit.skipped>0)line+="\n"+getString(R.string.pa_incomplete,audit.skipped);
        if(!ready())line+="\n"+getString(R.string.pa_offline);
        status.setText(line);
        back.setEnabled(offset>0);forward.setEnabled(end<matches.size());read.setEnabled(ready()&&!targets.isEmpty());
        if(targets.isEmpty())Ui.text(list,getString(R.string.pa_audit_empty),14);
        for(AccessPolicy.Row row:targets){
            LinearLayout card=panel(list);gap(list,10);
            LinearLayout title=line(this,true);card.addView(title,lp(-1,-2));
            TextView t=label(this,row.label,16,ink(this),true);t.setMaxLines(2);title.addView(t,flex());
            action(title,R.drawable.desk_chevron,getString(R.string.perm_0),v->details(row,v));
            TextView id=label(this,row.pkg,12,Ui.muted(this),false);id.setTextIsSelectable(true);card.addView(id);
            gap(card,8);
            TextView mode=label(this,getString(R.string.pa_unchecked),14,blue(this),true);
            values.add(mode);card.addView(mode);
            secondary(Ui.button(card,getString(R.string.pa_open),v->AccessLinks.open(this,row.pkg,selected.page)));
            card.setOnClickListener(v->details(row,v));
        }
    }
    private void details(AccessPolicy.Row row,android.view.View from){
        Origin.open(this,from,new Intent(this,PermissionsActivity.class).putExtra("package",row.pkg));
    }
    private void stop(){
        generation++;reading=false;
        read.setText(R.string.pa_read);read.setEnabled(ready()&&!targets.isEmpty());
    }
    private void begin(){
        if(!visible||reading||!ready()||targets.isEmpty())return;
        for(TextView value:values)value.setText(R.string.pa_unchecked);
        reading=true;
        query(++generation,0,session);
    }
    private void query(int token,int index,Object bound){
        if(!reading||token!=generation||!visible)return;
        if(!ready()||bound!=session){render();return;}
        if(index>=targets.size()){stop();return;}
        read.setText(getString(R.string.pa_stop_read,index,targets.size()));
        AccessPolicy.Row target=targets.get(index);
        SpecialPolicy policy=selected;
        Context app=getApplicationContext();
        Shell.background(()->{
            AccessPolicy.Mode value=SpecialAccess.read(app,bound,policy,target);
            Shell.ui(()->{
                if(!visible||token!=generation||!reading)return;
                if(!ready()||session!=bound){render();return;}
                values.get(index).setText(getString(R.string.pa_item,policy.op,modes[value.ordinal()]));
                query(token,index+1,bound);
            });
        });
    }
}
