package com.often591.modify;

import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** A plan contains only read grants chosen in the system picker. No shell operations. */
public final class PlanService extends JobService {
    static final int BASE=20100, LIMIT=8;
    static final int BATTERY=1, UNMETERED=2, RETRY=4;
    static final int[] HOURS={0,1,6,12,24,168};
    private static final ExecutorService pool=Executors.newFixedThreadPool(2);
    static final class Task {
        final AtomicBoolean cancel=new AtomicBoolean();
        volatile int done;
        volatile CancellationSignal signal;
        void stop(){cancel.set(true);CancellationSignal s=signal;if(s!=null)s.cancel();}
    }
    static final Map<Integer,Task> active=new ConcurrentHashMap<>();
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("batch2",0);}
    static JSONObject get(Context c,int slot){
        try{return new JSONObject(prefs(c).getString("p"+slot,"{}"));}
        catch(JSONException bad){return new JSONObject();}
    }
    static boolean valid(int slot){return slot>=0&&slot<LIMIT;}
    static JobScheduler scheduler(Context c){return c.getSystemService(JobScheduler.class);}
    static boolean schedule(Context c,int slot,JSONObject p){
        try{
            JobScheduler jobs=scheduler(c);
            if(p.optInt("hours")==0){jobs.cancel(BASE+slot);return true;}
            int options=p.optInt("options");
            JobInfo job=new JobInfo.Builder(BASE+slot,new ComponentName(c,PlanService.class))
                .setPeriodic(p.getInt("hours")*3600000L, Math.max(300000L,p.getInt("hours")*180000L)).setRequiresCharging(p.getBoolean("charge"))
                .setRequiresBatteryNotLow((options&BATTERY)!=0)
                .setRequiredNetworkType((options&UNMETERED)!=0?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_NONE)
                .setPersisted(true).build();
            return jobs.schedule(job)==JobScheduler.RESULT_SUCCESS;
        }catch(Exception unavailable){return false;}
    }
    private static boolean sameInputs(JSONArray previous,List<String> docs){
        if(previous==null||previous.length()!=docs.size())return false;
        for(int i=0;i<docs.size();i++)if(!docs.get(i).equals(previous.opt(i)))return false;
        return true;
    }
    static synchronized boolean save(Context c,int slot,String title,List<String> docs,int flags,int hours,boolean charge){
        return save(c,slot,title,docs,flags,hours,charge,0);
    }
    static synchronized boolean save(Context c,int slot,String title,List<String> docs,int flags,int hours,boolean charge,int options){
        return save(c,slot,title,docs,flags,hours,charge,options,false);
    }
    static synchronized boolean save(Context c,int slot,String title,List<String> docs,int flags,int hours,boolean charge,int options,boolean backoff){
        if(options<0||options>127)return false;
        if(!valid(slot)||active.containsKey(slot)||title.trim().isEmpty()||title.length()>60||
           docs.isEmpty()||docs.size()>BatchFlow.MAX||new HashSet<>(docs).size()!=docs.size()||flags<0||flags>15)return false;
        boolean allowed=false;
        for(int h:HOURS)allowed|=hours==h;
        if(!allowed)return false;
        for(String doc:docs)if(doc.length()>4096||!"content".equals(Uri.parse(doc).getScheme()))return false;
        JSONObject old=get(c,slot);
        try{
            JSONObject plan=new JSONObject();
            JSONArray urls=new JSONArray(docs);
            plan.put("docs",urls).put("title",title.trim()).put("flags",flags).put("hours",hours).put("charge",charge).put("options",options).put("backoff",backoff&&(options&RETRY)!=0);
            boolean same=sameInputs(old.optJSONArray("docs"),docs);
            if(same){
                if((options&PlanAlerts.ARCHIVE)!=0)plan.put("past",old.opt("past"));
                for(String field:new String[]{"baseline","rows","time","history","state"})plan.put(field,old.opt(field));
            }
            if(!schedule(c,slot,plan))return false;
            if(!prefs(c).edit().putString("p"+slot,plan.toString()).commit()){
                schedule(c,slot,old);prefs(c).edit().putString("p"+slot,old.toString()).apply();return false;
            }
            PlanAlerts.clear(c,slot);
            if(!same)releaseUnused(c,old.optJSONArray("docs"));
            return true;
        }catch(Exception bad){return false;}
    }
    static synchronized void releaseUnused(Context c,JSONArray previous){
        if(previous==null)return;
        Set<String> keep=new HashSet<>();
        for(int slot=0;slot<LIMIT;slot++){
            JSONArray docs=get(c,slot).optJSONArray("docs");
            if(docs!=null)for(int i=0;i<docs.length();i++)keep.add(docs.optString(i));
        }
        for(int i=0;i<previous.length();i++){
            String doc=previous.optString(i);
            if(!keep.contains(doc)&&prefs(c).getBoolean("grant:"+doc,false)){
                try{c.getContentResolver().releasePersistableUriPermission(Uri.parse(doc),Intent.FLAG_GRANT_READ_URI_PERMISSION);}
                catch(RuntimeException ignored){}
                prefs(c).edit().remove("grant:"+doc).apply();
            }
        }
    }
    static synchronized void remove(Context c,int slot){
        if(!valid(slot)||active.containsKey(slot))return;
        JSONObject old=get(c,slot);
        PlanAlerts.clear(c,slot);scheduler(c).cancel(BASE+slot);
        prefs(c).edit().remove("p"+slot).apply();
        releaseUnused(c,old.optJSONArray("docs"));
    }
    static List<BatchFlow.Row> read(JSONObject plan){
        List<BatchFlow.Row> rows=new ArrayList<>();
        JSONArray all=plan.optJSONArray("rows");
        if(all!=null)for(int i=0;i<all.length();i++){
            JSONObject data=all.optJSONObject(i);if(data==null)continue;
            BatchFlow.Row r=new BatchFlow.Row();
            r.name=data.optString("name");r.kind=data.optString("kind");r.sha=data.optString("sha");
            r.extra=data.optString("extra");r.status=data.optString("status");r.bytes=data.optLong("bytes");
            r.retries=data.optInt("retries");r.duplicate=data.optInt("duplicate");rows.add(r);
        }
        return rows;
    }
    static JSONObject record(JSONObject plan,List<BatchFlow.Row> rows,long now)throws JSONException{
        PlanAlerts.remember(plan);
        JSONArray saved=new JSONArray(),base=new JSONArray();
        JSONArray prev=plan.optJSONArray("baseline");
        int i=0,pass=0,changed=0,dupes=0;
        long size=0;
        for(BatchFlow.Row r:rows){
            saved.put(new JSONObject().put("name",r.name).put("kind",r.kind).put("sha",r.sha).put("extra",r.extra)
                .put("status",r.status).put("bytes",r.bytes).put("retries",r.retries).put("duplicate",r.duplicate));
            base.put(r.ok()?r.sha:prev==null?"":prev.optString(i));
            if(r.ok()){pass++;size+=r.bytes;}
            if(r.duplicate>0)dupes++;
            if("CHANGED".equals(r.status))changed++;
            i++;
        }
        JSONArray history=plan.optJSONArray("history"),next=new JSONArray();
        next.put(new JSONArray().put(now).put(pass).put(i).put(size).put(changed).put(dupes));
        if(history!=null)for(int k=0;k<Math.min(29,history.length());k++)next.put(history.opt(k));
        return plan.put("history",next).put("rows",saved).put("baseline",base).put("time",now)
            .put("state",pass==i?"OK":"PARTIAL");
    }
    static synchronized Task start(Context context,int slot,Runnable callback){
        return start(context,slot,callback,false);
    }
    private static synchronized Task start(Context context,int slot,Runnable callback,boolean scheduled){
        Context c=context.getApplicationContext();
        JSONObject p=get(c,slot);
        JSONArray docs=p.optJSONArray("docs");
        if(!valid(slot)||docs==null||active.containsKey(slot))return null;
        Task task=new Task();active.put(slot,task);
        try{p.put("state","RUNNING");}catch(JSONException ignored){}
        prefs(c).edit().putString("p"+slot,p.toString()).apply();
        pool.execute(()->{
            try{
                ContentResolver resolver=c.getContentResolver();
                Map<Integer,String> last=new HashMap<>();
                JSONArray baseline=p.optJSONArray("baseline");
                if(baseline!=null)for(int i=0;i<baseline.length();i++)
                    if(!baseline.optString(i).isEmpty())last.put(i,baseline.optString(i));
                List<BatchFlow.Row> rows=BatchFlow.run(new BatchFlow.Source(){
                    @Override public String name(int i)throws IOException{
                        task.signal=new CancellationSignal();
                        if(task.cancel.get())throw new InterruptedIOException();
                        try(Cursor cur=resolver.query(Uri.parse(docs.optString(i)),new String[]{OpenableColumns.DISPLAY_NAME},
                            null,null,null,task.signal)){
                            if(cur!=null&&cur.moveToFirst())return cur.getString(0);
                        }catch(RuntimeException ignored){}
                        return "#"+(i+1);
                    }
                    @Override public InputStream open(int i)throws IOException{
                        if(task.cancel.get())throw new InterruptedIOException();
                        android.content.res.AssetFileDescriptor fd=resolver.openAssetFileDescriptor(Uri.parse(docs.optString(i)),"r",task.signal);
                        if(fd==null)throw new FileNotFoundException();
                        try{return fd.createInputStream();}catch(IOException|RuntimeException e){fd.close();throw e;}
                    }
                },docs.length(),p.optInt("flags"),last,task.cancel::get,n->task.done=n,
                    (p.optInt("options")&RETRY)==0?null:new BatchFlow.Recovery(){
                        int current=-1,attempt;
                        public int limit(){return p.optBoolean("backoff")?3:1;}
                        public void waitBeforeRetry() throws InterruptedIOException{
                            if(current!=task.done){current=task.done;attempt=0;}
                            int ticks=20<<attempt++;
                            for(int i=0;i<ticks;i++){
                                if(task.cancel.get())throw new InterruptedIOException();
                                SystemClock.sleep(100);
                            }
                        }
                    });
                if(!task.cancel.get())record(p,rows,System.currentTimeMillis());
            }catch(Exception failed){try{p.put("state","FAILED");}catch(JSONException ignored){}}
            finally{
                synchronized(PlanService.class){
                    if(task.cancel.get()){
                        JSONObject old=get(c,slot);
                        try{old.put("state","CANCELLED");}catch(JSONException ignored){}
                        prefs(c).edit().putString("p"+slot,old.toString()).apply();
                    }else prefs(c).edit().putString("p"+slot,p.toString()).apply();
                    if(scheduled&&!task.cancel.get())PlanAlerts.notifyResult(c,slot,p);
                    active.remove(slot);
                }
                if(callback!=null)new Handler(Looper.getMainLooper()).post(callback);
            }
        });
        return task;
    }
    private final Map<Integer,JobParameters> jobs=new HashMap<>();
    private final Map<Integer,Task> owners=new HashMap<>();
    @Override public boolean onStartJob(JobParameters params){
        int slot=params.getJobId()-BASE;
        if(!valid(slot)||get(this,slot).optInt("hours")==0)return false;
        Task t=start(this,slot,()->{
            if(jobs.get(slot)==params){jobs.remove(slot);owners.remove(slot);jobFinished(params,false);}
        },true);
        if(t==null)return false;
        jobs.put(slot,params);owners.put(slot,t);return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        int slot=params.getJobId()-BASE;
        if(jobs.get(slot)==params){jobs.remove(slot);Task t=owners.remove(slot);if(t!=null)t.stop();}
        return true;
    }
}