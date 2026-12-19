package com.often591.modify;

import static com.often591.modify.Desk.*;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import rikka.shizuku.Shizuku;

/** Current Android user only. PackageManager supplies inventory, Shizuku is needed for changes. */
public final class CapabilityActivity extends Activity {
    private static final int SAVE=62;
    private static final class Retained {
        AccessQueue queue;
        List<AccessStore.Pair> report;
        int permission,tab;
    }
    private Retained retained;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"modify-permission-inventory"));
    private Future<?> scanning;
    private int revision,filter=-1,tab,limit=12;
    private boolean loading,writing,foreground;
    private String[] names,delta;
    private AccessStore.Sample sample;
    private List<AccessStore.Pair> pairs=Collections.emptyList();
    private final ArrayList<AccessStore.Pair> visible=new ArrayList<>();
    private final LinkedHashMap<String,AccessPolicy.Row> selected=new LinkedHashMap<>();
    private TextView state,sub,dates,status,connection;
    private final TextView[] values=new TextView[3],tabs=new TextView[3];
    private Button picker,save,baseline,run,auth,audit;
    private int order;
    private Button sort;
    private CheckBox system;
    private LinearLayout list,bar;
    private EditText search;
    private ScrollView scroll;
    private AlertDialog dialog;
    private final Runnable observer=()->{Shell.connect();refreshIdentity();};
    private final Shizuku.OnRequestPermissionResultListener permission=(code,result)->Shell.ui(()->{
        if(!isDestroyed()){Shell.connect();refreshIdentity();}
    });
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        retained=(Retained)getLastNonConfigurationInstance();
        if(retained==null)retained=new Retained();
        names=getResources().getStringArray(R.array.pa_names);
        delta=getResources().getStringArray(R.array.pa_delta);
        if(saved!=null){tab=saved.getInt("tab");filter=saved.getInt("filter",-1);limit=saved.getInt("limit",12);}
        LinearLayout root=Ui.page(this);scroll=searchViewport(root);
        root.setPadding(dp(this,16),dp(this,6),dp(this,16),dp(this,20));
        top(this,root,getString(R.string.pa_title),v->levels());
        LinearLayout hero=line(this,false);root.addView(hero,lp(-1,-2));pad(hero,17,13);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff101f4c,0xff21458a,0xff145f78});
        bg.setCornerRadius(dp(this,22));hero.setBackground(bg);
        LinearLayout top=line(this,true);hero.addView(top,lp(-1,-2));
        top.addView(icon(this,R.drawable.desk_capabilities,0xff91f7e1),lp(dp(this,24),dp(this,24)));gap(top,8);
        state=label(this,getString(R.string.pa_scanning),16,Color.WHITE,true);top.addView(state,flex());
        gap(hero,8);LinearLayout numbers=line(this,true);hero.addView(numbers,lp(-1,-2));
        String[] captions=getResources().getStringArray(R.array.pa_stats);
        for(int i=0;i<3;i++){
            LinearLayout col=line(this,false);numbers.addView(col,flex());
            values[i]=label(this,"—",25,i==1?0xff85ffe1:Color.WHITE,true);
            values[i].setMaxLines(1);
            values[i].setAutoSizeTextTypeUniformWithConfiguration(12,25,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            col.addView(values[i],lp(-1,dp(this,38)));col.addView(label(this,captions[i],12,0xffe0efff,false));
        }
        gap(hero,7);sub=label(this,getString(R.string.pa_about),12,0xffd8e8ff,false);hero.addView(sub);
        gap(root,9);
        android.content.res.Configuration config=getResources().getConfiguration();
        boolean stack=config.screenWidthDp<350||config.fontScale>=1.3f&&config.screenWidthDp<520;
        LinearLayout authPanel=line(this,!stack);root.addView(authPanel,lp(-1,-2));
        surface(authPanel,paper(this),16,true);authPanel.setPadding(dp(this,13),dp(this,3),dp(this,5),dp(this,3));
        connection=label(this,"",14,ink(this),true);authPanel.addView(connection,stack?lp(-1,-2):flex());gap(authPanel,6);
        auth=Ui.button(authPanel,getString(R.string.pa_connect),v->authorize());
        auth.setLayoutParams(lp(stack?-1:-2,-2));auth.setMinWidth(dp(this,68));auth.setMinimumHeight(dp(this,48));
        auth.setTextSize(14);pad(auth,12,9);
        gap(root,8);LinearLayout actions=stack?line(this,false):row(root);
        if(stack)root.addView(actions,lp(-1,-2));
        audit=button(actions,R.string.pa_audit,v->Origin.open(this,v,new Intent(this,SpecialAccessActivity.class)),false);
        audit.setTag("pa.audit");
        baseline=button(actions,R.string.pa_baseline,v->manageBaseline(),false);
        save=button(actions,R.string.pa_export,v->export(),false);
        for(int i=0;i<actions.getChildCount();i++){
            Button child=(Button)actions.getChildAt(i);child.setTextSize(14);pad(child,4,9);
            if(stack){
                LinearLayout.LayoutParams params=lp(-1,-2);
                if(i>0)params.topMargin=dp(this,6);
                child.setLayoutParams(params);
            }
        }
        dates=label(this,"",12,Ui.muted(this),false);pad(dates,2,7);root.addView(dates,lp(-1,-2));
        bar=line(this,false);root.addView(bar,lp(-1,-2));
        LinearLayout filters=row(root);
        picker=button(filters,R.string.pa_all,v->pickFilter(),false);
        picker.setTag("pa.filter");
        android.graphics.drawable.Drawable choose=getDrawable(R.drawable.desk_chevron);
        if(choose!=null){
            choose=choose.mutate();choose.setTint(blue(this));choose.setBounds(0,0,dp(this,17),dp(this,17));
            picker.setCompoundDrawablesRelative(null,null,choose,null);picker.setCompoundDrawablePadding(dp(this,4));
        }
        action(filters,R.drawable.desk_history,getString(R.string.pa_history),v->history());
        gap(root,8);
        search=new EditText(this);search.setTag("pa.search");search.setHint(R.string.pa_search);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        LinearLayout field=searchBox(root,search);searchDone(search,scroll);
        action(field,R.drawable.desk_clear,getString(R.string.desk_clear),v->search.setText(""));
        LinearLayout choices=row(root);
        int[] titles={R.string.pa_list,R.string.pa_granted,R.string.pa_diff};
        for(int i=0;i<3;i++){
            int t=i;TextView choice=label(this,getString(titles[i]),14,blue(this),true);
            tabs[i]=choice;choice.setGravity(Gravity.CENTER);pad(choice,3,11);choice.setMinHeight(dp(this,49));
            choice.setTag("pa.tab."+i);
            choice.setOnClickListener(v->{
                if(t==2&&(sample==null||sample.time==0)){manageBaseline();return;}
                tab=t;reset();
            });
            choices.addView(choice,flex());
        }
        LinearLayout toggles=row(root);
        system=new CheckBox(this);system.setText(R.string.pa_system);system.setTextColor(ink(this));system.setMinHeight(dp(this,48));
        toggles.addView(system,flex());
        if(saved!=null){system.setChecked(saved.getBoolean("system"));search.setText(saved.getString("query",""));}
        TextView refresh=label(this,getString(R.string.pa_refresh),14,blue(this),true);pad(refresh,10,12);
        refresh.setMinHeight(dp(this,48));refresh.setGravity(Gravity.CENTER);refresh.setOnClickListener(v->load());
        toggles.addView(refresh);
        system.setOnCheckedChangeListener((v,on)->reset());
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){reset();}
        });
        if(saved!=null)order=saved.getInt("order");
        String[] orders=getResources().getStringArray(R.array.cap_orders);
        sort=Ui.secondary(root,orders[order],v->show(new AlertDialog.Builder(this)
                .setSingleChoiceItems(orders,order,(d,i)->{
                    d.dismiss();order=i;sort.setText(orders[i]);limit=12;render();Motion.rows(list);
                })));
        sort.setTag("pa.sort");
        Ui.secondary(root,getString(R.string.perm_pairs),v->jointGrants());
        Ui.secondary(root,getString(R.string.power_permissions),v->distribution());
        Button cross=Ui.secondary(root,getString(R.string.matrix_title),v->{
            if(loading||writing||active()||visible.isEmpty()){toast(R.string.pa_empty);return;}
            new PermissionMatrix(this,names,visible).show();
        });
        cross.setTag("pa.matrix");
        Button changes=Ui.secondary(root,getString(R.string.drift_title),v->drift());
        changes.setTag("pa.drift");
        status=Ui.text(root,"",13);status.setTag("pa.results");
        run=Ui.button(root,"",v->review());run.setTag("pa.review");
        list=line(this,false);root.addView(list,lp(-1,-2));
        Shizuku.addRequestPermissionResultListener(permission);
        if(active()||writing)render();
    }
    private LinearLayout row(LinearLayout parent){
        LinearLayout row=tileRow(this);parent.addView(row,lp(-1,-2));return row;
    }
    private Button button(LinearLayout parent,int text,View.OnClickListener listener,boolean primary){
        boolean first=parent.getChildCount()==0;
        Button b=primary?Ui.button(parent,getString(text),listener):Ui.secondary(parent,getString(text),listener);
        LinearLayout.LayoutParams params=flex();
        if(!first)params.setMarginStart(dp(this,7));b.setLayoutParams(params);return b;
    }
    private boolean active(){return retained.queue!=null&&!retained.queue.complete;}
    private boolean alive(){return !isFinishing()&&!isDestroyed();}
    private boolean canWrite(){return !loading&&!writing&&!active()&&Shell.ready()&&ChangeLog.primaryUser();}
    @Override protected void onResume(){
        super.onResume();foreground=true;Shell.listen(observer);
        if(retained.queue!=null)retained.queue.observer=this::progress;
        refreshIdentity();progress();
        if(!active()&&!writing)load();
    }
    @Override protected void onPause(){foreground=false;Shell.unlisten(observer);super.onPause();}
    @Override protected void onStop(){
        if(retained.queue!=null){retained.queue.observer=null;if(!isChangingConfigurations()&&active())retained.queue.stop();}
        super.onStop();
    }
    @Override public Object onRetainNonConfigurationInstance(){return retained;}
    @Override protected void onSaveInstanceState(Bundle state){
        state.putInt("order",order);
        state.putInt("tab",tab);state.putInt("filter",filter);state.putInt("limit",limit);
        state.putString("query",search.getText().toString());state.putBoolean("system",system.isChecked());
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy(){
        revision++;worker.shutdownNow();
        if(dialog!=null)dialog.dismiss();
        Shizuku.removeRequestPermissionResultListener(permission);super.onDestroy();
    }
    private void toast(int message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    private void show(AlertDialog.Builder builder){
        if(!alive()||!foreground)return;
        if(dialog!=null)dialog.dismiss();
        dialog=builder.show();
    }
    private void note(int title,String message){
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton(R.string.cap_18,null));
    }
    private void guide(){note(R.string.cap_12,getString(R.string.pa_intro)+"\n\n"+getString(R.string.pa_about)+"\n\n"+getString(R.string.cap_13));}
    private void history(){startActivity(new Intent(this,ModuleActivity.class).putExtra("module",Module.HISTORY.name()));}
    private void authorize(){
        try{
            if(Shell.ready()){
                Object token=Shell.connectionIdentity();
                Shell.run(r->{
                    if(!alive()||!foreground)return;
                    boolean confirmed=r.ok&&token==Shell.connectionIdentity()&&("2000".equals(r.output.trim())||"0".equals(r.output.trim()));
                    note(R.string.cap_8,confirmed?getString(R.string.cap_9,"UID "+r.output.trim()):getString(R.string.cap_10,r.output));
                },"/system/bin/id","-u");
            }else if(Shell.running()&&!Shell.granted())Shell.requestPermission(51);
            else Shell.connect();
        }catch(RuntimeException e){note(R.string.cap_0,getString(R.string.cap_7,e.getMessage()));}
        refreshIdentity();
    }
    private void levels(){
        String[] options={getString(R.string.cap_1),getString(R.string.cap_5),getString(R.string.cap_3),
                getString(R.string.cap_4),getString(R.string.pa_special),getString(R.string.cap_14),getString(R.string.cap_15),getString(R.string.cap_12)};
        show(new AlertDialog.Builder(this).setTitle(R.string.pa_levels).setItems(options,(d,w)->{
            if(w==7){guide();return;}
            if(w==0){note(R.string.cap_1,getString(R.string.cap_2));return;}
            if(w==1){note(R.string.cap_5,getString(R.string.cap_11)+"\n\n"+getString(R.string.cap_13));return;}
            if(w==2){
                if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},50);
                else try{startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}
                catch(RuntimeException e){AccessLinks.details(this,getPackageName());}
            }else if(w==3)AccessLinks.details(this,getPackageName());
            else if(w==4)AccessLinks.show(this,getPackageName());
            else if(w==5)startActivity(new Intent(this,AppsActivity.class));
            else try{startActivity(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));}
                catch(RuntimeException e){toast(R.string.desk_unavailable);}
        }).setNegativeButton(android.R.string.cancel,null));
    }
    private Object priorSession;
    private void refreshIdentity(){
        if(!alive()||connection==null)return;
        boolean ready=Shell.ready();
        connection.setText(ready?getString(R.string.pa_connected,Shell.rootServer()?"0":"2000"):
                getString(R.string.cap_16,Shell.connectionMessage()));
        auth.setText(ready?R.string.pa_probe:R.string.pa_connect);
        auth.setContentDescription(getString(ready?R.string.cap_8:R.string.cap_6));
        Object session=Shell.connectionIdentity();
        if(priorSession!=session){priorSession=session;selected.clear();render();}
    }
    private void load(){
        if(writing||active())return;
        int token=++revision;
        if(scanning!=null)scanning.cancel(true);
        selected.clear();loading=true;render();
        if(scroll.isLaidOut())startScan(token);
        else scroll.post(()->startScan(token));
    }
    private void startScan(int token){
        if(!alive()||revision!=token||!foreground)return;
        Context app=getApplicationContext();
        scanning=worker.submit(()->{
            try{
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                AccessStore.Sample next=AccessStore.scan(app);
                List<AccessStore.Pair> rows=AccessStore.pairs(next);
                Shell.ui(()->{
                    if(!alive()||revision!=token)return;
                    sample=next;pairs=rows;loading=false;
                    if(next.time==0&&tab==2)tab=0;
                    render();
                });
            }catch(RuntimeException e){
                Shell.ui(()->{
                    if(!alive()||revision!=token)return;
                    sample=null;pairs=Collections.emptyList();loading=false;render();
                    state.setText(R.string.pa_failed);dates.setText("");
                    for(TextView value:values)value.setText("—");
                    status.setText(R.string.pa_failed);
                });
            }
        });
    }
    private void reset(){limit=12;selected.clear();render();}
    private String driftState(AccessPolicy.Row row,int i){
        return getString(row==null?R.string.drift_absent:!row.has(i)?R.string.drift_none:
                !row.known(i)?R.string.pa_unknown:row.granted(i)?R.string.perm_20:R.string.perm_21);
    }
    private void drift(){
        if(sample==null||loading||writing||active())return;
        if(sample.time==0||sample.broken){manageBaseline();return;}
        PermissionDrift report=new PermissionDrift();
        for(AccessStore.Pair pair:visible)report.add(pair.before,pair.now,pair.tracking,filter);
        if(report.groups.isEmpty()){note(R.string.drift_title,getString(R.string.drift_empty));return;}
        LinearLayout body=line(this,false);Desk.pad(body,16,8);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(body);
        Ui.text(body,getString(R.string.drift_hint),14);
        for(AccessPolicy.Delta kind:report.groups.keySet()){
            List<PermissionDrift.Entry> items=report.groups.get(kind);
            String title=delta[kind.ordinal()]+" · "+items.size();
            secondary(Ui.button(body,title,v->{
                List<String> labels=new ArrayList<>();
                for(PermissionDrift.Entry item:items){
                    AccessPolicy.Row row=item.identity();
                    labels.add(row.label+"\n"+row.pkg+" · "+item.indices.size());
                }
                SearchPicker.show(this,R.string.drift_title,labels,i->{
                    PermissionDrift.Entry item=items.get(i);
                    StringBuilder info=new StringBuilder(item.identity().pkg).append("\n")
                            .append(delta[kind.ordinal()]).append("\n\n").append(getString(R.string.drift_direction));
                    for(int index:item.indices)info.append("\n\n").append(names[index]).append("\n")
                            .append(driftState(item.before,index)).append(" → ").append(driftState(item.now,index));
                    note(R.string.drift_title,info.toString());
                });
            }));
        }
        show(new AlertDialog.Builder(this).setTitle(R.string.drift_title).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null));
    }
    private void jointGrants(){
        if(loading||writing||active()||visible.isEmpty()){toast(R.string.pa_empty);return;}
        ArrayList<AccessPolicy.Row> rows=new ArrayList<>();
        for(AccessStore.Pair p:visible)if(p.now!=null)rows.add(p.now);
        int[][] counts=PermissionIntersection.joint(rows);
        ArrayList<int[]> pairs=new ArrayList<>();
        for(int i=0;i<names.length;i++)for(int k=i+1;k<names.length;k++)
            if(counts[i][k]>0)pairs.add(new int[]{i,k,counts[i][k]});
        if(pairs.isEmpty()){toast(R.string.pa_empty);return;}
        pairs.sort((a,b)->Integer.compare(b[2],a[2]));
        ArrayList<String> labels=new ArrayList<>();
        for(int[] p:pairs)labels.add(names[p[0]]+" + "+names[p[1]]+" · "+p[2]+" / "+rows.size());
        SearchPicker.show(this,R.string.perm_pairs,labels,index->{
            int[] p=pairs.get(index);
            ArrayList<String> apps=new ArrayList<>();
            for(AccessPolicy.Row row:rows)if(row.granted(p[0])&&row.granted(p[1]))
                apps.add(row.label+"\n"+row.pkg);
            SearchPicker.show(this,R.string.perm_pairs,apps,i->note(R.string.perm_pairs,labels.get(index)+"\n"+apps.get(i)));
        });
    }
    private void distribution(){
        if(loading||writing||active()||visible.isEmpty()){toast(R.string.pa_empty);return;}
        int[][] counts=new int[names.length][3];
        ArrayList<Integer> keys=new ArrayList<>();
        for(int i=0;i<names.length;i++){
            for(AccessStore.Pair pair:visible)if(pair.now!=null&&pair.now.has(i)){
                counts[i][0]++;
                if(!pair.now.known(i))counts[i][2]++;
                else if(pair.now.granted(i))counts[i][1]++;
            }
            if(counts[i][0]>0)keys.add(i);
        }
        if(keys.isEmpty()){toast(R.string.pa_empty);return;}
        keys.sort((a,b)->Integer.compare(counts[b][1],counts[a][1]));
        String[] labels=new String[keys.size()];
        for(int j=0;j<labels.length;j++){
            int i=keys.get(j);
            int known=counts[i][0]-counts[i][2];
            String share=known==0?"—":java.text.NumberFormat.getPercentInstance().format((double)counts[i][1]/known);
            labels[j]=getString(R.string.power_permission_line,names[i],counts[i][1],counts[i][0],counts[i][2])
                +"\n"+counts[i][1]+" / "+known+"  ·  "+share;
        }
        show(new AlertDialog.Builder(this).setTitle(R.string.power_permissions).setItems(labels,(d,i)->{
            filter=keys.get(i);reset();Motion.rows(list);
        }).setNegativeButton(android.R.string.cancel,null));
    }
    private void pickFilter(){
        if(sample==null||active()||loading||writing)return;
        String[] labels=new String[names.length+1];labels[0]=getString(R.string.pa_all);
        for(int i=0;i<names.length;i++){
            int granted=0,total=0;
            for(AccessPolicy.Row row:sample.current.values()){
                if(!system.isChecked()&&row.system)continue;
                if(row.has(i))total++;if(row.granted(i))granted++;
            }
            labels[i+1]=getString(R.string.pa_count,names[i],granted,total);
        }
        show(new AlertDialog.Builder(this).setTitle(R.string.pa_choose).setSingleChoiceItems(labels,filter+1,(d,w)->{
            d.dismiss();filter=w-1;reset();
        }).setNegativeButton(android.R.string.cancel,null));
    }
    private void manageBaseline(){
        if(sample==null||active()||loading||writing)return;
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(R.string.pa_baseline).setMessage(R.string.pa_storage)
                .setPositiveButton(sample.time==0?R.string.pa_save:R.string.pa_replace,(d,w)->store(false))
                .setNegativeButton(android.R.string.cancel,null);
        if(sample.time>0||sample.broken)b.setNeutralButton(R.string.pa_clear,(d,w)->
                show(new AlertDialog.Builder(this).setTitle(R.string.pa_clear).setMessage(R.string.pa_confirm_clear)
                        .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.pa_clear,(a,v)->store(true))));
        show(b);
    }
    private void store(boolean remove){
        if(sample==null||active()||loading||writing)return;
        writing=true;render();Context app=getApplicationContext();AccessStore.Sample copy=remove?null:sample;
        Shell.background(()->{
            boolean done;
            try{done=AccessStore.store(app,copy);}catch(RuntimeException e){done=false;}
            boolean ok=done;
            Shell.ui(()->{
                if(!alive())return;
                writing=false;toast(ok?R.string.pa_saved:R.string.pa_failed);load();
            });
        });
    }
    private void export(){
        if(visible.isEmpty()||active()||loading||writing||retained.report!=null)return;
        show(new AlertDialog.Builder(this).setTitle(R.string.pa_export).setMessage(R.string.pa_export_note)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.pa_export,(d,w)->{
            retained.report=new ArrayList<>(visible);retained.permission=filter;retained.tab=tab;
            try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/csv").putExtra(Intent.EXTRA_TITLE,"Modify-permissions-"+System.currentTimeMillis()+".csv"),SAVE);}
            catch(RuntimeException e){retained.report=null;toast(R.string.desk_unavailable);}
        }));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=SAVE)return;
        List<AccessStore.Pair> report=retained.report;retained.report=null;
        if(result!=RESULT_OK)return;
        if(report==null||data==null||data.getData()==null){toast(R.string.pa_failed);return;}
        Uri uri=data.getData();int which=retained.permission,mode=retained.tab;Context app=getApplicationContext();
        writing=true;render();
        Shell.background(()->{
            int msg;
            try{AccessStore.export(app,uri,report,which,mode==1,mode==2);msg=R.string.pa_exported;}
            catch(Exception failed){msg=R.string.pa_failed;}
            int resultMsg=msg;
            Shell.ui(()->{if(alive()){writing=false;toast(resultMsg);load();}});
        });
    }
    private void render(){
        list.removeAllViews();visible.clear();
        picker.setText(filter<0?getString(R.string.pa_all):names[filter]);
        boolean enabled=!loading&&!writing&&!active()&&sample!=null;
        sort.setEnabled(enabled);
        picker.setEnabled(enabled);baseline.setEnabled(enabled);audit.setEnabled(!active());system.setEnabled(!active());
        for(int i=0;i<3;i++){
            boolean on=i==tab;
            tabs[i].setSelected(on);tabs[i].setTextColor(on?blue(this):Ui.muted(this));
            tabs[i].setBackground(on?Ui.round(tint(this),13,this):null);
            tabs[i].setEnabled(!active());
        }
        save.setEnabled(false);run.setVisibility(View.GONE);
        if(sample==null||loading||active()){
            state.setText(active()?R.string.pa_running:R.string.pa_scanning);
            status.setText(active()?R.string.pa_running:R.string.pa_scanning);
            return;
        }
        int apps=0,grants=0,diffs=0;
        String q=ToolSearch.key(search.getText().toString().trim());
        for(AccessStore.Pair pair:pairs){
            AccessPolicy.Row row=pair.row;
            if(!system.isChecked()&&row.system)continue;
            if(pair.now!=null&&row.declared!=0){apps++;if(row.granted!=0)grants++;}
            if(!pair.changes.isEmpty())diffs++;
            if(!pair.matches(filter,tab==1,tab==2))continue;
            if(!q.isEmpty()&&!ToolSearch.key(row.label+" "+row.pkg).contains(q))continue;
            visible.add(pair);
        }
        if(order>0)visible.sort((a,b)->Integer.compare(score(b),score(a)));
        state.setText(system.isChecked()?R.string.pa_everyone:R.string.pa_user);
        values[0].setText(String.valueOf(apps));values[1].setText(String.valueOf(grants));
        values[2].setText(sample.time==0?"—":String.valueOf(diffs));
        sub.setText(sample.skipped>0?getResources().getQuantityString(R.plurals.pa_skipped,sample.skipped,sample.skipped):getString(R.string.pa_about));
        dates.setText(sample.broken?getString(R.string.pa_corrupt):sample.time==0?getString(R.string.pa_no_baseline):
                getString(R.string.pa_date,DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(sample.time))));
        boolean queue=filter>=0&&AccessPolicy.batch(AccessPolicy.permission(filter))&&tab!=2;
        String hint=queue?(canWrite()?getString(R.string.pa_select):getString(R.string.pa_view)):getString(R.string.pa_tip);
        status.setText(getResources().getQuantityString(R.plurals.pa_results,visible.size(),visible.size(),hint));
        save.setEnabled(enabled&&!visible.isEmpty());
        if(visible.isEmpty())Ui.text(list,getString(R.string.pa_empty),15);
        for(int i=0;i<Math.min(limit,visible.size());i++)addRow(visible.get(i),queue&&canWrite());
        if(limit<visible.size())secondary(Ui.button(list,getString(R.string.pa_more),v->{limit+=12;render();}));
        updateRun();
    }
    private int score(AccessStore.Pair pair){
        if(order==3)return pair.changes.size();
        if(pair.now==null)return -1;
        AccessPolicy.Row row=pair.row;
        if(order==1)return Long.bitCount(row.granted);
        if(order==2)return Long.bitCount(row.declared);
        return Long.bitCount(row.declared&~row.known);
    }
    private void addRow(AccessStore.Pair pair,boolean queue){
        AccessPolicy.Row row=pair.row;
        LinearLayout card=panel(list);gap(list,9);
        LinearLayout title=line(this,true);card.addView(title,lp(-1,-2));
        if(queue&&pair.now!=null&&row.eligible(filter,getPackageName())){
            CheckBox check=new CheckBox(this);
            check.setContentDescription(row.pkg);check.setChecked(selected.containsKey(row.pkg));
            check.setOnCheckedChangeListener((v,value)->{
                if(value&&selected.size()>=AccessPolicy.LIMIT){v.setChecked(false);toast(R.string.pa_limit);return;}
                if(value)selected.put(row.pkg,row);else selected.remove(row.pkg);updateRun();
            });
            title.addView(check,lp(dp(this,43),dp(this,48)));
        }
        TextView name=label(this,row.label,16,ink(this),true);name.setMaxLines(2);title.addView(name,flex());
        if(pair.now!=null){
            title.addView(icon(this,R.drawable.desk_chevron,blue(this)),lp(dp(this,19),dp(this,19)));
            card.setOnClickListener(v->Origin.open(this,v,new Intent(this,PermissionsActivity.class).putExtra("package",row.pkg)));
        }
        TextView id=label(this,row.pkg,12,Ui.muted(this),false);id.setTextIsSelectable(true);card.addView(id);
        gap(card,6);
        if(pair.now!=null){
            String summary=filter<0?getString(R.string.pa_count,getString(R.string.pa_granted),
                    Long.bitCount(row.granted),Long.bitCount(row.declared)):
                    getString(R.string.pa_item,names[filter],getString(!row.has(filter)?R.string.pa_removed:!row.known(filter)?
                            R.string.pa_unknown:row.granted(filter)?R.string.perm_20:R.string.perm_21));
            card.addView(label(this,summary,14,blue(this),true));
            if(filter<0&&row.granted!=0){
                StringBuilder text=new StringBuilder();
                for(int i=0;i<names.length;i++)if(row.granted(i)){if(text.length()>0)text.append(" · ");text.append(names[i]);}
                card.addView(label(this,text.toString(),13,Ui.muted(this),false));
            }
        }
        if(!pair.changes.isEmpty()){
            StringBuilder diff=new StringBuilder();
            for(int i:pair.changes){
                if(filter>=0&&i!=filter)continue;
                AccessPolicy.Delta d=AccessPolicy.delta(pair.before,pair.now,i,true);
                if(diff.length()>0)diff.append('\n');
                diff.append(delta[d.ordinal()]);
                if(d==AccessPolicy.Delta.REPLACED||d==AccessPolicy.Delta.NEW||d==AccessPolicy.Delta.NOT_VISIBLE)break;
                diff.append(" · ").append(names[i]);
            }
            if(diff.length()>0){gap(card,4);card.addView(label(this,diff.toString(),13,Ui.dark(this)?0xffffcd9b:0xff994716,true));}
        }
    }
    private void updateRun(){
        run.setVisibility(selected.isEmpty()?View.GONE:View.VISIBLE);run.setEnabled(canWrite());
        if(!selected.isEmpty())run.setText(getResources().getQuantityString(R.plurals.pa_review,selected.size(),selected.size()));
    }
    private void review(){
        if(!canWrite()||selected.isEmpty()||filter<0)return;
        Object token=Shell.connectionIdentity();int i=filter;
        ArrayList<AccessPolicy.Row> targets=new ArrayList<>(selected.values());
        StringBuilder summary=new StringBuilder(getString(R.string.pa_warning,names[i]));
        for(AccessPolicy.Row row:targets)summary.append("\n\n").append(row.label).append("\n").append(row.pkg);
        show(new AlertDialog.Builder(this).setTitle(R.string.pa_review_title).setMessage(summary.toString())
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.pa_revoke,(d,w)->{
            if(!canWrite()||token==null||Shell.connectionIdentity()!=token||i!=filter||!AccessPolicy.distinctTargets(targets,i,getPackageName())){
                toast(R.string.pa_session);return;
            }
            selected.clear();
            retained.queue=new AccessQueue(this,targets,i,token);
            retained.queue.observer=this::progress;
            render();scroll.scrollTo(0,0);progress();retained.queue.next();
        }));
    }
    private void progress(){
        if(!alive()||!foreground)return;
        bar.removeAllViews();
        AccessQueue queue=retained.queue;
        if(queue==null)return;
        if(queue.complete){
            String report=getString(R.string.pa_complete,queue.verified,queue.finished-queue.verified,queue.size()-queue.finished)
                    +"\n\n"+queue.report;
            retained.queue=null;note(R.string.pa_review_title,report);load();return;
        }
        Ui.text(bar,getString(R.string.pa_progress,queue.finished,queue.size()),15);
        Button stop=Ui.button(bar,getString(R.string.pa_stop),v->{queue.stop();v.setEnabled(false);});
        stop.setEnabled(!queue.stopped);secondary(stop);
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(loading||sample==null)return;
        int changes=0,grants=0,unknown=0,hidden=selected.size();
        for(AccessStore.Pair item:visible){
            if(!item.changes.isEmpty())changes++;
            if(item.now==null)continue;
            if(selected.containsKey(item.now.pkg))hidden--;
            grants+=Long.bitCount(item.now.granted);
            unknown+=Long.bitCount(item.now.declared&~item.now.known);
        }
        p.add(R.string.field_visible,visible.size());p.add(R.string.field_changes,changes);
        p.add(R.string.field_grantcount,grants);p.add(R.string.field_missing,unknown);
        p.add(R.string.field_outsidefilter,Math.max(0,hidden));
    }
}
