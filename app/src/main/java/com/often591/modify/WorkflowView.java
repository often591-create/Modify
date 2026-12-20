package com.often591.modify;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static com.often591.modify.Desk.*;

final class WorkflowView {
    final StudioActivity a;
    int options;
    Runnable ruleUpdate=()->{};
    final Map<Integer,String> displayed=new HashMap<>();
    final SharedPreferences.OnSharedPreferenceChangeListener listener=(prefs,key)->{
        if(key==null||key.startsWith("p"))scheduleRefresh();
    };
    private void scheduleRefresh(){
        handler.removeCallbacksAndMessages(null);
        handler.post(this::observe);
    }
    int detail=-1,slot=-1,flags=15,hours;
    String title="";
    boolean editing,charge,run,backoff;
    ArrayList<String> docs=new ArrayList<>();
    EditText name;
    final Handler handler=new Handler(Looper.getMainLooper());
    final Map<Integer,TextView> labels=new HashMap<>();
    final Map<Integer,PlanService.Task> running=new HashMap<>();
    WorkflowView(StudioActivity a){this.a=a;}
    void store(Bundle b){
        if(editing&&name!=null)title=name.getText().toString();
        b.putBoolean("backoff",backoff);b.putInt("options",options);b.putInt("detail",detail);b.putInt("slot",slot);b.putInt("flags",flags);b.putInt("hours",hours);
        b.putBoolean("editing",editing);b.putBoolean("charge",charge);b.putBoolean("run",run);
        b.putString("name",title);b.putStringArrayList("docs",docs);
    }
    void restore(Bundle b){
        backoff=b.getBoolean("backoff");options=b.getInt("options");detail=b.getInt("detail",-1);slot=b.getInt("slot",-1);
        flags=b.getInt("flags",15);hours=b.getInt("hours");
        editing=b.getBoolean("editing");charge=b.getBoolean("charge");run=b.getBoolean("run");
        title=b.getString("name","");docs=b.getStringArrayList("docs");if(docs==null)docs=new ArrayList<>();
    }
    void leave(Runnable next){
        new AlertDialog.Builder(a).setTitle(R.string.studio_unsaved).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,n)->{editing=false;docs.clear();next.run();}).show();
    }
    String s(int id){return a.getString(id);}
    void stop(){PlanService.prefs(a).unregisterOnSharedPreferenceChangeListener(listener);handler.removeCallbacksAndMessages(null);}
    void observe(){
        stop();
        if(!a.resumed||editing||a.tab!=0)return;
        SharedPreferences storage=PlanService.prefs(a);
        storage.registerOnSharedPreferenceChangeListener(listener);
        for(int i=0;i<PlanService.LIMIT;i++){
            if(!Objects.equals(displayed.get(i),storage.getString("p"+i,null))){
                if(detail<0||detail==i){a.draw();return;}
            }
        }
        boolean active=false;
        for(int id:labels.keySet()){
            PlanService.Task work=PlanService.active.get(id);
            if(work!=running.get(id)){a.draw();return;}
            if(work!=null){
                active=true;
                String text=s(R.string.studio_progress)+"  "+work.done+" / "+PlanService.get(a,id).optJSONArray("docs").length();
                labels.get(id).setText(text);
            }
        }
        if(active)handler.postDelayed(this::observe,850);
    }
    void draw(){
        labels.clear();running.clear();ruleUpdate=()->{};
        if(editing){form();return;}
        for(int i=0;i<PlanService.LIMIT;i++)displayed.put(i,PlanService.prefs(a).getString("p"+i,null));
        if(detail>=0){report();observe();return;}
        int free=-1;
        for(int i=0;i<PlanService.LIMIT;i++)if(!PlanService.get(a,i).has("docs")){free=i;break;}
        if(free>=0){
            int n=free;
            LinearLayout head=a.card(R.string.studio_new);a.note(head,R.string.studio_empty);
            Ui.button(head,s(R.string.studio_new),v->edit(n)).setTag("studio.new");
            secondary(Ui.button(head,s(R.string.flow_templates),v->{
                int[] names={R.string.flow_fast,R.string.flow_duplicates,R.string.flow_weekly};
                String[] labels={s(names[0]),s(names[1]),s(names[2])};
                SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(R.string.flow_templates)
                    .setItems(labels,(d,i)->draft(n,i,labels[i]))
                    .setNegativeButton(android.R.string.cancel,null).create(),false);
            }));
        }
        for(int i=0;i<PlanService.LIMIT;i++){
            int id=i;JSONObject p=PlanService.get(a,id);
            if(!p.has("docs"))continue;
            LinearLayout panel=a.card(0);
            panel.addView(label(a,p.optString("title"),19,ink(a),true));
            int h=p.optInt("hours");
            String period=h==0?s(R.string.studio_manual):h+" h"+(p.optBoolean("charge")?" · "+s(R.string.studio_power):"");
            int opts=p.optInt("options");
            if(h>0&&(opts&PlanService.BATTERY)!=0)period+=" · "+s(R.string.field_battery);
            if(h>0&&(opts&PlanService.UNMETERED)!=0)period+=" · "+s(R.string.field_wifi);
            if((opts&PlanService.RETRY)!=0)period+=" · "+s(p.optBoolean("backoff")?R.string.plan_extra:R.string.field_retry);
            Ui.text(panel,period+"  ·  × "+p.optJSONArray("docs").length(),14);
            if(h!=0&&PlanService.scheduler(a).getPendingJob(PlanService.BASE+id)==null)
                Ui.button(panel,s(R.string.studio_queue)+" · "+s(R.string.field_queued),v->{
                    if(!PlanService.schedule(a,id,PlanService.get(a,id)))a.toast(R.string.studio_failed);
                    a.draw();
                });
            if((opts&PlanAlerts.ALERTS)!=0&&h>0&&!PlanAlerts.enabled(a))
                secondary(Ui.button(panel,s(R.string.field_alerts_off),v->PlanAlerts.request(a)));
            PlanService.Task task=PlanService.active.get(i);
            String status=p.optString("state");
            int state=task!=null?R.string.studio_running:"FAILED".equals(status)?R.string.studio_failedstate:
                "PARTIAL".equals(status)?R.string.studio_issue:"RUNNING".equals(status)?R.string.studio_interrupted:
                "CANCELLED".equals(status)?R.string.studio_cancelled:p.has("time")?R.string.studio_report:R.string.studio_offline;
            labels.put(i,Ui.text(panel,s(state)+(p.has("time")?"\n"+new Date(p.optLong("time")):""),14));
            running.put(i,task);
            if(task!=null)a.button(panel,R.string.studio_stop,task::stop);
            else{
                Ui.button(panel,s(R.string.studio_run),v->start(id)).setTag("run."+id);
                if("PARTIAL".equals(status)||"FAILED".equals(status)||"RUNNING".equals(status)){
                    Ui.text(panel,s(R.string.plan_recovery_note),14);
                    secondary(Ui.button(panel,s(R.string.plan_repair),v->{
                        edit(id);
                        options|=PlanService.RETRY;backoff=true;
                        run=true;
                        a.draw();
                    }));
                }
                if(p.has("rows"))a.button(panel,R.string.studio_report,()->{detail=id;a.draw();});
                if(free>=0){
                    final int dest=free;
                    secondary(Ui.button(panel,s(R.string.field_clone),v->{
                        if(PlanService.get(a,dest).has("docs")){a.draw();return;}
                        edit(id,dest);a.toast(R.string.field_clone_note);
                    }));
                }
                LinearLayout actions=line(a,true);panel.addView(actions);
                a.button(actions,R.string.studio_edit,()->edit(id)).setLayoutParams(flex());gap(actions,8);
                a.button(actions,R.string.studio_delete,()->new AlertDialog.Builder(a)
                    .setTitle(R.string.studio_remove).setMessage(p.optString("title"))
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,k)->{
                        PlanService.remove(a,id);a.draw();
                    }).show()).setLayoutParams(flex());
            }
        }
        LinearLayout help=a.card(R.string.studio_start);a.note(help,R.string.studio_learn);
        a.button(help,R.string.studio_more,a::guide);
        observe();
    }
    void draft(int dest,int template,String label){
        if(!PlanService.valid(dest)||PlanService.get(a,dest).has("docs")){a.toast(R.string.flow_no_slot);return;}
        slot=dest;detail=-1;editing=true;docs=new ArrayList<>();title=label;
        run=false;backoff=charge=template==2;
        hours=charge?168:0;
        options=charge?PlanService.RETRY|PlanService.BATTERY|PlanAlerts.ARCHIVE:0;
        flags=template==0?0:BatchFlow.TYPE|(charge?BatchFlow.CHANGES:BatchFlow.DUPLICATES);
        a.draw();
    }
    static ArrayList<String> failed(JSONArray all,List<BatchFlow.Row> rows){
        ArrayList<String> files=new ArrayList<>();
        if(all==null||all.length()!=rows.size())return files;
        for(int i=0;i<rows.size();i++)if(!rows.get(i).ok())files.add(all.optString(i));
        return files;
    }
    void start(int id){
        if(PlanService.start(a,id,null)==null)a.toast(R.string.studio_busy);
        detail=-1;a.draw();
    }
    void edit(int id){edit(id,id);}
    void edit(int id,int dest){
        JSONObject p=PlanService.get(a,id);
        backoff=p.optBoolean("backoff");options=p.optInt("options");slot=dest;editing=true;charge=p.optBoolean("charge");run=!p.has("docs");flags=p.optInt("flags",15);
        hours=p.optInt("hours");title=p.optString("title",s(R.string.studio_reportname)+" "+(id+1));
        if(dest!=id){title="×2 "+title;hours=0;charge=false;run=false;}
        docs=new ArrayList<>();JSONArray list=p.optJSONArray("docs");
        if(list!=null)for(int i=0;i<list.length();i++)docs.add(list.optString(i));
        a.draw();
    }
    void form(){
        LinearLayout p=a.card(R.string.studio_forms);
        name=new EditText(a);name.setText(title);name.setSingleLine();name.setHint(R.string.studio_name);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});p.addView(name);
        a.button(p,R.string.studio_pick,()->{
            title=name.getText().toString();
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try{a.startActivityForResult(intent,StudioActivity.OPEN);}catch(RuntimeException bad){a.toast(R.string.studio_failed);}
        });
        Ui.text(p,s(R.string.studio_chosen)+"   "+docs.size()+" / "+BatchFlow.MAX,15);
        if(!docs.isEmpty())a.button(p,R.string.studio_detail,()->{
            List<String> names=new ArrayList<>();
            for(String u:docs)names.add(Uri.parse(u).getLastPathSegment()==null?"—":Uri.parse(u).getLastPathSegment());
            SearchPicker.show(a,R.string.studio_chosen,names,n->new AlertDialog.Builder(a)
                .setTitle(R.string.studio_delete).setMessage(names.get(n)).setPositiveButton(android.R.string.ok,(d,k)->{
                    title=name.getText().toString();docs.remove(n);a.draw();
                }).setNegativeButton(android.R.string.cancel,null).show());
        });
        Ui.text(p,"SHA-256  ✓",14);
        String[] labels={s(R.string.studio_step),"SHA-512",s(R.string.studio_dup),s(R.string.studio_diff)};
        for(int i=0;i<labels.length;i++){
            int bit=1<<i;
            CheckBox b=new CheckBox(a);b.setText(labels[i]);b.setChecked((flags&bit)!=0);
            b.setOnCheckedChangeListener((x,on)->{flags=on?flags|bit:flags&~bit;ruleUpdate.run();});p.addView(b);
        }
        LinearLayout settings=a.card(R.string.studio_when);
        String[] times=new String[PlanService.HOURS.length];int selected=0;
        for(int i=0;i<times.length;i++){
            times[i]=i==0?s(R.string.studio_manual):PlanService.HOURS[i]+" h";if(PlanService.HOURS[i]==hours)selected=i;
        }
        Spinner period=new Spinner(a);period.setContentDescription(s(R.string.studio_when));
        period.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,times));
        period.setSelection(selected);settings.addView(period,lp(-1,dp(a,52)));
        CheckBox charging=new CheckBox(a);charging.setChecked(charge);charging.setText(R.string.studio_power);
        charging.setOnCheckedChangeListener((v,on)->charge=on);settings.addView(charging);
        CheckBox battery=condition(settings,R.string.field_battery,PlanService.BATTERY);
        CheckBox wifi=condition(settings,R.string.field_wifi,PlanService.UNMETERED);
        CheckBox retry=condition(settings,R.string.field_retry,PlanService.RETRY);
        CheckBox extended=new CheckBox(a);extended.setText(R.string.plan_extra);
        extended.setChecked(backoff);extended.setEnabled(retry.isChecked());settings.addView(extended);
        extended.setOnCheckedChangeListener((v,on)->backoff=on);
        retry.setOnCheckedChangeListener((v,on)->{
            options=on?options|PlanService.RETRY:options&~PlanService.RETRY;
            extended.setEnabled(on);
        });
        period.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,android.view.View v,int index,long id){
                hours=PlanService.HOURS[index];charging.setEnabled(hours>0);battery.setEnabled(hours>0);wifi.setEnabled(hours>0);ruleUpdate.run();
            }
            public void onNothingSelected(AdapterView<?> p){}
        });
        CheckBox now=new CheckBox(a);now.setChecked(run);now.setText(R.string.studio_auto_run);
        now.setOnCheckedChangeListener((v,on)->run=on);settings.addView(now);
        a.note(settings,R.string.field_manual);
        a.note(settings,R.string.studio_jobnote);
        LinearLayout after=a.card(R.string.field_rules);
        a.note(after,R.string.field_alert_info);
        CheckBox changes=condition(after,R.string.field_alert_change,PlanAlerts.CHANGE);
        CheckBox failures=condition(after,R.string.field_alert_fail,PlanAlerts.FAILURE);
        CheckBox duplicates=condition(after,R.string.field_alert_dup,PlanAlerts.DUPLICATE);
        Runnable syncRules=()->{
            changes.setEnabled(hours>0&&(flags&BatchFlow.CHANGES)!=0);
            failures.setEnabled(hours>0);
            duplicates.setEnabled(hours>0&&(flags&BatchFlow.DUPLICATES)!=0);
        };
        ruleUpdate=syncRules;syncRules.run();
        if(!PlanAlerts.enabled(a))secondary(Ui.button(after,s(R.string.field_open_settings),v->PlanAlerts.request(a)));
        condition(after,R.string.field_archive,PlanAlerts.ARCHIVE);
        a.note(after,R.string.field_archive_tip);
        Ui.button(after,s(R.string.plan_preview),v->{
            List<String> steps=new ArrayList<>();
            String trigger=hours==0?s(R.string.studio_manual):hours+" h";
            if(hours>0){
                if(charge)trigger+=" · "+s(R.string.studio_power);
                if((options&PlanService.BATTERY)!=0)trigger+=" · "+s(R.string.field_battery);
                if((options&PlanService.UNMETERED)!=0)trigger+=" · "+s(R.string.field_wifi);
            }
            steps.add(trigger);
            steps.add(s(R.string.studio_chosen)+" × "+docs.size());
            steps.add("SHA-256");
            for(int i=0;i<labels.length;i++)if((flags&(1<<i))!=0)steps.add(labels[i]);
            if((options&PlanService.RETRY)!=0)steps.add(s(backoff?R.string.plan_extra:R.string.field_retry));
            steps.add(s(R.string.studio_report));
            if((options&PlanAlerts.ARCHIVE)!=0)steps.add(s(R.string.field_archive));
            if(run)steps.add(0,s(R.string.studio_auto_run));
            SearchPicker.present(a,new AlertDialog.Builder(a).setTitle(R.string.plan_preview)
                .setMessage(String.join("\n    ↓\n",steps)+"\n\n"+s(R.string.plan_recovery_note))
                .setPositiveButton(android.R.string.ok,null).create(),false);
        }).setTag("workflow.preview");
        Ui.button(after,s(R.string.studio_save),v->{
            title=name.getText().toString().trim();
            if(title.isEmpty()){name.setError(s(R.string.studio_name));return;}
            if(docs.isEmpty()){a.toast(R.string.studio_editgrant);return;}
            JSONObject old=PlanService.get(a,slot);
            boolean changedDocs=!new JSONArray(docs).toString().equals(old.optString("docs"));
            boolean clears=old.optJSONArray("past")!=null&&old.optJSONArray("past").length()>0
                &&(changedDocs||(options&PlanAlerts.ARCHIVE)==0);
            if(clears||old.has("time")&&changedDocs){
                new AlertDialog.Builder(a).setMessage(clears?R.string.field_clear_archive:R.string.studio_keep).setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(android.R.string.ok,(d,k)->save()).show();
            }else save();
        }).setTag("studio.save");
    }
    CheckBox condition(LinearLayout parent,int text,int flag){
        CheckBox b=new CheckBox(a);b.setText(text);b.setChecked((options&flag)!=0);
        b.setTag("condition."+flag);
        b.setOnCheckedChangeListener((v,on)->options=on?options|flag:options&~flag);
        parent.addView(b);return b;
    }
    void receive(Intent data){
        LinkedHashSet<String> all=new LinkedHashSet<>();
        ClipData items=data.getClipData();
        if(items!=null){
            for(int i=0;i<items.getItemCount();i++){
                Uri uri=items.getItemAt(i).getUri();if(uri!=null)all.add(uri.toString());
                if(all.size()>BatchFlow.MAX)break;
            }
        }else if(data.getData()!=null)all.add(data.getData().toString());
        if(all.isEmpty()||all.size()>BatchFlow.MAX){a.toast(R.string.studio_pick);return;}
        for(String u:all)if(!"content".equals(Uri.parse(u).getScheme())||u.length()>4096){a.toast(R.string.studio_denied);return;}
        docs=new ArrayList<>(all);a.draw();
    }
    void save(){
        ContentResolver resolver=a.getContentResolver();Set<String> previous=new HashSet<>();
        JSONArray acquired=new JSONArray();
        try{
            for(UriPermission permission:resolver.getPersistedUriPermissions())if(permission.isReadPermission())previous.add(permission.getUri().toString());
            for(String raw:docs)if(!previous.contains(raw)){
                resolver.takePersistableUriPermission(Uri.parse(raw),Intent.FLAG_GRANT_READ_URI_PERMISSION);
                acquired.put(raw);PlanService.prefs(a).edit().putBoolean("grant:"+raw,true).apply();
            }
        }catch(RuntimeException denied){
            PlanService.releaseUnused(a,acquired);a.toast(R.string.studio_denied);return;
        }
        if((flags&BatchFlow.CHANGES)==0)options&=~PlanAlerts.CHANGE;
        if((flags&BatchFlow.DUPLICATES)==0)options&=~PlanAlerts.DUPLICATE;
        if(hours==0)options&=~PlanAlerts.ALERTS;
        if(!PlanService.save(a,slot,title,docs,flags,hours,charge,options,backoff)){
            PlanService.releaseUnused(a,acquired);a.toast(R.string.studio_failed);return;
        }
        editing=false;docs.clear();
        if(run)start(slot);else a.draw();
    }
    void report(){
        JSONObject p=PlanService.get(a,detail);
        List<BatchFlow.Row> rows=PlanService.read(p);
        LinearLayout head=a.card(R.string.studio_history);
        if(p.optJSONArray("past")!=null&&p.optJSONArray("past").length()>0)
            a.button(head,R.string.field_past,()->PlanAlerts.browse(a,p));
        JSONArray history=p.optJSONArray("history");
        if(history!=null){
            PulseBoard.Trend trend=new PulseBoard.Trend(a);head.addView(trend,lp(-1,dp(a,84)));
            List<String> lines=new ArrayList<>();
            for(int i=history.length()-1;i>=0;i--){
                JSONArray r=history.optJSONArray(i);
                double pct=100d*r.optInt(1)/Math.max(1,r.optInt(2));
                trend.add(pct);
                lines.add(0,new Date(r.optLong(0))+"\n"+r.optInt(1)+"/"+r.optInt(2)+" · "+PulseBoard.number(pct)+"% · "+
                    r.optLong(3)+" B · Δ "+r.optInt(4)+" · ≡ "+r.optInt(5));
            }
            if(!lines.isEmpty()){
                Ui.text(head,lines.get(0),14);
                a.button(head,R.string.studio_history,()->SearchPicker.show(a,R.string.studio_history,lines,n->message(lines.get(n))));
            }
        }
        a.note(head,R.string.studio_explain);
        a.button(head,R.string.studio_retry,()->start(detail));
        ArrayList<String> failedFiles=failed(p.optJSONArray("docs"),rows);
        if(!failedFiles.isEmpty())a.button(head,R.string.flow_separate,()->{
            int dest=0;
            while(dest<PlanService.LIMIT&&PlanService.get(a,dest).has("docs"))dest++;
            if(dest==PlanService.LIMIT){a.toast(R.string.flow_no_slot);return;}
            slot=dest;editing=true;detail=-1;docs=failedFiles;
            charge=false;hours=0;run=false;backoff=true;
            title=s(R.string.studio_retry)+" · "+p.optString("title");
            flags=p.optInt("flags")&~BatchFlow.CHANGES;options=PlanService.RETRY;
            a.draw();
        });
        a.button(head,R.string.studio_send,()->handoff(p,rows));
        a.note(head,R.string.studio_reportnote);
        LinearLayout buttons=line(a,true);head.addView(buttons);
        for(String mode:new String[]{"HTML","CSV"}){
            Button out=Ui.button(buttons,mode,v->{
                boolean html=mode.equals("HTML");
                a.export("Modify-"+p.optLong("time")+(html?".html":".csv"),html?"text/html":"text/csv",
                    html?BatchFlow.report(p.optString("title"),p.optLong("time"),rows):BatchFlow.csv(rows));
            });out.setLayoutParams(flex());gap(buttons,6);
        }
        CheckBox errors=new CheckBox(a);errors.setText(R.string.studio_only);head.addView(errors);
        LinearLayout results=line(a,false);a.content.addView(results);
        Runnable update=()->{
            results.removeAllViews();int i=0;
            for(BatchFlow.Row r:rows){
                i++;if(errors.isChecked()&&r.ok())continue;
                String line="#"+i+"   "+r.name+"\n"+r.status+"   "+r.kind+(r.ok()?" · "+r.bytes+" B":"")+
                    (r.retries>0?" · "+s(R.string.field_attempt):"")+(r.duplicate>0?"   ≡ #"+r.duplicate:"");
                Button item=Ui.button(results,line,v->message(line+"\n\n"+r.sha+"\n\n"+r.extra));
                secondary(item);item.setSingleLine(false);item.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
            }
            if(results.getChildCount()==0)Ui.text(results,s(R.string.depth_none),14);
        };
        errors.setOnCheckedChangeListener((v,on)->update.run());update.run();
    }
    static ArrayList<Uri> eligible(JSONArray docs,List<BatchFlow.Row> rows,boolean unique,boolean changed){
        ArrayList<Uri> selected=new ArrayList<>();
        if(docs==null||docs.length()!=rows.size())return selected;
        Set<String> seen=new HashSet<>();
        for(int i=0;i<rows.size();i++){
            BatchFlow.Row row=rows.get(i);
            if(!row.ok()||changed&&!("NEW".equals(row.status)||"CHANGED".equals(row.status)))continue;
            if(unique&&!seen.add(row.sha))continue;
            selected.add(Uri.parse(docs.optString(i)));
        }
        return selected;
    }
    void handoff(JSONObject p,List<BatchFlow.Row> rows){
        LinearLayout box=line(a,false);pad(box,16,6);
        a.note(box,R.string.studio_handoff);
        CheckBox skip=new CheckBox(a),changed=new CheckBox(a);
        skip.setText(R.string.studio_skip);changed.setText(R.string.studio_newonly);
        box.addView(skip);if((p.optInt("flags")&BatchFlow.CHANGES)!=0)box.addView(changed);
        TextView count=Ui.text(box,"",15);
        Runnable update=()->{
            int n=eligible(p.optJSONArray("docs"),rows,skip.isChecked(),changed.isChecked()).size();
            String t=s(R.string.studio_chosen)+"   "+n;count.setText(t);
        };
        skip.setOnCheckedChangeListener((v,b)->update.run());
        changed.setOnCheckedChangeListener((v,b)->update.run());update.run();
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.studio_send).setView(box)
            .setNegativeButton(android.R.string.cancel,null).create();
        for(String key:new String[]{"WORKBENCH","CONVERT"}){
            Module tool=Module.byName(key);
            a.button(box,tool.title,()->{
                ArrayList<Uri> input=eligible(p.optJSONArray("docs"),rows,skip.isChecked(),changed.isChecked());
                if(input.isEmpty()){a.toast(R.string.studio_notnow);return;}
                String[] names=new String[input.size()];boolean[] selected=new boolean[input.size()];
                for(int i=0;i<input.size();i++){
                    int pos=0;while(pos<rows.size()&&!input.get(i).toString().equals(p.optJSONArray("docs").optString(pos)))pos++;
                    if(pos==rows.size()){a.toast(R.string.studio_failed);return;}
                    names[i]="#"+(pos+1)+"  "+rows.get(pos).name;
                    selected[i]=input.size()<=ConvertPolicy.MAX_IMAGES;
                }
                AlertDialog confirm=new AlertDialog.Builder(a).setTitle(tool.title)
                    .setMultiChoiceItems(names,selected,(d,n,on)->selected[n]=on)
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.studio_launch,null).show();
                confirm.getButton(-1).setOnClickListener(v->{
                    ArrayList<Uri> chosen=new ArrayList<>();
                    for(int i=0;i<selected.length;i++)if(selected[i])chosen.add(input.get(i));
                    if(chosen.isEmpty()||chosen.size()>ConvertPolicy.MAX_IMAGES){a.toast(R.string.studio_handoff);return;}
                    ClipData clip=ClipData.newRawUri("Modify",chosen.get(0));
                    for(int i=1;i<chosen.size();i++)clip.addItem(new ClipData.Item(chosen.get(i)));
                    Intent open=new Intent(a,tool.screen()).setAction(Intent.ACTION_SEND_MULTIPLE)
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM,chosen).setType("*/*");
                    open.setClipData(clip);
                    try{a.startActivity(open);confirm.dismiss();dialog.dismiss();}
                    catch(RuntimeException unavailable){a.toast(R.string.studio_failed);}
                });
            });
        }
        dialog.show();
    }
    void message(String text){
        new AlertDialog.Builder(a).setMessage(text).setPositiveButton(android.R.string.ok,null).show();
    }
}