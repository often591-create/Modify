package com.often591.modify;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Main-thread model survives configuration changes. The worker never holds an Activity. */
final class BenchSession {
    static final class Item {
        final Uri uri;
        String name="";
        long size=-1;
        FileDetector.Result type;
        boolean packageCandidate,exactName;
        FileIntegrity.Result digest;
        BatchRecovery.Issue issue=BatchRecovery.Issue.PENDING;
        boolean full;
        long batch;
        Item(Uri uri){this.uri=uri;}
    }
    final LinkedHashMap<Uri,Item> items=new LinkedHashMap<>();
    final LinkedHashSet<Uri> picked=new LinkedHashSet<>();
    private final ContentResolver resolver;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Job active;
    private long batch;
    Runnable refresh,progress;
    int index,total,notice;
    long bytes;
    boolean hashing;
    BenchManifest reference;
    String outgoing;
    ArrayList<Uri> awaiting;
    final SelectionTrail<Uri> trail=new SelectionTrail<>();
    void step(boolean forward){
        if(busy())return;
        SelectionTrail.Entry<Uri> change=trail.step(forward);
        if(change==null)return;
        List<Uri> missing=new ArrayList<>();
        LinkedHashMap<Uri,Item> restored=new LinkedHashMap<>();
        for(Uri key:change.order){
            Item item=items.get(key);
            if(item==null){missing.add(key);item=new Item(key);}
            restored.put(key,item);
        }
        items.clear();items.putAll(restored);picked.clear();picked.addAll(change.selected);
        reference=null;notice=0;
        if(!missing.isEmpty())scan(missing,false);
    }
    void move(Uri key,int delta){
        if(busy()||Math.abs(delta)!=1)return;
        List<Uri> order=new ArrayList<>(items.keySet());
        int i=order.indexOf(key);
        if(i<0||i+delta<0||i+delta>=order.size())return;
        java.util.Collections.swap(order,i,i+delta);
        LinkedHashMap<Uri,Item> sorted=new LinkedHashMap<>();
        for(Uri u:order)sorted.put(u,items.get(u));
        items.clear();items.putAll(sorted);notice=0;
    }
    BenchSession(Context app){resolver=app.getContentResolver();}
    boolean busy(){return active!=null;}

    void scan(List<Uri> input,boolean full){ scan(input,full,null); }
    void scan(List<Uri> input,boolean full,BenchManifest check){
        if(input.isEmpty()||busy())return;
        reference=check;
        batch++;
        for(Uri uri:input){
            if(!items.containsKey(uri))picked.add(uri);
            // A cancelled recheck must not leave old hashes attached to potentially changed data.
            Item next=new Item(uri),old=items.get(uri);
            if(old!=null){next.name=old.name;next.size=old.size;}
            next.full=full;next.batch=batch;
            items.put(uri,next);
        }
        hashing=full;index=1;total=input.size();bytes=0;notice=0;
        active=new Job(new ArrayList<>(input),full);
        active.start();
        if(refresh!=null)refresh.run();
    }
    void cancel(){
        Job job=active;
        if(job==null)return;
        job.stopped.set(true);
        job.interrupt();
        // Some providers implement cancellation with blocking IPC. Keep it off the UI thread.
        // Never show a successful review if cancellation raced the last UI callback.
        if(job.files.stream().noneMatch(uri->items.get(uri).issue==BatchRecovery.Issue.PENDING))reference=null;
        new Thread(()->{
            AssetFileDescriptor fd=job.reading;
            if(fd!=null)try{fd.close();}catch(IOException|RuntimeException ignored){}
            try{job.signal.cancel();}catch(RuntimeException ignored){}
        },"modify-cancel-read").start();
        active=null;notice=R.string.bench_cancelled;
        if(refresh!=null)refresh.run();
    }
    private final class Job extends Thread {
        volatile AssetFileDescriptor reading;
        final AtomicBoolean stopped=new AtomicBoolean();
        final CancellationSignal signal=new CancellationSignal();
        final List<Uri> files;
        final boolean full;
        long lastUpdate;
        final byte[] head=new byte[FileDetector.HEAD];
        byte[] scratch;
        Job(List<Uri> files,boolean full){
            super("modify-file-workbench");this.files=files;this.full=full;
        }
        @Override public void run(){
            int failed=0;
            for(int n=0;n<files.size()&&!stopped.get();n++){
                Item item=new Item(files.get(n));
                int pos=n+1;publish(pos,0);
                try{read(item,pos);item.issue=BatchRecovery.Issue.NONE;}
                catch(IOException|RuntimeException e){
                    item.issue=BatchRecovery.failure(e);
                    item.type=null;item.digest=null;item.packageCandidate=false;failed++;
                }
                if(stopped.get())return;
                main.post(()->{
                    if(active!=this)return;
                    Item prior=items.get(item.uri);
                    if(item.name.isEmpty())item.name=prior.name;
                    item.full=full;item.batch=prior.batch;
                    items.put(item.uri,item);
                });
            }
            int status=failed>0?R.string.bench_failed:0;
            main.post(()->{
                if(active!=this)return;
                active=null;notice=status;
                if(refresh!=null)refresh.run();
            });
        }
        void publish(int pos,long count){
            long now=SystemClock.elapsedRealtime();
            if(count!=0&&now-lastUpdate<160)return;
            lastUpdate=now;
            main.post(()->{
                if(active!=this)return;
                index=pos;bytes=count;
                if(progress!=null)progress.run();
            });
        }
        void read(Item item,int pos)throws IOException{
            Uri uri=item.uri;
            String[] cols={OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
            try(Cursor c=resolver.query(uri,cols,null,null,null,signal)){
                if(c!=null&&c.moveToFirst()){
                    int name=c.getColumnIndex(cols[0]),size=c.getColumnIndex(cols[1]);
                    if(name>=0){
                        String raw=c.getString(name);
                        item.name=BenchPolicy.clean(raw);
                        item.exactName=!item.name.isEmpty()&&item.name.equals(raw);
                    }
                    if(size>=0&&!c.isNull(size))item.size=c.getLong(size);
                }
            }catch(RuntimeException ignored){/* metadata is optional */}
            signal.throwIfCanceled();
            String mime=null;
            try{mime=resolver.getType(uri);}catch(RuntimeException ignored){}
            try(AssetFileDescriptor fd=resolver.openAssetFileDescriptor(uri,"r",signal)){
                if(fd==null)throw new IOException();
                reading=fd;
                if(stopped.get())throw new IOException();
                try(java.io.InputStream stream=fd.createInputStream()){
                    int used=0;
                    while(used<head.length){
                        signal.throwIfCanceled();
                        int n=stream.read(head,used,head.length-used);
                        if(n<0)break;
                        if(n==0)throw new IOException();
                        used+=n;
                    }
                    item.type=FileDetector.detect(head,used,mime,item.name);
                    ArchiveFormat f=ArchiveFormat.detect(head,used);
                    item.packageCandidate=(f==ArchiveFormat.ZIP||f==ArchiveFormat.RAR||f==ArchiveFormat.RAR5)
                            &&(item.type.kind==FileDetector.Kind.OTHER||item.type.kind==FileDetector.Kind.ARCHIVE);
                    if(full){
                        if(scratch==null)scratch=new byte[128*1024];
                        FileIntegrity.Result r=FileIntegrity.readPrefixed(stream,stopped::get,
                                b->publish(pos,b),true,head,used,scratch);
                        BatchRecovery.verifyLength(item.size,r.bytes);
                        item.size=r.bytes;item.digest=r;
                    }
                }
            }finally{reading=null;}
        }
    }
}
