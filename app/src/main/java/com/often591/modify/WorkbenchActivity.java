package com.often591.modify;

import static com.often591.modify.Desk.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** A temporary, read-only selection. All writes and package review stay in their normal screens. */
public final class WorkbenchActivity extends Activity {
    private static final int PICK=11;
    private static final int LOAD_SUM=12,SAVE_SUM=13;
    private boolean loading;
    private BenchSession session;
    private LinearLayout body;
    private ProgressBar bar;
    private TextView status;
    private boolean picking,ordering;
    private AlertDialog recoveryDialog;
    @Override protected void attachBaseContext(Context c){super.attachBaseContext(Appearance.wrap(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout page=Ui.page(this);
        top(this,page,getString(R.string.bench_title),v->new AlertDialog.Builder(this)
                .setTitle(R.string.bench_title).setMessage(R.string.bench_help)
                .setPositiveButton(android.R.string.ok,null).show());
        body=line(this,false);page.addView(body,lp(-1,-2));
        session=(BenchSession)getLastNonConfigurationInstance();
        ordering=state!=null&&state.getBoolean("ordering");
        picking=state!=null&&state.getBoolean("picking");
        if(session!=null)return;
        session=new BenchSession(getApplicationContext());
        if(state==null){receive(getIntent());return;}
        ArrayList<Uri> files=state.getParcelableArrayList("files");
        ArrayList<Uri> checked=state.getParcelableArrayList("checked");
        if(files!=null&&!files.isEmpty()){
            session.scan(files,false);
            if(checked!=null)session.picked.retainAll(checked);
        }
    }
    @Override public Object onRetainNonConfigurationInstance(){return session;}
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putBoolean("picking",picking);state.putBoolean("ordering",ordering);
        state.putParcelableArrayList("files",new ArrayList<>(session.items.keySet()));
        state.putParcelableArrayList("checked",new ArrayList<>(session.picked));
    }
    @Override protected void onStart(){
        super.onStart();session.refresh=this::render;session.progress=this::progress;
        // A cancelled picker or a trip through Recents cannot change an idle empty session.
        if(!emptyAtStop || !session.items.isEmpty() || session.busy())render();
        emptyAtStop=false;
    }
    private boolean emptyAtStop;
    @Override protected void onStop(){
        emptyAtStop=session.items.isEmpty()&&!session.busy()&&body.getChildCount()>0;
        session.refresh=null;session.progress=null;super.onStop();
    }
    @Override protected void onDestroy(){
        if(recoveryDialog!=null)recoveryDialog.dismiss();
        if(!isChangingConfigurations())session.cancel();
        super.onDestroy();
    }
    private void pick(){
        if(picking||session.busy())return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{picking=true;startActivityForResult(i,PICK);}
        catch(RuntimeException e){picking=false;message(R.string.desk_unavailable);}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==LOAD_SUM||code==SAVE_SUM){
            picking=false;
            String text=session.outgoing;session.outgoing=null;
            ArrayList<Uri> files=session.awaiting;session.awaiting=null;
            if(result!=RESULT_OK)return;
            Uri uri=data==null?null:data.getData();
            if(files==null||!files.equals(selected())||session.busy()||uri==null||!"content".equals(uri.getScheme())
                    ||session.items.containsKey(uri)||(code==SAVE_SUM&&text==null)){message(R.string.sum_error);return;}
            sumDocument(uri,files,text);return;
        }
        if(code!=PICK)return;
        picking=false;
        if(result==RESULT_OK&&data!=null)receive(data);
    }
    private void message(int id){Toast.makeText(this,id,Toast.LENGTH_SHORT).show();}
    private void receive(Intent data){
        if(data.getData()==null&&data.getClipData()==null)return;
        LinkedHashSet<Uri> input=new LinkedHashSet<>();
        if(data.getData()!=null)input.add(data.getData());
        ClipData clip=data.getClipData();
        if(clip!=null){
            if(clip.getItemCount()>ConvertPolicy.MAX_IMAGES){message(R.string.cv_max32);return;}
            for(int i=0;i<clip.getItemCount();i++)input.add(clip.getItemAt(i).getUri());
        }
        for(Uri uri:input)if(uri==null||!"content".equals(uri.getScheme())||uri.toString().length()>2048){
            message(R.string.cv_only_granted);return;
        }
        input.removeAll(session.items.keySet());
        if(input.size()+session.items.size()>ConvertPolicy.MAX_IMAGES){message(R.string.cv_max32);return;}
        if(input.isEmpty()&&(clip!=null||data.getData()!=null)){message(R.string.bench_already);return;}
        session.scan(new ArrayList<>(input),false);
    }
    private ArrayList<Uri> selected(){
        ArrayList<Uri> files=new ArrayList<>();
        for(Uri u:session.items.keySet())if(session.picked.contains(u))files.add(u);
        return files;
    }
    static Intent route(Context c,Class<?> screen,List<Uri> files,String preset){
        Intent i=new Intent(c,screen).setData(files.get(0));
        if(files.size()>1){
            ClipData clip=ClipData.newRawUri("",files.get(0));
            for(int n=1;n<files.size();n++)clip.addItem(new ClipData.Item(files.get(n)));
            i.setClipData(clip);
        }
        if(preset!=null)i.putExtra("bench.format",preset);
        return i;
    }
    private void open(Class<?> screen,String preset){
        ArrayList<Uri> files=selected();
        if(files.isEmpty()||session.busy())return;
        try{startActivity(route(this,screen,files,preset));}
        catch(RuntimeException e){message(R.string.desk_unavailable);}
    }
    private String size(long n){return n<0?"—":Formatter.formatShortFileSize(this,n);}
    private String name(BenchSession.Item i){
        return i.name.isEmpty()?getString(R.string.bench_unnamed):i.name;
    }
    private void progress(){
        if(status==null||!session.busy())return;
        bar.setProgress(session.index-1);
        status.setText(session.hashing?getString(R.string.bench_hash_progress,session.index,session.total,size(session.bytes))
                :getString(R.string.bench_reading,session.index,session.total));
    }
    private void empty(){
        LinearLayout hero=line(this,false);body.addView(hero,lp(-1,-2));
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff112344,0xff234698,0xff4547ad});
        bg.setCornerRadius(dp(this,22));hero.setBackground(bg);pad(hero,20,22);
        hero.addView(icon(this,R.drawable.desk_workbench,0xff77efd7),lp(dp(this,42),dp(this,42)));
        gap(hero,16);hero.addView(label(this,getString(R.string.bench_intro),23,Color.WHITE,true));
        gap(hero,10);hero.addView(label(this,getString(R.string.bench_start),14,0xffdee8ff,false));
        gap(hero,18);
        Button add=Ui.control(this);
        add.setText(R.string.bench_pick);add.setAllCaps(false);add.setTextSize(15);
        add.setMinimumHeight(dp(this,50));add.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        surface(add,Color.WHITE,14,false);add.setTextColor(0xff163d99);pad(add,16,12);
        add.setOnClickListener(v->{Motion.tap(v);pick();});
        LinearLayout.LayoutParams bounds=lp(-1,-2);
        bounds.setMargins(0,dp(this,6),0,dp(this,6));hero.addView(add,bounds);
        gap(body,16);
        TextView guide=label(this,getString(R.string.bench_paths)+"  ›",15,blue(this),true);
        guide.setMinHeight(dp(this,52));guide.setGravity(android.view.Gravity.CENTER);
        surface(guide,tint(this),16,false);
        guide.setOnClickListener(v->{
            int[] titles={R.string.bench_tip_hash,R.string.bench_tip_convert,R.string.bench_tip_install};
            Module[] tools={Module.WORKBENCH,Module.CONVERT,Module.INSTALL};
            String[] options=new String[titles.length];
            for(int i=0;i<titles.length;i++)options[i]=tools[i].title(this)+"\n"+getString(titles[i]);
            SearchPicker.present(this,new AlertDialog.Builder(this).setTitle(R.string.bench_paths)
                .setItems(options,(dialog,index)->{
                    if(index==0){pick();return;}
                    Module target=tools[index];
                    Origin.open(this,guide,new Intent(this,target.screen()).putExtra("module",target.name()));
                }).setNegativeButton(android.R.string.cancel,null).create(),false);
        });
        guide.setContentDescription(guide.getText());
        body.addView(guide,lp(-1,-2));
    }
    private void chooseKeepers(List<Uri> files,BenchPolicy.Groups groups){
        int[] keep=BenchPolicy.keepers(groups);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout box=Desk.line(this,false);Desk.pad(box,16,8);scroll.addView(box);
        Ui.text(box,getString(R.string.depth_keep_note),14);
        java.util.List<android.widget.RadioGroup> allGroups=new java.util.ArrayList<>();
        for(boolean shortest:new boolean[]{true,false}){
            Desk.secondary(Ui.button(box,getString(shortest?R.string.keep_short:R.string.keep_first),v->{
                for(android.widget.RadioGroup row:allGroups){
                    int best=0,length=Integer.MAX_VALUE;
                    for(int k=0;k<row.getChildCount();k++){
                        int index=(Integer)row.getChildAt(k).getTag();
                        String label=name(session.items.get(files.get(index)));
                        int size=label.codePointCount(0,label.length());
                        if(size<length){best=k;length=size;}
                        if(!shortest)break;
                    }
                    if(row.getChildCount()>0)row.check(row.getChildAt(best).getId());
                }
            }));
        }
        for(int n=1;n<=groups.sets;n++){
            final int g=n;
            BenchSession.Item example=session.items.get(files.get(keep[g]));
            Ui.section(box,getString(R.string.bench_group,g)+" · "+size(example.digest.bytes));
            Ui.text(box,"SHA-256  "+example.digest.sha256.substring(0,16)+"…",13);
            android.widget.RadioGroup options=new android.widget.RadioGroup(this);box.addView(options);allGroups.add(options);
            for(int i=0;i<files.size();i++)if(groups.group[i]==g){
                android.widget.RadioButton option=new android.widget.RadioButton(this);
                option.setId(android.view.View.generateViewId());option.setTag(i);
                option.setText(String.format(java.util.Locale.ROOT,"#%d  %s",i+1,name(session.items.get(files.get(i)))));
                options.addView(option);option.setChecked(keep[g]==i);
            }
            options.setOnCheckedChangeListener((group,id)->{
                if(id!=-1)keep[g]=(Integer)group.findViewById(id).getTag();
            });
        }
        new AlertDialog.Builder(this).setTitle(R.string.depth_keep).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                if(session.busy()||!selected().equals(files))return;
                boolean[] remove=BenchPolicy.deselect(groups,keep);
                for(int i=0;i<remove.length;i++)if(remove[i])session.picked.remove(files.get(i));
                session.reference=null;session.notice=R.string.bench_kept;render();
            }).show();
    }
    private void groups(int mode){
        java.util.Map<String,List<BenchSession.Item>> groups=new java.util.TreeMap<>();
        for(BenchSession.Item item:session.items.values()){
            String label=name(item).toLowerCase(java.util.Locale.ROOT);
            String key;
            if(mode==0)key=item.type==null?"—":ConvertLabels.detected(this,item.type.label);
            else if(mode==1){
                int dot=label.lastIndexOf('.');
                key=dot<=0||dot==label.length()-1?"—":label.substring(dot);
            }else if(mode==2){
                long n=item.digest==null?item.size:item.digest.bytes;
                key=n<0?"—":n==0?"0 B":n<1048576?"< 1 MiB":n<104857600?"1 – <100 MiB":n<1073741824?"100 MiB – <1 GiB":"≥ 1 GiB";
            }else if(mode==3){
                if(item.name.isEmpty())continue;
                key=label;
            }else{
                if(item.digest==null)continue;
                key=item.digest.sha256;
            }
            groups.computeIfAbsent(key,k->new ArrayList<>()).add(item);
        }
        List<String> labels=new ArrayList<>();List<List<BenchSession.Item>> data=new ArrayList<>();
        for(java.util.Map.Entry<String,List<BenchSession.Item>> entry:groups.entrySet()){
            List<BenchSession.Item> items=entry.getValue();
            if(mode>=3&&items.size()<2)continue;
            if(mode==4&&items.stream().allMatch(i->i.name.equals(items.get(0).name)))continue;
            long total=0;
            for(BenchSession.Item item:items){
                long bytes=item.digest!=null?item.digest.bytes:item.size;
                if(bytes<0||Long.MAX_VALUE-total<bytes){total=-1;break;}
                total+=bytes;
            }
            labels.add(entry.getKey()+"  × "+items.size()+" · "+size(total));data.add(items);
        }
        if(labels.isEmpty()){message(R.string.bulk_none);return;}
        SearchPicker.show(this,R.string.bulk_title,labels,i->{
            StringBuilder detail=new StringBuilder();
            for(BenchSession.Item item:data.get(i)){
                detail.append(name(item)).append(" · ").append(size(item.digest==null?item.size:item.digest.bytes));
                if(item.digest!=null)detail.append(" · ").append(item.digest.sha256,0,12);
                detail.append('\n');
            }
            new AlertDialog.Builder(this).setTitle(labels.get(i)).setMessage(detail+"\n"+getString(R.string.bulk_help))
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.bulk_apply,(d,w)->{
                    session.picked.clear();for(BenchSession.Item item:data.get(i))session.picked.add(item.uri);
                    session.reference=null;session.notice=0;render();toTop();Motion.rows(body);
                }).show();
        });
    }
    private void selectionBuilder(){
        LinearLayout form=line(this,false);pad(form,16,8);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(form);
        Ui.text(form,getString(R.string.bench_query_note),13);
        android.widget.EditText field=new android.widget.EditText(this);
        field.setSingleLine(true);field.setHint(R.string.power_files);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});
        form.addView(field);
        android.widget.Spinner mode=new android.widget.Spinner(this);
        mode.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            getResources().getStringArray(R.array.bench_sets)));form.addView(mode);
        TextView preview=Ui.text(form,"",15);
        java.util.Set<Uri> result=new java.util.LinkedHashSet<>();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.bench_query_title)
                .setView(scroll).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(d,w)->{
                    session.picked.clear();session.picked.addAll(result);session.reference=null;
                    session.notice=0;render();toTop();Motion.rows(body);
                }).show();
        Runnable update=()->{
            String raw=field.getText().toString().trim();
            SmartQuery query=new SmartQuery(raw,false,true);
            int operation=mode.getSelectedItemPosition(),matches=0;
            long bytes=0;result.clear();
            StringBuilder names=new StringBuilder();
            for(BenchSession.Item item:session.items.values()){
                String text=name(item)+(item.type==null?"":" "+ConvertLabels.detected(this,item.type.label))
                    +(item.digest==null?"":" "+item.digest.sha256+" "+item.digest.sha512);
                boolean found=!raw.isEmpty()&&query.matches(text,item.size,-1,-1,-1);
                if(found)matches++;
                boolean picked=session.picked.contains(item.uri);
                if(operation==1?picked||found:operation==2?picked&&!found:operation==3?picked&&found:found){
                    result.add(item.uri);
                    bytes=bytes<0||item.size<0||item.size>Long.MAX_VALUE-bytes?-1:bytes+item.size;
                    names.append("\n").append(name(item));
                }
            }
            preview.setText(getString(R.string.bench_query_preview,matches,result.size(),size(bytes))+names);
            dialog.getButton(-1).setEnabled(!raw.isEmpty()&&!result.equals(session.picked));
        };
        field.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int after){}
            public void onTextChanged(CharSequence s,int i,int before,int count){}
            public void afterTextChanged(android.text.Editable s){update.run();}
        });
        mode.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> parent,View view,int pos,long id){update.run();}
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        update.run();Motion.rows(form);
    }
    private String issue(BenchSession.Item item){
        switch(item.issue){
            case DENIED:return getString(R.string.batch_denied);
            case MISSING:return getString(R.string.batch_missing);
            case SIZE:return getString(R.string.batch_size);
            case PENDING:return getString(R.string.batch_pending);
            default:return getString(R.string.bench_error);
        }
    }
    private void recovery(BatchRecovery<Uri> plan,ArrayList<Uri> files){
        if(session.busy()||!files.equals(selected()))return;
        BenchManifest manifest=session.reference;
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout content=line(this,false);pad(content,16,8);scroll.addView(content);
        if(manifest!=null)Ui.text(content,getString(R.string.batch_fresh,files.size()),14);
        else Ui.text(content,getString(R.string.batch_plan,plan.retry.size(),plan.retained,
                size(plan.knownBytes),plan.unknown),14);
        for(Uri uri:plan.retry){
            BenchSession.Item item=session.items.get(uri);
            gap(content,9);
            Ui.text(content,"#"+(files.indexOf(uri)+1)+"  "+name(item),15);
            Ui.text(content,issue(item),13);
        }
        recoveryDialog=new AlertDialog.Builder(this).setTitle(R.string.batch_issues).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(manifest!=null?R.string.batch_reverify:R.string.batch_resume,(d,w)->{
                    if(session.busy()||!files.equals(selected())||manifest!=session.reference)return;
                    if(manifest!=null)session.scan(files,true,manifest);
                    else session.scan(plan.retry,plan.hash);
                    toTop();
                }).create();
        if(plan.retained>0&&manifest==null)recoveryDialog.setButton(AlertDialog.BUTTON_NEUTRAL,
                getString(R.string.batch_skip),(d,w)->{
                    if(session.busy()||!files.equals(selected()))return;
                    session.picked.removeAll(plan.retry);session.notice=0;
                    render();toTop();Motion.rows(body);
                });
        recoveryDialog.show();Motion.rows(content);
    }
    private void render(){
        body.removeAllViews();status=null;bar=null;
        if(!session.busy()){
            session.trail.record(session.items.keySet(),session.picked);
            if(session.trail.undo()||session.trail.redo()){
                LinearLayout controls=line(this,true);body.addView(controls,lp(-1,-2));
                for(boolean forward:new boolean[]{false,true}){
                    if(forward)gap(controls,8);
                    Button step=Ui.button(controls,getString(forward?R.string.edit_redo:R.string.edit_undo),v->{
                        session.step(forward);
                        if(session.items.size()<2)ordering=false;
                        render();toTop();Motion.page(body,forward?1:-1);
                    });
                    step.setLayoutParams(flex());secondary(step);step.setTag(forward?"bench.redo":"bench.undo");
                    step.setEnabled(forward?session.trail.redo():session.trail.undo());
                }
                Ui.text(body,getString(R.string.handoff_bench_hint),13);
            }
        }
        if(session.items.isEmpty()){empty();return;}
        LinearLayout actions=panel(body);
        if(session.busy()){
            status=Ui.text(actions,"",16);
            bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(session.total);actions.addView(bar,lp(-1,dp(this,18)));progress();
            secondary(Ui.button(actions,getString(android.R.string.cancel),v->session.cancel()));
            return;
        }
        if(ordering&&session.items.size()>1){orderList(actions);return;}
        ArrayList<Uri> files=selected();
        ArrayList<String> names=new ArrayList<>();
        ArrayList<FileIntegrity.Result> hashes=new ArrayList<>();
        boolean images=true,packages=true,ok=true,complete=true;
        BatchRecovery<Uri> recovery=new BatchRecovery<>();
        long total=0;
        for(Uri u:files){
            BenchSession.Item i=session.items.get(u);
            recovery.add(u,i.issue,i.full,i.size,i.batch);
            names.add(i.exactName?i.name:null);
            hashes.add(i.digest);complete&=i.digest!=null;
            ok&=i.type!=null;images&=i.type!=null&&i.type.kind==FileDetector.Kind.IMAGE;
            packages&=i.packageCandidate;
            total=total<0||i.size<0||i.size>Long.MAX_VALUE-total?-1:total+i.size;
        }
        BenchPolicy.Groups groups=BenchPolicy.group(hashes);
        List<List<Integer>> sameNames=NameGroups.conflicts(names);
        if(!sameNames.isEmpty()){
            String title=getString(R.string.bench_conflicts,sameNames.size());
            secondary(Ui.button(actions,title,v->{
                String[] states=getResources().getStringArray(R.array.bench_outcomes);
                String[] labels=new String[sameNames.size()];
                for(int i=0;i<labels.length;i++){
                    List<Integer> set=sameNames.get(i);
                    labels[i]=names.get(set.get(0))+" × "+set.size()+"\n"+states[NameGroups.outcome(set,hashes)];
                }
                new AlertDialog.Builder(this).setTitle(title).setItems(labels,(d,i)->{
                    List<Integer> set=sameNames.get(i);
                    StringBuilder text=new StringBuilder(getString(R.string.bench_conflict_note));
                    for(int pos:set)text.append("\n\n#").append(pos+1).append("  ").append(names.get(pos))
                        .append("\n").append(size(session.items.get(files.get(pos)).size)).append("\nSHA-256  ")
                        .append(hashes.get(pos)==null?"—":hashes.get(pos).sha256);
                    new AlertDialog.Builder(this).setTitle(labels[i]).setMessage(text)
                        .setPositiveButton(R.string.bench_choose_set,(pick,n)->{
                            session.picked.clear();for(int p:set)session.picked.add(files.get(p));
                            session.notice=0;session.reference=null;render();toTop();Motion.rows(body);
                        }).setNegativeButton(android.R.string.cancel,null).show();
                }).show();
            }));
        }
        TextView count=label(this,getString(R.string.bench_selection,files.size(),session.items.size(),size(total)),18,ink(this),true);
        actions.addView(count);count.setTag("bench.count");
        if(session.notice!=0)Ui.text(actions,getString(session.notice),14);
        if(!recovery.retry.isEmpty()){
            Button retry=Ui.button(actions,getString(R.string.batch_check,recovery.retry.size()),v->recovery(recovery,files));
            retry.setTag("bench.retry");
        }
        if(recovery.mixed)Ui.text(actions,getString(R.string.batch_mixed),14);
        BenchManifest.Review review=session.reference==null?null:session.reference.review(names,hashes);
        if(review!=null){
            gap(actions,6);
            TextView result=label(this,review.exact()?getString(R.string.bench_verified):getString(R.string.bench_summary,
                    review.matches,files.size(),review.missing.size()),15,
                    review.exact()?good():attention(),true);
            result.setTag("bench.verdict");actions.addView(result);
            if(!review.missing.isEmpty())Ui.text(actions,getString(R.string.bench_missing_files,
                    android.text.TextUtils.join("\n",review.missing)),13);
        }
        if(!files.isEmpty()){
            gap(actions,5);
            if(files.size()==1)secondary(Ui.button(actions,getString(R.string.share_diagnostic),v->
                new AlertDialog.Builder(this).setTitle(R.string.share_diagnostic).setMessage(R.string.share_note)
                    .setPositiveButton(R.string.share_open,(d,w)->open(BugReportActivity.class,null))
                    .setNegativeButton(android.R.string.cancel,null).show()));
            if(groups.copies>0){
                TextView result=label(this,getString(R.string.bench_sets,groups.sets,groups.copies,size(groups.bytes)),
                        15,Ui.dark(this)?0xff7ae6d5:0xff006e68,true);
                actions.addView(result);result.setTag("bench.result");gap(actions,5);
                secondary(Ui.button(actions,getString(R.string.depth_keep),v->chooseKeepers(files,groups)));
                Ui.button(actions,getString(R.string.bench_unique),v->{
                    for(int n=0;n<files.size();n++)if(groups.extra[n])session.picked.remove(files.get(n));
                    session.reference=null;session.notice=R.string.bench_kept;render();
                }).setTag("bench.unique");
            }else if(complete)Ui.text(actions,getString(R.string.bench_distinct),14);
            Button scan=pair(actions,complete?R.string.bench_again:R.string.bench_scan,v->{
                session.scan(files,true);toTop();
            },R.string.bench_check_short,v->compare(files),!complete&&groups.copies==0);
            scan.setTag("bench.scan");
            secondary(Ui.button(actions,getString(R.string.sum_load),v->sumPicker(files,null)));
            if(complete)secondary(Ui.button(actions,getString(R.string.sum_save),v->{
                String output=BenchManifest.encode(names,hashes);
                if(output==null)message(R.string.sum_error);else sumPicker(files,output);
            }));
            if(ok){
                pair(actions,R.string.desk_convert,v->open(ConvertActivity.class,null),
                        R.string.bench_zip,v->open(ConvertActivity.class,"FILE_ZIP"));
                if(images)secondary(Ui.button(actions,getString(R.string.bench_pdf),v->open(ConvertActivity.class,"IMAGE_PDF")));
                if(images&&files.size()==1)secondary(Ui.button(actions,getString(R.string.handoff_image),v->open(PhotoGradeActivity.class,null)));
                if(packages)secondary(Ui.button(actions,getString(R.string.bench_review),v->open(InstallActivity.class,null)));
                if(files.size()==1)secondary(Ui.button(actions,getString(R.string.desk_integrity),v->open(IntegrityActivity.class,null)));
                if(files.size()==2)secondary(Ui.button(actions,getString(R.string.byte_compare),v->open(IntegrityActivity.class,null)));
            }else Ui.text(actions,getString(R.string.bench_retry),14);
        }
        gap(body,12);
        boolean all=files.size()==session.items.size();
        pair(body,R.string.bench_add,v->pick(),all?R.string.bench_none:R.string.bench_all,v->{
            if(all)session.picked.clear();else session.picked.addAll(session.items.keySet());
            session.reference=null;session.notice=0;render();
        });
        View.OnClickListener arrange=v->{ordering=true;render();toTop();};
        if(session.items.size()>1){
            secondary(Ui.button(body,getString(R.string.bulk_title),v->new AlertDialog.Builder(this)
                .setTitle(R.string.bulk_title).setItems(R.array.bulk_modes,(dialog,which)->groups(which)).show()));
            secondary(Ui.button(body,getString(R.string.pick_group),v->
                new android.app.AlertDialog.Builder(this).setTitle(R.string.pick_group)
                    .setPositiveButton(R.string.bench_query_title,(dialog,which)->selectionBuilder())
                    .setItems(R.array.pick_filters,(dialog,which)->{
                        for(BenchSession.Item item:session.items.values()){
                            boolean select=which==0?!session.picked.contains(item.uri):
                                which==1?item.type!=null&&item.type.kind==FileDetector.Kind.IMAGE:
                                which==2?item.packageCandidate:which==3?item.size>=10485760L:item.type==null;
                            if(select)session.picked.add(item.uri);else session.picked.remove(item.uri);
                        }
                        session.reference=null;session.notice=0;render();
                    }).show()));
            Button order;
            if(complete&&!files.isEmpty()){
                order=pair(body,R.string.bench_order,arrange,R.string.bench_copy,v->report(files),false);
            }else{
                order=Ui.button(body,getString(R.string.bench_order),arrange);secondary(order);
            }
            order.setTag("bench.order");
        }else if(complete&&!files.isEmpty())secondary(Ui.button(body,getString(R.string.bench_copy),v->report(files)));
        gap(body,8);
        LinearLayout list=panel(body);
        for(BenchSession.Item i:session.items.values()){
            int n=files.indexOf(i.uri);int group=n<0?0:groups.group[n];
            LinearLayout row=line(this,true);list.addView(row,lp(-1,-2));pad(row,0,9);
            CheckBox check=new CheckBox(this);check.setChecked(n>=0);
            check.setContentDescription(name(i));check.setTag("bench.item");
            row.addView(check,lp(dp(this,45),dp(this,48)));
            LinearLayout labels=line(this,false);row.addView(labels,flex());
            TextView title=label(this,name(i),15,ink(this),true);title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(title);
            String meta=i.type==null?issue(i):ConvertLabels.detected(this,i.type.label)+"  ·  "+size(i.size);
            labels.addView(label(this,meta,13,Ui.muted(this),false));
            if(n>=0&&review!=null){
                BenchManifest.Status verdict=review.rows[n];
                int titleId=verdict==BenchManifest.Status.MATCH?R.string.bench_good:
                        verdict==BenchManifest.Status.CHANGED?R.string.bench_changed:
                        verdict==BenchManifest.Status.AMBIGUOUS?R.string.bench_ambiguous:
                        verdict==BenchManifest.Status.UNLISTED?R.string.bench_unlisted:R.string.bench_unknown;
                labels.addView(label(this,getString(titleId),13,verdict==BenchManifest.Status.MATCH?good():attention(),true));
            }
            if(group>0)labels.addView(label(this,getString(R.string.bench_group,group),13,blue(this),true));
            if(i.digest!=null)labels.addView(label(this,"SHA-256  "+i.digest.sha256.substring(0,12)+"…",12,Ui.muted(this),false));
            row.setOnClickListener(v->check.performClick());
            check.setOnCheckedChangeListener((v,on)->{
                if(on)session.picked.add(i.uri);else session.picked.remove(i.uri);
                session.reference=null;session.notice=0;render();
            });
            action(row,R.drawable.desk_info,getString(R.string.desk_tools_help)+" · "+name(i),v->detail(i,meta));
        }
        gap(body,8);
        if(!files.isEmpty())secondary(Ui.button(body,getString(R.string.bench_remove),v->{
            for(Uri uri:files)session.items.remove(uri);
            session.picked.clear();session.reference=null;session.notice=0;render();
        }));
        Ui.text(body,getString(R.string.bench_safe),13);
    }
    private int good(){return Ui.dark(this)?0xff7ae6d5:0xff006e68;}
    private int attention(){return Ui.dark(this)?0xffffc998:0xff9a401a;}
    private void toTop(){
        View page=(View)body.getParent();
        if(page!=null&&page.getParent() instanceof android.widget.ScrollView)
            ((android.widget.ScrollView)page.getParent()).scrollTo(0,0);
    }
    private void orderList(LinearLayout card){
        card.addView(label(this,getString(R.string.bench_order),19,ink(this),true));
        Ui.text(card,getString(R.string.bench_order_tip),14);
        secondary(Ui.button(card,getString(R.string.bench_sort_title),v->
                new android.app.AlertDialog.Builder(this).setItems(R.array.bench_sort_set,(d,i)->{
                    if(session.busy())return;
                    ArrayList<BenchSession.Item> ordered=new ArrayList<>(session.items.values());
                    if(i==0)ordered.sort((a,b)->BatchOrder.compare(name(a),name(b)));
                    if(i==1)ordered.sort((a,b)->Long.compare(b.size,a.size));
                    if(i==2)java.util.Collections.reverse(ordered);
                    session.items.clear();
                    for(BenchSession.Item item:ordered)session.items.put(item.uri,item);
                    session.notice=0;render();Motion.rows(body);
                }).show()));
        Ui.button(card,getString(R.string.bench_done),v->{ordering=false;render();toTop();}).setTag("bench.done");
        int pos=0;
        for(BenchSession.Item i:session.items.values()){
            int number=++pos;gap(card,5);
            LinearLayout row=line(this,true);card.addView(row,lp(-1,-2));
            String prefix=getString(R.string.bench_pos,number,name(i));
            TextView title=label(this,prefix,15,session.picked.contains(i.uri)?ink(this):Ui.muted(this),true);
            title.setTag("bench.pos."+number);title.setMaxLines(3);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(title,flex());
            for(int delta:new int[]{-1,1}){
                String desc=getString(delta<0?R.string.bench_earlier:R.string.bench_later,name(i));
                View arrow=action(row,R.drawable.desk_chevron,desc,v->{
                    session.move(i.uri,delta);render();
                });
                arrow.setTag("bench.move."+number+"."+delta);
                arrow.setRotation(delta*90f);
                if(number+delta<1||number+delta>session.items.size()){
                    arrow.setEnabled(false);arrow.setAlpha(0.25f);
                }
            }
        }
    }
    boolean isOrdering(){return ordering;}
    @Override public void onBackPressed(){
        if(ordering){ordering=false;render();toTop();return;}
        super.onBackPressed();
    }
    private void sumPicker(ArrayList<Uri> files,String text){
        if(picking||loading||session.busy())return;
        boolean save=text!=null;
        Intent intent=new Intent(save?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                .setType(save?"text/plain":"*/*").addCategory(Intent.CATEGORY_OPENABLE);
        if(save)intent.putExtra(Intent.EXTRA_TITLE,"SHA256SUMS.txt");
        session.outgoing=text;session.awaiting=new ArrayList<>(files);picking=true;
        try{startActivityForResult(intent,save?SAVE_SUM:LOAD_SUM);}
        catch(RuntimeException e){picking=false;session.awaiting=null;session.outgoing=null;message(R.string.desk_unavailable);}
    }
    private void sumDocument(Uri uri,ArrayList<Uri> files,String output){
        loading=true;
        if(output==null){session.reference=null;render();}
        Shell.background(()->{
            String text=null;
            try{
                if(output!=null){
                    try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new java.io.IOException();
                        out.write(output.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    text=output;
                }else try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                    text=BenchManifest.read(in);
                }
            }catch(Exception error){text=null;}
            String result=text;
            Shell.ui(()->{
                loading=false;
                if(isFinishing()||isDestroyed())return;
                if(result==null||BenchManifest.parse(result)==null){message(R.string.sum_error);return;}
                if(output!=null){message(R.string.sum_saved);return;}
                if(!files.equals(selected())||session.busy()){message(R.string.sum_error);return;}
                compare(files,result);
            });
        });
    }
    private void compare(ArrayList<Uri> files){compare(files,"");}
    private void compare(ArrayList<Uri> files,String initial){
        LinearLayout form=line(this,false);pad(form,20,8);
        Ui.text(form,getString(R.string.bench_paste),14);
        Ui.text(form,getString(R.string.sum_note),13);
        android.widget.EditText input=new android.widget.EditText(this);
        input.setHint(R.string.bench_example);input.setTextSize(14);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                |android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMaxLines(6);input.setMinLines(3);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setFilters(new android.text.InputFilter[]{(source,start,end,dest,first,last)->{
            // Never truncate a paste into a shorter, apparently valid list.
            if(end-start<=BenchManifest.MAX_TEXT-dest.length()+last-first)return null;
            input.setError(getString(R.string.bench_invalid));return "…";
        }});
        input.setText(initial);form.addView(input,lp(-1,-2));
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.bench_compare).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.bench_verify,null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            BenchManifest check=BenchManifest.parse(input.getText().toString());
            if(check==null){input.setError(getString(R.string.bench_invalid));return;}
            if(session.busy()||!files.equals(selected())){dialog.dismiss();message(R.string.sum_error);return;}
            dialog.dismiss();session.scan(files,true,check);toTop();
        }));
        dialog.show();
    }

    private void detail(BenchSession.Item item,String meta){
        String text=meta;
        if(item.digest!=null)text+="\n\nSHA-256\n"+item.digest.sha256+"\n\nSHA-512\n"+item.digest.sha512;
        AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(name(item)).setMessage(text)
                .setNegativeButton(android.R.string.cancel,null);
        if(item.digest!=null)d.setPositiveButton(R.string.bench_copy,(dlg,which)->report(java.util.Collections.singletonList(item.uri)));
        d.show();
    }
    private void report(List<Uri> files){
        StringBuilder report=new StringBuilder();
        for(Uri u:files){
            BenchSession.Item item=session.items.get(u);
            if(item==null||item.digest==null)return;
            report.append(item.digest.sha256).append("  ").append(name(item)).append('\n');
        }
        copyReport(this,"SHA-256",report.toString());
    }
    private void pair(LinearLayout box,int a,View.OnClickListener one,int b,View.OnClickListener two){
        pair(box,a,one,b,two,false);
    }
    private Button pair(LinearLayout box,int a,View.OnClickListener one,int b,View.OnClickListener two,boolean primary){
        gap(box,5);LinearLayout row=tileRow(this);box.addView(row,lp(-1,-2));gap(box,5);
        Button left=Ui.button(row,getString(a),one);
        if(primary)pad(left,10,12);else secondary(left);
        LinearLayout.LayoutParams params=flex();params.setMargins(0,0,dp(this,9),0);left.setLayoutParams(params);
        Button right=Ui.button(row,getString(b),two);secondary(right);
        params=flex();right.setLayoutParams(params);
        return left;
    }
    public void measurePage(com.often591.modify.PageStats p){
        java.util.Set<String> digests=new java.util.HashSet<>();
        long bytes=0,waste=0;int same=0,known=0;
        for(android.net.Uri id:session.picked){
            BenchSession.Item item=session.items.get(id);
            if(item==null||item.digest==null)continue;
            known++;bytes+=item.digest.bytes;
            if(!digests.add(item.digest.sha256+item.digest.sha512)){same++;waste+=item.digest.bytes;}
        }
        p.add(R.string.field_picked,session.picked.size());p.add(R.string.field_known,known);
        if(known>0){
            p.add(R.string.field_size,bytes," B");p.add(R.string.field_dupes,same);
            p.add(R.string.field_waste,waste," B");p.add("≡",bytes==0?0:100d*waste/bytes,"%");
        }
    }
}
