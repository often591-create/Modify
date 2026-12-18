package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppDiagnosticsActivity extends Activity {
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    private final ExecutorService read=Executors.newSingleThreadExecutor();
    private String pkg;private TextView status,details,memory;private Button refresh,probe,copy,previous,next,liveButton;
    private AppDiagnostics.Snapshot snapshot;private int generation,page;private boolean resumed,busy,live;
    private Object liveSession;
    private Button space,processes;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final AppMemoryTimeline timeline=new AppMemoryTimeline();
    private final MemoryReview review=new MemoryReview();
    private Button reviewButton;
    private final Runnable poll=()->{if(live&&resumed&&!busy)sampleMemory(true);};
    private final Runnable shellChanged=()->{
        Shell.connect();
        if(live&&liveSession!=Shell.connectionIdentity())stopLive(true);
        controls();
    };
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        pkg=getIntent().getStringExtra("package");
        if(!Guard.validPackage(pkg)){finish();return;}
        LinearLayout box=Ui.page(this);
        Desk.top(this,box,getString(R.string.appdiag_title),null);
        status=Ui.text(box,pkg,14);
        refresh=Ui.button(box,getString(R.string.appdiag_refresh),v->load());
        space=Ui.button(box,getString(R.string.apk_space),v->inspectSpace());space.setTag("appdiag.space");
        processes=Ui.button(box,getString(R.string.apk_processes),v->{
            if(snapshot!=null)SpaceReview.processes(this,snapshot);
        });
        Desk.secondary(processes);
        Ui.button(box,getString(R.string.audit_title),v->startActivity(
                new Intent(this,DiagnosticHistoryActivity.class).putExtra("package",pkg)));
        Desk.secondary(Ui.button(box,getString(R.string.case_owner),v->{
            if(!new java.io.File(getCacheDir(),"report-current/"+ReportBundle.INDEX_FILE).isFile()){
                Toast.makeText(this,R.string.case_absent,Toast.LENGTH_LONG).show();
                startActivity(new Intent(this,BugReportActivity.class));return;
            }
            startActivity(new Intent(this,ReportOverviewActivity.class).putExtra("case.pkg",pkg));
        }));
        probe=Ui.button(box,getString(R.string.appdiag_memory),v->sampleMemory(false));
        liveButton=Ui.button(box,getString(R.string.appdiag_live_start),v->{if(live)stopLive(false);else startLive();});
        liveButton.setTag("appdiag.live");
        reviewButton=Ui.button(box,getString(R.string.pss_title),v->MemoryDialog.show(this,review.snapshot()));
        reviewButton.setTag("appdiag.review");Desk.secondary(reviewButton);
        copy=Ui.button(box,getString(R.string.appdiag_copy),v->{
            if(snapshot!=null)Desk.copyReport(this,getString(R.string.appdiag_title),report(snapshot,0,snapshot.components.size(),96_000)+"\n\n"+memory.getText());
        });
        Ui.button(box,getString(R.string.perm_0),v->Origin.open(this,v,new Intent(this,PermissionsActivity.class).putExtra("package",pkg)));
        LinearLayout navigation=Desk.line(this,true);box.addView(navigation);
        previous=Ui.button(navigation,getString(R.string.appdiag_previous),v->{if(page>0){page--;renderPage();}});
        previous.setLayoutParams(Desk.flex());
        next=Ui.button(navigation,getString(R.string.appdiag_next),v->{if(snapshot!=null&&(page+1)*32<snapshot.components.size()){page++;renderPage();}});
        next.setLayoutParams(Desk.flex());
        details=Ui.text(box,"",14);details.setTextIsSelectable(true);
        memory=Ui.text(box,"",14);memory.setTextIsSelectable(true);memory.setTag("appdiag.pss");
        controls();
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(pkg==null)return;Shell.listen(shellChanged);Shell.connect();load();}
    @Override protected void onPause(){resumed=false;stopLive(false);generation++;snapshot=null;Shell.unlisten(shellChanged);super.onPause();}
    @Override protected void onDestroy(){generation++;handler.removeCallbacksAndMessages(null);read.shutdownNow();super.onDestroy();}
    private void finishStaleRead(){
        // Keep at most one submitted read. Do not enable a new request until the old
        // one returns, even if its result was invalidated by stop/pause.
        busy=false;
        if(!resumed||isDestroyed()||isFinishing())return;
        controls();
        if(snapshot==null)load();
    }
    private void controls(){if(refresh==null||probe==null||copy==null)return;
        boolean ready=snapshot!=null&&Shell.ready()&&ChangeLog.primaryUser();
        refresh.setEnabled(!busy&&!live);probe.setEnabled(!busy&&!live&&ready);
        reviewButton.setEnabled(!review.empty());
        if(liveButton!=null){liveButton.setText(live?R.string.appdiag_live_stop:R.string.appdiag_live_start);
            liveButton.setEnabled(live||!busy&&ready);}
        copy.setEnabled(!busy&&snapshot!=null);
        space.setEnabled(!busy&&!live&&snapshot!=null);
        processes.setEnabled(!busy&&snapshot!=null&&!snapshot.components.isEmpty());
        if(previous!=null){previous.setEnabled(snapshot!=null&&page>0&&!busy);
            next.setEnabled(snapshot!=null&&(page+1)*32<snapshot.components.size()&&!busy);}
    }
    private boolean current(int token){return token==generation&&resumed&&!isDestroyed()&&!isFinishing();}
    private void load(){
        if(!resumed||busy||live)return;
        timeline.clear();review.clear();
        int token=++generation;busy=true;snapshot=null;details.setText("");memory.setText("");status.setText(R.string.perm_6);controls();
        Context app=getApplicationContext();read.execute(()->{
            AppDiagnostics.Snapshot result=null;String error="";
            try{result=AppDiagnostics.read(app,pkg);}catch(Exception unavailable){error=AccessPolicy.cleanDescription(unavailable.getMessage());}
            final AppDiagnostics.Snapshot data=result;final String fail=error;
            Shell.ui(()->{
                if(!current(token)){finishStaleRead();return;}
                busy=false;snapshot=data;
                status.setText(pkg+"\n"+(data==null?getString(R.string.appdiag_unavailable)+": "+fail:data.owner.label));
                if(data!=null){page=0;renderPage();}controls();
            });
        });
    }
    private void inspectSpace(){
        if(!resumed||busy||live||snapshot==null)return;
        int token=++generation;busy=true;controls();status.setText(R.string.perm_6);
        AppDiagnostics.Snapshot target=snapshot;
        Context app=getApplicationContext();
        read.execute(()->{
            ApkSpace result=new ApkSpace();
            boolean ok=false;
            try{
                AppExporter.Snapshot installed=AppExporter.inspect(app,pkg);
                if(target.owner.sameBuild(AccessStore.read(app,pkg))&&target.apkBytes==installed.total){
                    for(int i=0;i<installed.paths.length;i++){
                        java.io.File part=new java.io.File(installed.paths[i]);
                        result.inspect(part,"#"+i+" "+ApkSpace.clean(part.getName()));
                    }
                    ok=result.bytes==installed.total&&target.owner.sameBuild(AccessStore.read(app,pkg));
                }
            }catch(Exception unavailable){ok=false;}
            boolean complete=ok;
            Shell.ui(()->{
                if(!current(token)){finishStaleRead();return;}
                String label=pkg+"\n"+target.owner.label;
                busy=false;controls();status.setText(label);
                if(complete)SpaceReview.show(this,result);
                else android.widget.Toast.makeText(this,R.string.apk_space_error,android.widget.Toast.LENGTH_LONG).show();
            });
        });
    }
    private void renderPage(){
        if(snapshot==null)return;
        details.setText(report(snapshot,page*32,Math.min(snapshot.components.size(),(page+1)*32),48_000));
        controls();
    }
    private String report(AppDiagnostics.Snapshot s,int start,int end,int charLimit){
        String unknown=getString(R.string.pa_unknown);
        StringBuilder out=new StringBuilder().append(getString(R.string.appdiag_version)).append(": ").append(s.versionName).append(" (").append(s.version).append(")\n")
                .append("UID: ").append(s.owner.uid).append("\n").append(getString(R.string.appdiag_uid)).append(": ").append(s.uidOwners.isEmpty()?unknown:String.join(", ",s.uidOwners)).append("\n")
                .append("minSdk / targetSdk: ").append(s.minSdk).append(" / ").append(s.owner.target).append("\n")
                .append("APK + splits: ").append(s.apkBytes<0?unknown:s.apkBytes+" bytes").append(" (").append(s.splitCount).append(" split)\n")
                .append(getString(R.string.appdiag_installer)).append(": ").append(s.installer.isEmpty()?unknown:s.installer).append("\n")
                .append("debuggable: ").append(s.debug).append(" · allowBackup: ").append(s.backup).append("\n")
                .append(getString(R.string.appdiag_installed)).append(": ").append(DateFormat.getDateTimeInstance().format(new Date(s.owner.first))).append("\n")
                .append(getString(R.string.appdiag_updated)).append(": ").append(DateFormat.getDateTimeInstance().format(new Date(s.owner.updated))).append("\n")
                .append("SHA-256 (current signers):\n").append(s.certs.isEmpty()?unknown:String.join("\n",s.certs)).append("\n\n")
                .append(getString(R.string.appdiag_components,s.componentCount,s.exportedCount)).append("\n").append(getString(R.string.appdiag_component_note)).append("\n");
        out.append(getString(R.string.appdiag_page,start==end?0:start+1,end,s.components.size())).append("\n");
        for(int i=start;i<end;i++){
            AppDiagnostics.Component c=s.components.get(i);
            out.append("\n").append(c.kind).append(" · ").append(c.exported?"exported":"not exported").append("\n")
                    .append(c.name).append("\n").append("process: ").append(c.process).append(" · state: ").append(c.state).append("\n")
                    .append("permission: ").append(c.gate).append("\n");
            if(out.length()>charLimit){out.setLength(charLimit);out.append("\n").append(getString(R.string.appdiag_clipped));break;}
        }
        if(s.componentCount>s.components.size())out.append("\n").append(getString(R.string.appdiag_omitted,s.componentCount-s.components.size()));
        return out.toString();
    }
    private void startLive(){
        if(!resumed||busy||snapshot==null||live)return;
        Object bound=Shell.connectionIdentity();
        if(bound==null||!ChangeLog.primaryUser())return;
        timeline.clear();review.clear();liveSession=bound;live=true;controls();sampleMemory(true);
    }
    private void stopLive(boolean disconnected){
        if(!live)return;
        live=false;liveSession=null;handler.removeCallbacks(poll);
        // In-flight Binder reads cannot be trusted after a session change or user stop.
        generation++;
        if(memory!=null)memory.setText(memory.getText()+"\n"+getString(disconnected?R.string.appdiag_live_lost:R.string.appdiag_live_stopped));
        controls();
    }
    private void sampleMemory(boolean fromLive){
        if(!resumed||busy||snapshot==null||fromLive!=live)return;
        final AppDiagnostics.Snapshot old=snapshot;final Object session=Shell.connectionIdentity();
        if(fromLive&&session!=liveSession){stopLive(true);return;}
        int token=++generation;busy=true;if(!fromLive||timeline.points().isEmpty())memory.setText(R.string.perm_6);controls();
        Context app=getApplicationContext();read.execute(()->{
            AppMemoryPolicy.Sample result=null;String error="";
            try{result=AppDiagnostics.readMemory(app,old.owner,session);}catch(Exception unavailable){error=AccessPolicy.cleanDescription(unavailable.getMessage());}
            final AppMemoryPolicy.Sample sample=result;final String fail=error;
            Shell.ui(()->{
                if(!current(token)){finishStaleRead();return;}
                busy=false;
                if(sample==null||session!=Shell.connectionIdentity()){
                    memory.setText(getString(R.string.appdiag_unavailable)+": "+fail);
                    if(fromLive)stopLive(true);
                }else{
                    StringBuilder value=new StringBuilder(sample.noProcess?getString(R.string.appdiag_no_process):
                            getString(R.string.appdiag_pss,sample.totalKib)).append("\n").append(DateFormat.getDateTimeInstance().format(new Date()));
                    for(AppMemoryPolicy.Process p:sample.processes)value.append("\n").append(p.name).append(" · PID ").append(p.pid).append(" · ").append(p.pssKib).append(" KiB");
                    if(fromLive){
                        long when=android.os.SystemClock.elapsedRealtime();
                        timeline.add(when,sample.noProcess?-1:sample.totalKib);
                        review.add(when,sample);
                        AppMemoryTimeline.Summary history=timeline.summary();
                        value.append("\n\n").append(getString(R.string.appdiag_live_count,history.points,history.valid));
                        if(history.valid>0)value.append("\n").append(getString(R.string.appdiag_live_summary,history.min,Math.round(history.mean),history.max));
                        java.util.List<AppMemoryTimeline.Point> points=timeline.points();
                        for(int i=Math.max(0,points.size()-10);i<points.size();i++){
                            AppMemoryTimeline.Point point=points.get(i);
                            value.append("\n").append((point.at-points.get(0).at)/1000).append(" s · ")
                                    .append(point.valid()?point.pssKib+" KiB":getString(R.string.appdiag_no_process));
                        }
                        handler.removeCallbacks(poll);handler.postDelayed(poll,AppMemoryTimeline.INTERVAL_MS);
                    }
                    memory.setText(value.toString());
                }controls();
            });
        });
    }
}
