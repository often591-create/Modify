package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/** Read only. No Shizuku, broad storage grant, file copy or network request. */
public final class IntegrityActivity extends Activity {
    private static final int PICK_A = 301, PICK_B = 302;
    private Button selectA, selectB, cancel, copy256, copy512;
    private EditText expected;
    private TextView status, resultA, resultB, verdict;
    private ProgressBar progress;
    private Button reset;
    private Button differences;
    private Button binary;
    private Button retryButton;
    private Retry retry;
    private static final class Retry {
        final int request,message;
        final Uri source,follow;
        Retry(int request,Uri source,Uri follow,int message){
            this.request=request;this.source=source;this.follow=follow;this.message=message;
        }
    }
    @Override public Object onRetainNonConfigurationInstance(){
        Job job=active;
        if(job!=null&&job.request!=0)
            return new Retry(job.request,job.source,job.follow,R.string.integrity_cancelled);
        return retry;
    }
    private Uri sourceA,sourceB;
    private Uri queued;
    private FileIntegrity.Result a, b;
    private Job active;
    private int pendingPicker;

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Appearance.wrap(base)); }
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setTitle(R.string.integrity_title);
        if (saved != null) {
            a = restore(saved, "a"); b = restore(saved, "b");
            sourceA=saved.getParcelable("docA");sourceB=saved.getParcelable("docB");
            pendingPicker = saved.getInt("picker");
        }
        LinearLayout box = Ui.page(this);
        Desk.top(this,box,getString(R.string.integrity_title),null);
        Ui.text(box, getString(R.string.integrity_intro), 14).setTextColor(Ui.muted(this));
        Ui.section(box, getString(R.string.integrity_a));
        selectA = Ui.button(box, getString(R.string.integrity_pick_a), v -> pick(PICK_A));
        resultA = Ui.text(box, "", 14); resultA.setTextIsSelectable(true);
        copy256 = Ui.button(box, getString(R.string.integrity_copy256), v -> copy(a == null ? null : a.sha256));
        copy512 = Ui.button(box, getString(R.string.integrity_copy512), v -> copy(a == null ? null : a.sha512));
        Ui.section(box, getString(R.string.integrity_expected));
        expected = new EditText(this);
        expected.setSingleLine(true);
        expected.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        expected.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        expected.setHint(R.string.integrity_hint);
        // LengthFilter alone can silently truncate a bad paste to a valid digest.
        expected.setFilters(new android.text.InputFilter[]{(source, start, end, dest, from, to) -> {
            int remaining = 512 - dest.length() + to - from;
            if (end - start <= remaining) return null;
            if (remaining <= 0) {
                expected.setError(getString(R.string.integrity_invalid));
                return "";
            }
            return source.subSequence(start, start + remaining - 1).toString() + "…";
        }});
        box.addView(expected);
        Desk.secondary(Ui.button(box,getString(R.string.hash_line),v->checksum()));
        Desk.secondary(Ui.button(box,getString(R.string.hash_list),v->manifest()));
        if (saved != null) expected.setText(saved.getString("expected", ""));
        Ui.section(box, getString(R.string.integrity_b));
        selectB = Ui.button(box, getString(R.string.integrity_pick_b), v -> pick(PICK_B));
        resultB = Ui.text(box, "", 14); resultB.setTextIsSelectable(true);
        verdict = Ui.text(box, "", 16); verdict.setTextIsSelectable(true);
        differences=Ui.button(box,getString(R.string.digest_detail),v->differences());
        Desk.secondary(differences);
        binary=Ui.button(box,getString(R.string.byte_compare),v->new android.app.AlertDialog.Builder(this)
            .setTitle(R.string.byte_compare).setMessage(R.string.byte_note).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->compareBytes()).show());
        binary.setTag("hash.bytes");
        Ui.section(box, getString(R.string.integrity_progress));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        box.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        status = Ui.text(box, getString(R.string.integrity_ready), 14);
        retryButton=Ui.button(box,"",v->{
            Retry attempt=retry;
            if(attempt==null||active!=null||pendingPicker!=0)return;
            queued=attempt.follow;begin(attempt.request,attempt.source);
        });
        retryButton.setTag("hash.retry");Desk.secondary(retryButton);
        if(getLastNonConfigurationInstance() instanceof Retry){
            retry=(Retry)getLastNonConfigurationInstance();
            if(retry.request==PICK_B&&a==null)retry=null;
            if(retry!=null)status.setText(retry.message);
        }else if(a!=null)status.setText(R.string.integrity_done);
        cancel = Ui.button(box, getString(R.string.integrity_cancel), v -> cancelActive());
        reset=Ui.button(box,getString(R.string.hash_reset),v->{
            if(active==null&&pendingPicker==0){
                a=b=null;retry=null;queued=sourceA=sourceB=null;expected.setText("");progress.setProgress(0);status.setText(R.string.integrity_ready);render();
            }
        });
        Desk.secondary(reset);
        expected.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { render(); }
            public void afterTextChanged(Editable e) {}
        });
        render();
        if (saved == null && getIntent().getData() != null) {
            String hash = getIntent().getStringExtra("expected");
            if (hash != null && FileIntegrity.expected(hash) != null) expected.setText(hash);
            android.content.ClipData clip=getIntent().getClipData();
            if(clip!=null&&clip.getItemCount()==2&&getIntent().getData().equals(clip.getItemAt(0).getUri()))
                queued=clip.getItemAt(1).getUri();
            begin(PICK_A, getIntent().getData());
        }
    }
    private android.app.AlertDialog auditInput,auditResults,auditDetail;
    private void manifest(){
        if(active!=null||pendingPicker!=0)return;
        if(a==null){status.setText(R.string.integrity_wait_a);android.widget.Toast.makeText(this,R.string.integrity_wait_a,android.widget.Toast.LENGTH_SHORT).show();return;}
        EditText text=new EditText(this);text.setMaxLines(6);
        text.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        text.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        auditInput=new android.app.AlertDialog.Builder(this).setTitle(R.string.hash_list).setMessage(R.string.hash_list_hint)
                .setView(text).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    if(a==null)return;
                    FileIntegrity.Review report=FileIntegrity.review(a,text.getText().toString());
                    if(report==null){android.widget.Toast.makeText(this,R.string.hash_large,android.widget.Toast.LENGTH_LONG).show();return;}
                    audit(report,a);
                }).create();
        auditInput.setOnDismissListener(d->{if(auditInput==d)auditInput=null;});
        showPrivate(auditInput);
    }
    private void showPrivate(String detail){
        showPrivate(new android.app.AlertDialog.Builder(this).setTitle(R.string.depth_both)
            .setMessage(detail).setPositiveButton(android.R.string.ok,null).create());
    }
    private static void showPrivate(android.app.AlertDialog dialog){
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void audit(FileIntegrity.Review report,FileIntegrity.Result file){
        String[] labels=getResources().getStringArray(R.array.checksum_audit_filters);
        LinearLayout body=Desk.line(this,false);Desk.pad(body,16,6);
        android.widget.Spinner filter=new android.widget.Spinner(this);
        filter.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels));
        body.addView(filter);
        Desk.secondary(Ui.button(body,getString(R.string.depth_both),v->{
            int[] states={R.string.depth_dual,R.string.depth_partial,R.string.depth_mismatch,R.string.depth_conflict};
            java.util.List<String> names=new java.util.ArrayList<>(),details=new java.util.ArrayList<>();
            FileIntegrity.identities(report).forEach((name,id)->{
                String title=getString(states[id.state()])+" · "+name;
                names.add(title);
                StringBuilder detail=new StringBuilder(title);
                for(FileIntegrity.Entry e:id.entries)detail.append("\n\n#").append(e.number)
                    .append(" SHA-").append(e.digest.length()*4).append(e.conflict?" ⚠":e.equal?" ✓":" ×").append('\n').append(e.digest);
                details.add(detail.toString());
            });
            if(names.isEmpty()){showPrivate(getString(R.string.depth_none));return;}
            SearchPicker.show(this,R.string.depth_both,names,details,i->showPrivate(details.get(i)));
        }));
        android.widget.ListView list=new android.widget.ListView(this);
        TextView summary=new TextView(this);
        summary.setText(android.text.TextUtils.concat(
                getString(R.string.hash_list_stats,report.matches.size(),report.valid,report.invalid),"\n",
                getString(R.string.checksum_audit_note,report.conflicts,report.duplicates)));
        list.addHeaderView(summary,null,false);
        TextView empty=new TextView(this);empty.setText(R.string.checksum_audit_empty);
        list.addFooterView(empty,null,false);
        body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        java.util.List<FileIntegrity.Entry> visible=new java.util.ArrayList<>();
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        filter.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View v,int choice,long id){
                visible.clear();adapter.setNotifyOnChange(false);adapter.clear();
                for(FileIntegrity.Entry row:report.rows){
                    int kind=row.digest==null?3:row.conflict?4:row.equal?1:2;
                    if(choice!=0&&choice!=kind&&!(choice==5&&row.duplicate))continue;
                    visible.add(row);
                    adapter.add("#"+row.number+" · "+labels[kind]+(row.duplicate?" · "+labels[5]:"")
                            +(row.digest==null?"":"\n"+row.label()));
                }
                empty.setVisibility(visible.isEmpty()?View.VISIBLE:View.GONE);
                adapter.notifyDataSetChanged();list.setSelection(0);
            }
        });
        list.setOnItemClickListener((parent,v,position,id)->{
            int index=position-list.getHeaderViewsCount();
            if(index<0||index>=visible.size())return;
            FileIntegrity.Entry row=visible.get(index);
            String message=row.digest==null?getString(R.string.checksum_audit_bad,row.number):
                    getString(R.string.checksum_audit_values,row.digest.length()==64?file.sha256:file.sha512,row.digest);
            auditDetail=new android.app.AlertDialog.Builder(this).setTitle(R.string.hash_list)
                    .setMessage(adapter.getItem(index)+"\n\n"+message).setPositiveButton(android.R.string.ok,null).create();
            auditDetail.setOnDismissListener(d->{if(auditDetail==d)auditDetail=null;});
            showPrivate(auditDetail);
        });
        auditResults=new android.app.AlertDialog.Builder(this).setView(body)
                .setPositiveButton(android.R.string.ok,null).create();
        auditResults.setOnDismissListener(d->{if(auditResults==d)auditResults=null;});
        showPrivate(auditResults);
        auditResults.getWindow().setLayout(-1,-1);
    }
    private void checksum(){
        EditText in=new EditText(this);in.setHint(R.string.hash_hint);
        in.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        in.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        in.setMaxLines(6);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.hash_line)
                .setMessage(R.string.hash_hint).setView(in).setPositiveButton(android.R.string.ok,null)
                .setNegativeButton(android.R.string.cancel,null).create();
        dialog.setOnShowListener(ignore->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String[] parsed=FileIntegrity.checksumLine(in.getText().toString().replaceFirst("\\r?\\n\\z",""));
            if(parsed==null){in.setError(getString(R.string.integrity_invalid));return;}
            dialog.dismiss();
            new android.app.AlertDialog.Builder(this).setTitle(R.string.hash_accept)
                    .setMessage(parsed[1]+"\n\nSHA-"+(parsed[0].length()*4)+"\n"+parsed[0])
                    .setPositiveButton(android.R.string.ok,(d,w)->expected.setText(parsed[0]))
                    .setNegativeButton(android.R.string.cancel,null).show();
        }));
        dialog.show();
    }
    private void pick(int request) {
        if (active != null || pendingPicker != 0) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { pendingPicker = request; render(); startActivityForResult(i, request); }
        catch (RuntimeException e) { pendingPicker = 0; status.setText(R.string.integrity_failed); render(); }
    }
    @Override protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request, code, data);
        if ((request != PICK_A && request != PICK_B) || pendingPicker != request || active != null) return;
        pendingPicker = 0;
        if (code != RESULT_OK) { render(); return; }
        begin(request, data == null ? null : data.getData());
    }
    private void begin(int request, Uri uri) {
        // A cancelled picker preserves the previous selection. A replacement invalidates it
        // immediately, even if the provider returned no usable URI.
        Uri follow=queued;queued=null;retry=null;
        if (request == PICK_A){a=null;sourceA=null;}
        sourceB=null;
        b = null;
        progress.setIndeterminate(false);
        progress.setProgress(0);
        if (uri == null || !"content".equals(uri.getScheme()) || (request == PICK_B && a == null)) {
            status.setText(R.string.integrity_failed); render(); return;
        }
        Job job = new Job(request);
        job.source=uri;
        job.follow=follow;
        active = job;
        progress.setIndeterminate(true);
        status.setText(R.string.integrity_reading);
        render();
        Context app = getApplicationContext();
        job.worker = new Thread(() -> work(app, uri, job), "modify-integrity");
        job.worker.start();
    }
    private void work(Context app, Uri uri, Job job) {
        FileIntegrity.Result result = null;
        try (AssetFileDescriptor fd = app.getContentResolver().openAssetFileDescriptor(uri, "r", job.signal)) {
            if (fd == null) throw new IOException("No descriptor");
            long length = fd.getLength();
            try (InputStream in = fd.createInputStream()) {
                final long[] last = {0};
                result = FileIntegrity.read(in, job.cancelled::get, done -> {
                    long now = SystemClock.elapsedRealtime();
                    if (now - last[0] >= 250) {
                        last[0] = now;
                        runOnUiThread(() -> updateProgress(job, done, length));
                    }
                });
                BatchRecovery.verifyLength(length,result.bytes);
            }
        } catch (IOException | RuntimeException e) {
            result=null;
            switch(BatchRecovery.failure(e)){
                case DENIED:job.failure=R.string.batch_denied;break;
                case MISSING:job.failure=R.string.batch_missing;break;
                case SIZE:job.failure=R.string.batch_size;break;
                default:job.failure=R.string.integrity_failed;
            }
        }
        final FileIntegrity.Result completed = result;
        runOnUiThread(() -> finish(job, completed));
    }
    private void updateProgress(Job job, long done, long total) {
        if (active != job || job.cancelled.get() || isDestroyed() || isFinishing()) return;
        progress.setIndeterminate(total <= 0);
        if (total > 0) progress.setProgress((int)Math.min(99, 100.0 * done / total),Motion.speed(this)>0);
        status.setText(total > 0 ? getString(R.string.integrity_read_total, done, total)
                : getString(R.string.integrity_read_bytes, done));
    }
    private void finish(Job job, FileIntegrity.Result completed) {
        if (active != job || isDestroyed() || isFinishing()) return;
        active = null;
        progress.setIndeterminate(false);
        if (job.cancelled.get()||completed==null) {
            int message=job.cancelled.get()?R.string.integrity_cancelled:job.failure;
            retry=new Retry(job.request,job.source,job.follow,message);
            progress.setProgress(0);status.setText(message);
        }
        else {
            if (job.request == PICK_A){a=completed;sourceA=job.source;}else{b=completed;sourceB=job.source;}
            if(job.request==PICK_A&&job.follow!=null){begin(PICK_B,job.follow);return;}
            progress.setProgress(100); status.setText(R.string.integrity_done);
        }
        render();
    }
    private void cancelActive() {
        Job job = active;
        if (job != null && job.cancelled.compareAndSet(false, true)) {
            status.setText(R.string.integrity_cancelling);
            cancel.setEnabled(false);
            if (job.worker != null) job.worker.interrupt();
            new Thread(() -> { try { job.signal.cancel(); } catch (RuntimeException ignored) {} }, "modify-integrity-cancel").start();
        }
    }
    private void render() {
        boolean idle = active == null && pendingPicker == 0;
        reset.setEnabled(idle&&(a!=null||b!=null||retry!=null||expected.length()!=0));
        retryButton.setVisibility(retry==null?View.GONE:View.VISIBLE);
        retryButton.setEnabled(idle&&retry!=null);
        if(retry!=null)retryButton.setText(retry.follow!=null?R.string.hash_retry_both:
                retry.request==PICK_B?R.string.hash_retry_b:R.string.hash_retry_a);
        selectA.setEnabled(idle); selectB.setEnabled(idle && a != null);
        cancel.setEnabled(active != null && !active.cancelled.get());
        copy256.setEnabled(a != null); copy512.setEnabled(a != null);
        String first=format(a),second=format(b);
        if(!first.contentEquals(resultA.getText()))resultA.setText(first);
        if(!second.contentEquals(resultB.getText()))resultB.setText(second);
        StringBuilder message = new StringBuilder();
        String raw = expected.getText().toString();
        if (!raw.trim().isEmpty()) {
            int text = FileIntegrity.expected(raw) == null ? R.string.integrity_invalid
                    : a == null ? R.string.integrity_wait_a
                    : FileIntegrity.matches(a, raw) ? R.string.integrity_match : R.string.integrity_mismatch;
            message.append(getString(text));
        }
        if (a != null && b != null) {
            if (message.length() > 0) message.append('\n');
            message.append(getString(a.sameContent(b) ? R.string.integrity_same : R.string.integrity_different));
        }
        if(!message.toString().contentEquals(verdict.getText()))verdict.setText(message.toString());
        differences.setEnabled(idle&&a!=null&&(b!=null||FileIntegrity.expected(raw)!=null));
        binary.setEnabled(idle&&a!=null&&b!=null&&sourceA!=null&&sourceB!=null);
    }
    private void compareBytes(){
        if(active!=null||pendingPicker!=0||a==null||b==null||sourceA==null||sourceB==null)return;
        Job job=new Job(0);active=job;
        Uri first=sourceA,second=sourceB;
        FileIntegrity.Result left=a,right=b;
        progress.setProgress(0);status.setText(R.string.integrity_reading);render();
        job.worker=new Thread(()->{
            ByteCompare found=null;
            try(AssetFileDescriptor fdA=getContentResolver().openAssetFileDescriptor(first,"r",job.signal);
                AssetFileDescriptor fdB=getContentResolver().openAssetFileDescriptor(second,"r",job.signal)){
                if(fdA==null||fdB==null)throw new IOException();
                try(InputStream l=fdA.createInputStream();InputStream r=fdB.createInputStream()){
                    long[] last={0};
                    found=ByteCompare.scan(l,r,left,right,job.cancelled::get,done->{
                        long now=SystemClock.elapsedRealtime();
                        if(now-last[0]<250)return;
                        last[0]=now;
                        runOnUiThread(()->updateProgress(job,done,Math.max(left.bytes,right.bytes)));
                    });
                }
            }catch(Exception unavailable){found=null;}
            ByteCompare data=found;
            runOnUiThread(()->{
                if(active!=job||isDestroyed()||isFinishing())return;
                active=null;progress.setIndeterminate(false);
                if(job.cancelled.get()){progress.setProgress(0);status.setText(R.string.integrity_cancelled);}
                else if(data==null){
                    retry=new Retry(PICK_A,first,second,R.string.byte_fail);
                    a=b=null;sourceA=sourceB=null;progress.setProgress(0);status.setText(R.string.byte_fail);
                }else{
                    progress.setProgress(100);status.setText(R.string.integrity_done);showRanges(data);
                }
                render();
            });
        },"modify-compare");
        job.worker.start();
    }
    private void showRanges(ByteCompare data){
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout body=Desk.line(this,false);Desk.pad(body,16,8);scroll.addView(body);
        Ui.text(body,getString(R.string.byte_summary,data.differences,data.segments,data.blocks),16);
        if(data.last>=0)Ui.text(body,getString(R.string.byte_last)+" 0x"+Long.toHexString(data.last),14);
        Ui.text(body,getString(R.string.byte_note),13);
        if(data.bins()>0)DifferenceMap.attach(this,body,data);
        for(ByteCompare.Span span:data.ranges){
            String header="0x"+Long.toHexString(span.start)+" – 0x"+Long.toHexString(span.end)+" · "+(span.end-span.start+1)+" B";
            Ui.text(body,header,14).setTextColor(Desk.blue(this));
            TextView row=Ui.text(body,"A  "+span.left+"\nB  "+span.right,13);
            row.setTypeface(android.graphics.Typeface.MONOSPACE);
        }
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.byte_compare)
            .setView(scroll).setPositiveButton(android.R.string.ok,null).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private void differences(){
        if(a==null)return;
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout body=Desk.line(this,false);scroll.addView(body);Desk.pad(body,16,8);
        Ui.text(body,getString(R.string.digest_hint),14);
        String ref=FileIntegrity.expected(expected.getText().toString());
        if(ref!=null)digestRows(body,ref.length()==64?a.sha256:a.sha512,ref,getString(R.string.digest_expected));
        if(b!=null){
            digestRows(body,a.sha256,b.sha256,"B");
            digestRows(body,a.sha512,b.sha512,"B");
        }
        new android.app.AlertDialog.Builder(this).setTitle(R.string.digest_detail).setView(scroll)
            .setPositiveButton(android.R.string.ok,null).show();
        Motion.rows(body);
    }
    private void digestRows(LinearLayout body,String left,String right,String target){
        android.text.SpannableStringBuilder text=new android.text.SpannableStringBuilder();
        int changed=0;
        for(int i=0;i<left.length();i+=16){
            text.append("\n").append(String.valueOf(i+1)).append("–").append(String.valueOf(i+16)).append("\n");
            int start=text.length();text.append(left,i,i+16).append("\n");
            int end=text.length();text.append(right,i,i+16).append("\n");
            for(int j=0;j<16;j++)if(left.charAt(i+j)!=right.charAt(i+j)){
                changed++;
                for(int at:new int[]{start+j,end+j}){
                    text.setSpan(new android.text.style.BackgroundColorSpan(0xff932744),at,at+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    text.setSpan(new android.text.style.ForegroundColorSpan(0xffffffff),at,at+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        Ui.section(body,getString(R.string.digest_result,"SHA-"+left.length()*4+" · A / "+target,changed,left.length()));
        TextView raw=Ui.text(body,"",14);raw.setTypeface(android.graphics.Typeface.MONOSPACE);raw.setText(text);raw.setTextIsSelectable(true);
    }
    private String format(FileIntegrity.Result value) {
        return value == null ? getString(R.string.integrity_no_result)
                : getString(R.string.integrity_result, value.bytes, value.sha256, value.sha512);
    }
    private void copy(String value) {
        if (value == null) return;
        status.setText(Desk.copy(this,"SHA",value)?R.string.integrity_copied:R.string.desk_copy_error);
    }
    @Override protected void onStop() { cancelActive(); super.onStop(); }
    @Override protected void onDestroy() {
        if(auditDetail!=null)auditDetail.dismiss();
        if(auditResults!=null)auditResults.dismiss();
        if(auditInput!=null)auditInput.dismiss();
        cancelActive();super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        save(out, "a", a); save(out, "b", b);
        out.putParcelable("docA",sourceA);out.putParcelable("docB",sourceB);
        if (expected.length() <= 512) out.putString("expected", expected.getText().toString());
        out.putInt("picker", pendingPicker);
    }
    private static void save(Bundle out, String key, FileIntegrity.Result value) {
        if (value == null) return;
        out.putLong(key + "_bytes", value.bytes);
        out.putString(key + "_256", value.sha256); out.putString(key + "_512", value.sha512);
    }
    private static FileIntegrity.Result restore(Bundle in, String key) {
        String s = in.getString(key + "_256"), l = in.getString(key + "_512");
        if (s == null || l == null) return null;
        return new FileIntegrity.Result(in.getLong(key + "_bytes"), s, l);
    }
    private static final class Job {
        int failure=R.string.integrity_failed;
        final int request;
        final CancellationSignal signal = new CancellationSignal();
        final AtomicBoolean cancelled = new AtomicBoolean();
        Thread worker;
        Uri source,follow;
        Job(int request) { this.request = request; }
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(a!=null)p.add("A",a.bytes," B");
        if(b!=null)p.add("B",b.bytes," B");
        if(a==null||b==null)return;
        p.add(R.string.field_different,b.bytes-a.bytes," B");p.add(R.string.field_matching,a.sameContent(b)?1:0);
        for(String[] pair:new String[][]{{a.sha256,b.sha256},{a.sha512,b.sha512}}){
            int i=0;while(i<pair[0].length()&&pair[0].charAt(i)==pair[1].charAt(i))i++;
            if(i<pair[0].length())p.add("SHA-"+(pair[0].length()*4)+" · "+getString(R.string.field_mismatch),i+1,"");
        }
    }
}
