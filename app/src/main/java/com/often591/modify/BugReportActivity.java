package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * Picks a bug report (ZIP or TXT, hundreds of MB are fine), unpacks only what the analysis needs into
 * the app's private cache and opens the result screen. Nothing leaves the phone.
 */
public final class BugReportActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int PICK_REPORT = 73;
    private static final int PICK_TREE = 74;
    private Button folder,last,clear;
    private android.os.CancellationSignal signal;
    private boolean treeMode;
    /** Upper bound for everything unpacked from one report. */
    private static final long MAX_UNPACKED = 3L << 30;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Button pick, cancel;
    private TextView status;
    private ProgressBar bar;
    private Thread worker;
    private volatile ReportBundle reading;
    private volatile boolean cancelled;
    private volatile long counted, total;
    private FeedbackPolicy.Category feedbackCategory = FeedbackPolicy.Category.GENERAL;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (worker == null) return;
            if(mainPicker!=null){handler.postDelayed(this,200);return;}
            double mb = 1024d * 1024d;
            bar.setProgress(total > 0 ? (int) Math.min(1000, counted * 1000 / total) : 0,Motion.speed(BugReportActivity.this)>0);
            ReportBundle current=reading;
            String message=total > 0
                    ? getString(R.string.rep_progress, counted / mb, total / mb)
                    : getString(R.string.rep_folder_progress, counted / mb);
            status.setText(current!=null&&!current.phase.isEmpty()?getString(R.string.rep_unpack,message):message);
            handler.postDelayed(this, 200);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setTitle(R.string.bug_title);
        LinearLayout box = Ui.page(this);
        Desk.top(this,box,getString(R.string.bug_title),null);
        Ui.text(box, getString(R.string.bug_privacy), 14);
        Ui.text(box, getString(R.string.rep_hint), 14);
        Ui.text(box,getString(R.string.share_instructions),13);
        pick = Ui.button(box, getString(R.string.bug_pick), v -> {
            if (worker != null) return;
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_REPORT);
            } catch (RuntimeException unavailable) {
                feedbackCategory = FeedbackPolicy.Category.LOG_OPEN_FAILED;
                status.setText(R.string.bug_failed);
            }
        });
        folder=Ui.button(box,getString(R.string.rep_folder),v->{
            if(worker!=null)return;
            try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PICK_TREE);}
            catch(RuntimeException error){status.setText(R.string.rep_failed);}
        });
        folder.setTag("reports.folder");
        Desk.secondary(folder);
        cancel = Ui.button(box, getString(R.string.bug_cancel), v -> {
            if (worker == null) return;
            cancelled = true;
            worker.interrupt();
            if(signal!=null)signal.cancel();
            cancel.setEnabled(false);
            status.setText(R.string.bug_cancelling);
        });
        cancel.setEnabled(false);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(android.view.View.GONE);
        box.addView(bar);
        Ui.section(box, getString(R.string.bug_summary));
        status = Ui.text(box, getString(R.string.bug_empty), 15);
        last=Ui.button(box,getString(R.string.bug_last),v->{
            if(worker!=null)return;
            if(new File(getCacheDir(),"report-current/"+ReportBundle.INDEX_FILE).isFile())
                Origin.open(this,v,new Intent(this,ReportOverviewActivity.class));
            else Origin.open(this,v,new Intent(this, LogReportActivity.class).putExtra("reopen", true));
        });
        Desk.secondary(last);
        clear=Ui.button(box,getString(R.string.rep_clear),v->new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.rep_clear).setMessage(R.string.rep_clear_note)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->clearCache()).show());
        Desk.secondary(clear);
        Ui.text(box, getString(R.string.bug_explanation), 14);
        Ui.section(box, getString(R.string.bug_howto_title));
        Ui.text(box, getString(R.string.bug_howto), 14);
        Ui.button(box, getString(R.string.feedback_title), v -> FeedbackDialog.show(this, feedbackCategory));
        if(saved==null&&getIntent().getData()!=null)readReport(getIntent().getData(),false);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request != PICK_REPORT && request != PICK_TREE) || result != RESULT_OK || data == null || worker != null) return;
        readReport(data.getData(),request==PICK_TREE);
    }
    private void readReport(Uri uri,boolean folderInput){
        if(worker!=null)return;
        if (uri == null || !"content".equals(uri.getScheme())) {
            last.setText(R.string.share_prior);
            feedbackCategory = FeedbackPolicy.Category.LOG_OPEN_FAILED;
            status.setText(R.string.bug_failed);
            return;
        }
        feedbackCategory = FeedbackPolicy.Category.GENERAL;
        cancelled = false;
        treeMode=folderInput;
        failReason=null;
        signal=new android.os.CancellationSignal();
        counted = 0;
        total = 0;
        enableInputs(false);
        cancel.setEnabled(true);
        bar.setProgress(0);
        bar.setVisibility(android.view.View.VISIBLE);
        status.setText(R.string.bug_working);
        handler.post(ticker);
        worker = new Thread(() -> {
            String path = null;
            try {
                total = treeMode?0:size(uri);
                if (!cancelled && !Thread.currentThread().isInterrupted()) path = unpack(uri);
            } catch (BugReportFiles.Invalid invalid) {
                failReason = invalid.getMessage();
            } catch (Exception unavailable) {
                failReason = unavailable.getClass().getSimpleName();
                // Provider errors may contain file paths or report contents: do not display or log them.
            }
            final String done = path;
            final boolean validated=reading!=null&&reading.verified;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                worker = null;
                reading=null;
                handler.removeCallbacks(ticker);
                bar.setVisibility(android.view.View.GONE);
                enableInputs(true);
                cancel.setEnabled(false);
                if (cancelled) {
                    last.setText(R.string.share_prior);
                    feedbackCategory = FeedbackPolicy.Category.LOG_CANCELLED;
                    status.setText(R.string.bug_cancelled);
                } else if (done == null) {
                    last.setText(R.string.share_prior);
                    feedbackCategory = FeedbackPolicy.Category.LOG_READ_FAILED;
                    int reason="tooLarge".equals(failReason)?R.string.rep_large:
                            "tooManyEntries".equals(failReason)||"depth".equals(failReason)?R.string.rep_many:
                            "noText".equals(failReason)?R.string.rep_no_text:
                            "nested".equals(failReason)?R.string.rep_inner_failed:
                            "invalidMain".equals(failReason)?R.string.rep_invalid_main:
                            "loading".equals(failReason)?R.string.rep_loading:R.string.rep_failed;
                    status.setText(getString(R.string.rep_reason,getString(reason),failReason==null?"?":failReason));
                } else {
                    feedbackCategory = FeedbackPolicy.Category.LOG_SUMMARY_READY;
                    last.setText(R.string.bug_last);
                    status.setText(validated?R.string.rep_ready:R.string.rep_fragment);
                    startActivity(new Intent(this, ReportOverviewActivity.class));
                }
            });
        }, "modify-report-reader");
        worker.start();
    }

    private void enableInputs(boolean enabled){
        for(Button b:new Button[]{pick,folder,last,clear})b.setEnabled(enabled);
    }
    private void clearCache(){
        if(worker!=null)return;
        getSharedPreferences("marker_counts",0).edit().clear().apply();
        enableInputs(false);
        worker=new Thread(()->{
            boolean ok=true;
            synchronized(BugReportFiles.class){
                for(String name:new String[]{"report-current","report-new","report-old","work","out"}){
                    File dir=new File(getCacheDir(),name);
                    deleteTree(dir);ok&=!dir.exists();
                }
            }
            final boolean success=ok;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                worker=null;enableInputs(true);
                status.setText(success?R.string.rep_cleared:R.string.rep_failed);
            });
        },"report-cleanup");
        worker.start();
    }
    private long size(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (RuntimeException ignored) { }
        return 0;
    }

    /** Short non-sensitive code (exception class or stage), shown so a failure can be told apart without leaking file contents. */
    private volatile String failReason;

    private final class Counting extends FilterInputStream {
        Counting(InputStream in) { super(in); }
        @Override public int read() throws IOException { int r = super.read(); if (r >= 0) counted++; return r; }
        @Override public int read(byte[] b, int off, int len) throws IOException { int r = super.read(b, off, len); if (r > 0) counted += r; return r; }
        @Override public long skip(long n) throws IOException { long r = super.skip(n); counted += r; return r; }
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    private android.app.AlertDialog mainPicker;
    private int chooseMain(java.util.List<ReportBundle.Source> choices)throws IOException{
        String[] labels=new String[choices.size()];
        for(int i=0;i<choices.size();i++){
            ReportBundle.Source src=choices.get(i);
            StringBuilder digest=new StringBuilder();
            for(int j=0;j<6;j++)digest.append(String.format(Locale.ROOT,"%02x",src.sha[j]&255));
            labels[i]=src.name+"\n"+src.evidence.facts.getOrDefault("captured","—")+" · "+sizeText(src.bytes)
                    +"\n"+getString(R.string.structure_device,src.evidence.facts.getOrDefault("ro.product.model","—"),
                            src.evidence.facts.getOrDefault("ro.build.version.release","—"))
                    +"\n"+getString(R.string.structure_detail,src.evidence.structureCount(),src.evidence.extraFields(),src.evidence.lines)
                    +"\nSHA-256 "+digest+"…";
        }
        java.util.concurrent.CountDownLatch closed=new java.util.concurrent.CountDownLatch(1);
        int[] answer={-1};
        runOnUiThread(()->{
            if(cancelled||isFinishing()||isDestroyed()){closed.countDown();return;}
            try{
                android.widget.ListView list=new android.widget.ListView(this);
                TextView hint=new TextView(this);hint.setText(R.string.report_choose_help);Desk.pad(hint,16,10);
                list.addHeaderView(hint,null,false);
                list.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
                list.setOnItemClickListener((parent,view,pos,id)->{
                    int index=pos-list.getHeaderViewsCount();
                    if(mainPicker!=null&&index>=0&&index<labels.length){
                        answer[0]=index;mainPicker.dismiss();
                    }
                });
                mainPicker=new android.app.AlertDialog.Builder(this).setTitle(R.string.report_choose_main)
                    .setView(list)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setOnDismissListener(dialog->{mainPicker=null;closed.countDown();}).create();
                mainPicker.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
                mainPicker.show();
                status.setText(R.string.report_choose_help);
            }catch(RuntimeException unavailable){closed.countDown();}
        });
        try{closed.await();}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException();}
        if(answer[0]<0)cancelled=true;
        return answer[0];
    }
    private String unpack(Uri uri) throws IOException {
        failReason = null;
        // A destroyed screen may still be unwinding a provider read. Do not share its partial files.
        synchronized (BugReportFiles.class) {
            if (cancelled || Thread.currentThread().isInterrupted()) return null;
            File work = new File(getCacheDir(), "report-new");
            deleteTree(work);
            if (!work.mkdirs()) { failReason = "workdir"; return null; }
            boolean success = false;
            try {
                ReportBundle bundle=new ReportBundle(work,MAX_UNPACKED);
                reading=bundle;
                if(treeMode){
                    new ReportTree(getContentResolver(),uri,bundle,Counting::new,signal).read();
                }else{
                    String label="report.txt";
                    try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null,signal)){
                        if(c!=null&&c.moveToFirst()&&!c.isNull(0))label=c.getString(0);
                    }catch(RuntimeException ignored){}
                    try(InputStream raw=getContentResolver().openInputStream(uri)){
                        if(raw==null){failReason="noStream";return null;}
                        bundle.input(new Counting(raw),label);
                    }
                }
                bundle.finish(this::chooseMain);
                if (cancelled || Thread.currentThread().isInterrupted()) return null;
                File current=new File(getCacheDir(),"report-current"),previous=new File(getCacheDir(),"report-old");
                deleteTree(previous);
                if(current.exists()&&!current.renameTo(previous))throw new IOException();
                if(!work.renameTo(current)){
                    if(previous.exists()&&!previous.renameTo(current))throw new BugReportFiles.Invalid("restore");
                    throw new IOException();
                }
                success = true;
                deleteTree(previous);
                return current.getPath();
            } finally {
                if (!success) deleteTree(work);
            }
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(ticker);
        cancelled = true;
        if(mainPicker!=null)mainPicker.dismiss();
        if (worker != null) worker.interrupt();
        if(signal!=null)signal.cancel();
        super.onDestroy();
    }

    static String sizeText(long b) {
        if (b >= 1L << 20) return String.format(Locale.ROOT, "%.1f MB", b / 1048576d);
        if (b >= 1024) return String.format(Locale.ROOT, "%.0f KB", b / 1024d);
        return b + " B";
    }
    public void measurePage(com.often591.modify.PageStats p){
        long current=counted,limit=total;if(current<=0&&limit<=0)return;
        p.add(R.string.field_read,current," B");
        if(limit>0){p.add(R.string.field_unread,Math.max(0,limit-current)," B");p.add("Σ",100d*current/limit,"%");}
    }
}
