package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Only reads package state. A result never authorizes a write, including a baseline update. */
public final class BatchAuditActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<Result> results = new ArrayList<>();
    private final ArrayList<String> packages = new ArrayList<>();
    private TextView status;
    private ProgressBar progress;
    private Button scan, copy;
    private CheckBox changed;
    private LinearLayout rows;
    private volatile int generation;
    private boolean running;

    private static final class Result {
        final String pkg, report;
        final boolean compared, different;
        Result(String pkg, String report, boolean compared, boolean different) {
            this.pkg=pkg;
            this.report=report;
            this.compared=compared;
            this.different=different;
        }
    }

    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        ArrayList<String> input=getIntent().getStringArrayListExtra("packages");
        if(input==null||input.isEmpty()||input.size()>20){finish();return;}
        for(String pkg:input){
            if(!Guard.validPackage(pkg)||packages.contains(pkg)){finish();return;}
            packages.add(pkg);
        }
        LinearLayout box=Ui.page(this);
        Desk.top(this,box,getString(R.string.pi_scan),null);
        Ui.text(box,getString(R.string.pi_scan_hint),14);
        status=Ui.text(box,"",16);
        status.setTag("batch.summary");
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(packages.size());box.addView(progress);
        LinearLayout tools=Desk.line(this,true);box.addView(tools);
        scan=Ui.button(tools,getString(R.string.pi_again),v->{if(running)stop();else start();});
        scan.setLayoutParams(Desk.flex());Desk.gap(tools,8);
        copy=Ui.button(tools,getString(R.string.audit_copy),v->{
            StringBuilder text=new StringBuilder(status.getText());
            for(Result item:results)if(!changed.isChecked()||item.different)
                text.append("\n\n").append(item.pkg).append('\n').append(item.report);
            Desk.copyReport(this,getString(R.string.pi_scan),text.toString());
        });
        copy.setLayoutParams(Desk.flex());Desk.secondary(copy);
        changed=new CheckBox(this);changed.setText(R.string.pi_changed);changed.setTextColor(Desk.ink(this));
        box.addView(changed);
        rows=Desk.line(this,false);box.addView(rows);
        changed.setOnCheckedChangeListener((v,checked)->{rows.removeAllViews();for(Result r:results)add(r);summary();});
    }

    @Override protected void onResume(){
        super.onResume();
        if(scan!=null && generation==0){Shell.connect();start();}
    }
    @Override protected void onPause(){if(running)stop();super.onPause();}
    @Override protected void onDestroy(){generation++;executor.shutdownNow();super.onDestroy();}

    private void stop(){
        generation++;running=false;summary();
        status.append("\n"+getString(R.string.pi_stopped));
    }
    private void summary(){
        int compared=0,different=0;
        for(Result r:results){if(r.compared)compared++;if(r.different)different++;}
        status.setText(getString(R.string.pi_progress,results.size(),packages.size(),compared,different));
        progress.setProgress(results.size(),Motion.speed(this)>0);
        scan.setText(running?R.string.pi_stop:R.string.pi_again);
        copy.setEnabled(!running&&rows.getChildCount()>0);
    }
    private void add(Result result){
        if(changed.isChecked()&&!result.different)return;
        Ui.card(rows,result.pkg,result.report,v->Origin.open(this,v,new Intent(this,DiagnosticHistoryActivity.class)
                .putExtra("package",result.pkg)));
    }
    private void start(){
        int id=++generation;
        results.clear();rows.removeAllViews();running=true;summary();
        Context app=getApplicationContext();
        Object session=ChangeLog.primaryUser()?Shell.connectionIdentity():null;
        executor.execute(()->{
            for(String pkg:packages){
                if(generation!=id)return;
                Result result=inspect(app,pkg,session);
                runOnUiThread(()->{
                    if(id!=generation||isDestroyed()||isFinishing())return;
                    results.add(result);add(result);
                    if(results.size()==packages.size())running=false;
                    summary();
                });
            }
        });
    }
    private Result inspect(Context app,String pkg,Object session){
        DiagnosticRecord old;
        try{old=DiagnosticArchive.read(app,pkg);}
        catch(Exception damaged){return new Result(pkg,getString(R.string.audit_corrupt),false,false);}
        if(old==null)return new Result(pkg,getString(R.string.pi_missing),false,false);
        try{
            AppDiagnostics.Snapshot data=AppDiagnostics.read(app,pkg);
            DiagnosticRecord now=DiagnosticArchive.capture(app,session==Shell.connectionIdentity()?session:null,data);
            if(!now.matches(old))return new Result(pkg,getString(R.string.audit_mismatch),false,false);
            if(session!=Shell.connectionIdentity())now.opsComplete=false;
            int changes=0,unknown=0;
            Map<String,Integer> counts=new TreeMap<>();
            for(DiagnosticRecord.Line line:now.compare(old)){
                if(line.uncertain)unknown++;
                if(!line.changed())continue;
                changes++;
                String group=line.key.substring(0,line.key.indexOf('/'));
                counts.put(group,counts.getOrDefault(group,0)+1);
            }
            DateFormat date=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
            StringBuilder detail=new StringBuilder(data.owner.label).append("\n")
                    .append(date.format(new Date(old.sampled))).append(" → ").append(date.format(new Date(now.sampled)))
                    .append("\n").append(getString(R.string.pi_short,changes,unknown));
            for(Map.Entry<String,Integer> e:counts.entrySet())detail.append("\n").append(e.getKey()).append(" · ").append(e.getValue());
            if(!old.opsComplete||!now.opsComplete)detail.append("\n").append(getString(R.string.pi_ops));
            if(!old.componentsComplete||!now.componentsComplete)detail.append("\n").append(getString(R.string.pi_components));
            return new Result(pkg,detail.toString(),true,changes>0);
        }catch(Exception error){return new Result(pkg,getString(R.string.pi_unread),false,false);}
    }
}
