package com.often591.modify.wifi.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Downloader;
import com.often591.modify.wifi.core.Fmt;
import com.often591.modify.wifi.service.DownloadService;
import com.often591.modify.wifi.service.TransferTrace;
import com.often591.modify.wifi.service.Notify;

/** Download mode: paste a direct link, choose where to save, download over several connections. */
public class DownloadActivity extends BaseActivity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText url, hash;
    private Button paste, start, cancel;
    private CheckBox metered;
    private RadioGroup threads;
    private ProgressBar bar;
    private TransferGraph graph;
    private int visibleSamples=60;
    private TextView chartLabel;
    private Button review;
    private Button cap;
    private Button profiles;
    private TextView status, resultTitle;
    private LinearLayout result;
    private Button install, detach;
    private DownloadService.Completed shown,rendered;
    private boolean probing;
    private AlertDialog probeDialog;
    private String editingDestination="";
    private Downloader.Cancellation probeCancellation;
    private static final String PICK_DOWNLOAD = "download-destination";
    private static final String NOTIFY_PERMISSION = "download.notify";

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = Ui.page(this);
        box.addView(Ui.note(this, getString(R.string.wd_dl_intro)));
        url = new EditText(this);
        url.setHint("https://…");
        url.setMaxLines(4);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16384)});
        url.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        box.addView(url);
        paste = Ui.button(this, getString(R.string.wd_dl_paste), v -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                ClipData c = cm == null ? null : cm.getPrimaryClip();
                CharSequence text = c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).getText();
                if (text != null && text.length() <= 16384) url.setText(text);
                else DownloadService.status = getString(R.string.wd_dl_need_link);
            } catch (RuntimeException e) { DownloadService.status = getString(R.string.desk_copy_error); }
        });
        box.addView(paste);
        hash = new EditText(this);
        hash.setHint(R.string.wd_dl_hash_hint);
        hash.setSingleLine(true);
        hash.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});
        box.addView(hash);
        box.addView(Ui.body(this, getString(R.string.wd_dl_threads)));
        threads = new RadioGroup(this);
        threads.setOrientation(LinearLayout.HORIZONTAL);
        for (int n : new int[]{4, 8, 16}) {
            RadioButton r = new RadioButton(this);
            r.setText(getString(R.string.wd_dl_threads_n, n));
            r.setTextColor(getColor(R.color.wd_text));
            r.setId(View.generateViewId());
            r.setTag(n);
            threads.addView(r);
            if (n == 8) threads.check(r.getId());
        }
        box.addView(threads);
        metered = new CheckBox(this);
        metered.setText(R.string.wd_dl_metered);
        metered.setTextColor(getColor(R.color.wd_text));
        box.addView(metered);
        cap=Ui.button(this,limitText(),v->limitMenu());box.addView(cap);
        profiles=Ui.button(this,getString(R.string.plan_profiles),v->presets());box.addView(profiles);
        box.addView(Ui.note(this,getString(R.string.speed_hint)));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(bar, Ui.match(Ui.dp(this, 24)));
        status = Ui.body(this, "");
        box.addView(status);
        graph=new TransferGraph(this);
        box.addView(graph,Ui.match(Ui.dp(this,86)));
        chartLabel=Ui.note(this,"");box.addView(chartLabel);
        visibleSamples=getSharedPreferences("traffic",0).getInt("download_window",60);
        chartLabel.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.sample_window,visibleSamples))
            .setItems(new String[]{"15","30","60"},(dialog,index)->{
                visibleSamples=15<<index;
                getSharedPreferences("traffic",0).edit().putInt("download_window",visibleSamples).apply();
                displaySamples(DownloadService.transferWindow(visibleSamples));
            }).show());
        review=Ui.button(this,getString(R.string.transfer_detail),v->reviewTransfer());
        review.setTag("transfer.review");box.addView(review);
        start = Ui.primary(this, getString(R.string.wd_dl_start), v -> primary());
        box.addView(start);
        cancel = Ui.button(this, getString(R.string.wd_dl_cancel), v -> confirmCancel());
        box.addView(cancel);
        detach = Ui.button(this, getString(R.string.desk_dl_detach), v -> {
            String uri = DownloadService.state(this).getString("uri", "");
            Ui.confirm(this, getString(R.string.desk_dl_detach), getString(android.R.string.ok), () -> {
                if (DownloadService.running || DownloadService.removing || !uri.equals(DownloadService.state(this).getString("uri", ""))) return;
                DownloadService.state(this).edit().clear().apply();
                DownloadService.status = ""; DownloadService.percent = -1;
                refresh();
            });
        });
        box.addView(detach);
        result = new LinearLayout(this); result.setOrientation(LinearLayout.VERTICAL);
        resultTitle = Ui.body(this, ""); result.addView(resultTitle);
        result.addView(Ui.primary(this, getString(R.string.desk_integrity), v -> handoff(com.often591.modify.IntegrityActivity.class)));
        result.addView(Ui.button(this, getString(R.string.bench_title), v -> handoff(com.often591.modify.WorkbenchActivity.class)));
        install = Ui.button(this, getString(R.string.desk_install), v -> handoff(com.often591.modify.InstallActivity.class));
        result.addView(install);
        result.addView(Ui.button(this, getString(R.string.desk_convert), v -> handoff(com.often591.modify.ConvertActivity.class)));
        result.addView(Ui.button(this,getString(R.string.handoff_image),v->handoff(com.often591.modify.PhotoGradeActivity.class)));
        result.addView(Ui.button(this,getString(R.string.share_diagnostic),v->{
            DownloadService.Completed target=shown;
            new android.app.AlertDialog.Builder(this).setTitle(R.string.share_diagnostic).setMessage(R.string.share_note)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.share_open,(d,w)->{
                    if(target==shown)handoff(com.often591.modify.BugReportActivity.class);
                }).show();
        }));
        result.addView(Ui.button(this, getString(R.string.desk_dl_forget), v -> {
            if (shown != null && shown == DownloadService.completed) {
                DownloadService.completed = null; DownloadService.status = ""; DownloadService.percent = -1;
                url.setText(""); hash.setText(""); refresh();
            }
        }));
        result.setVisibility(View.GONE); box.addView(result, 0);
        content(getString(R.string.wd_dl_title), true, Ui.scroll(box));
        if (saved != null) {
            url.setText(saved.getString("download.url", ""));
            hash.setText(saved.getString("download.hash", ""));
            metered.setChecked(saved.getBoolean("download.metered"));
            selectThreads(saved.getInt("download.threads",8));
            editingDestination=saved.getString("download.destination","");
        }
        refresh();
    }

    private void handoff(Class<?> type) {
        DownloadService.Completed item = shown;
        if (item == null || item != DownloadService.completed || DownloadService.running || unfinished()) return;
        try {
            Intent intent = new Intent(this, type).setData(item.uri);
            if (type == com.often591.modify.IntegrityActivity.class)
                intent.putExtra("expected", item.expected);
            startActivity(intent);
        } catch (RuntimeException e) { Ui.message(this, getString(R.string.wd_dl_title), getString(R.string.desk_unavailable)); }
    }

    @Override protected void onSaveInstanceState(Bundle saved) {
        super.onSaveInstanceState(saved);
        saved.putString("download.url", url.getText().toString());
        saved.putString("download.hash", hash.getText().toString());
        saved.putBoolean("download.metered", metered.isChecked());
        saved.putInt("download.threads", chosenThreads());
        saved.putString("download.destination",editingDestination);
    }

    @Override protected void onResume() {
        super.onResume();
        ui.post(tick);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(tick);
        super.onPause();
    }

    @Override protected void onDestroy() {
        stopProbe();
        if(probeDialog!=null)probeDialog.dismiss();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override protected void onPermissionsComplete(String operation, Bundle args) {
        if (NOTIFY_PERMISSION.equals(operation)) {
            // Notifications are optional; denial does not prevent a user-started download.
            refresh();
        } else super.onPermissionsComplete(operation, args);
    }

    private String rateName(int index){
        int bytes=DownloadService.LIMITS[index];
        return index==0?getString(R.string.speed_off):bytes<1048576?bytes/1024+" KiB/s":bytes/1048576+" MiB/s";
    }
    private String limitText(){return getString(R.string.speed_limit)+" · "+rateName(DownloadService.limitIndex(this));}
    private void limitMenu(){
        String[] values=new String[DownloadService.LIMITS.length];
        for(int i=0;i<values.length;i++)values[i]=rateName(i);
        new AlertDialog.Builder(this).setTitle(R.string.speed_limit)
                .setSingleChoiceItems(values,DownloadService.limitIndex(this),(d,i)->{
                    getSharedPreferences("transfer-options",MODE_PRIVATE).edit().putInt("limit",i).apply();
                    cap.setText(limitText());d.dismiss();
                }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private boolean configurable(){
        return !DownloadService.running&&!DownloadService.removing&&!probing&&!documentsPending()
                &&(probeDialog==null||!probeDialog.isShowing());
    }
    private void presets(){
        if(!configurable())return;
        SharedPreferences saved=getSharedPreferences("transfer-profiles",0);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body);
        int inset=Ui.dp(this,16);body.setPadding(inset,0,inset,inset);
        body.addView(Ui.note(this,getString(R.string.plan_help)));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.plan_profiles).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).create();
        for(int i=1;i<=3;i++){
            int slot=i,workers=saved.getInt("threads"+i,0),limit=saved.getInt("rate"+i,-1);
            boolean valid=(workers==4||workers==8||workers==16)&&limit>=0&&limit<DownloadService.LIMITS.length;
            body.addView(Ui.body(this,slot+" · "+(valid?getString(R.string.wd_dl_threads_n,workers)+" · "+rateName(limit):getString(R.string.edit_empty))));
            LinearLayout row=new LinearLayout(this);body.addView(row);
            Button use=Ui.button(this,getString(R.string.view_slot,slot),v->{
                if(!configurable())return;
                selectThreads(workers);
                getSharedPreferences("transfer-options",0).edit().putInt("limit",limit).apply();
                cap.setText(limitText());dialog.dismiss();
            });
            use.setEnabled(valid);row.addView(use,new LinearLayout.LayoutParams(0,-2,1));
            row.addView(Ui.button(this,getString(R.string.view_save),v->{
                if(!configurable())return;
                saved.edit().putInt("threads"+slot,chosenThreads()).putInt("rate"+slot,DownloadService.limitIndex(this)).apply();
                dialog.dismiss();presets();
            }),new LinearLayout.LayoutParams(0,-2,1));
        }
        dialog.show();
    }
    private void selectThreads(int selected) {
        for(int n=0;n<threads.getChildCount();n++){
            View child=threads.getChildAt(n);
            if(Integer.valueOf(selected).equals(child.getTag())){
                threads.check(child.getId());return;
            }
        }
    }
    private int chosenThreads() {
        View v = threads.findViewById(threads.getCheckedRadioButtonId());
        return v != null && v.getTag() instanceof Integer ? (Integer) v.getTag() : 8;
    }

    private boolean unfinished() { return !DownloadService.state(this).getString("uri", "").isEmpty(); }

    private void refresh() {
        boolean running = DownloadService.running, kept = unfinished();
        SharedPreferences s = DownloadService.state(this);
        String destination=s.getString("uri","");
        if(kept){
            String source=s.getString("url",""), expected=s.getString("sha256","");
            if(!source.contentEquals(url.getText()))url.setText(source);
            if(!expected.contentEquals(hash.getText()))hash.setText(expected);
            if(!destination.equals(editingDestination)){
                selectThreads(s.getInt("threads",8));
                metered.setChecked(s.getBoolean("metered",false));
            }
        }
        editingDestination=destination;
        boolean deleting = DownloadService.removing;
        detach.setVisibility(!running && !deleting && kept ? View.VISIBLE : View.GONE);
        shown = DownloadService.completed;
        boolean available = shown != null && !kept && !running && !probing;
        result.setVisibility(available ? View.VISIBLE : View.GONE);
        if(shown==null)rendered=null;
        if (available && rendered!=shown) {
            rendered=shown;
            String name = shown.name;
            resultTitle.setText(getString(R.string.desk_dl_handoff,name));
            install.setVisibility(name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(apk|apks|apkm|xapk|zip|rar|7z|tar|gz|xz|zst|lz4|bz2)") ? View.VISIBLE : View.GONE);
        }
        url.setEnabled(!kept && !running && !probing);
        hash.setEnabled(!kept && !running && !probing);
        paste.setEnabled(!kept && !running && !probing);
        for (int i = 0; i < threads.getChildCount(); i++) threads.getChildAt(i).setEnabled(!running && !probing);
        metered.setEnabled(!running && !probing);
        profiles.setEnabled(configurable());
        start.setEnabled(!probing && !deleting && !documentsPending());
        cancel.setEnabled(!deleting);
        start.setText(running ? R.string.wd_dl_pause : kept
                ? s.getBoolean("restart", false) ? R.string.wd_dl_restart : R.string.wd_dl_resume : R.string.wd_dl_start);
        cancel.setVisibility(probing || running || kept ? View.VISIBLE : View.GONE);
        cancel.setText(probing ? R.string.wd_cancel : R.string.wd_dl_cancel);
        int p = DownloadService.percent;
        if (p < 0 && kept && !running) {
            long done = 0, size = s.getLong("size", -1);
            try {
                for (String x : s.getString("progress", "").split(","))
                    if (!x.isEmpty()) done = Math.addExact(done, Math.max(0, Long.parseLong(x)));
            } catch (NumberFormatException | ArithmeticException e) { done = 0; }
            p = size > 0 ? (int) Math.min(99, done * 100d / size) : 0;
        }
        TransferTrace.Window points=DownloadService.transferWindow(visibleSamples);
        boolean draw=points.samples.length>0&&(running||available||kept);
        review.setVisibility(draw?View.VISIBLE:View.GONE);
        graph.setVisibility(draw?View.VISIBLE:View.GONE);
        chartLabel.setVisibility(draw?View.VISIBLE:View.GONE);
        if(draw)displaySamples(points);
        bar.setIndeterminate(probing || running && p < 0);
        bar.setProgress(Math.max(0,p),android.animation.ValueAnimator.areAnimatorsEnabled());
        if (!probing) status.setText(!DownloadService.status.isEmpty() ? DownloadService.status
                : kept ? getString(R.string.wd_dl_unfinished, s.getString("name", "")) : "");
    }

    private void primary() {
        if (DownloadService.removing || documentsPending()) return;
        if (DownloadService.running) {
            try { startService(new Intent(this, DownloadService.class).setAction(DownloadService.PAUSE)); }
            catch (RuntimeException e) { DownloadService.status = getString(R.string.wd_dl_refused); }
        } else if (unfinished()) {
            DownloadService.state(this).edit().putInt("threads", chosenThreads())
                    .putBoolean("metered", metered.isChecked()).apply();
            Notify.start(this, new Intent(this, DownloadService.class));
        } else {
            probe();
        }
    }

    private void probe() {
        if (probing) return;
        final String link = url.getText().toString().trim();
        if (!link.startsWith("http://") && !link.startsWith("https://")) {
            DownloadService.status = getString(R.string.wd_dl_need_link);
            return;
        }
        String h = hash.getText().toString().trim();
        if (!h.isEmpty() && !h.matches("(?i)[0-9a-f]{64}")) {
            DownloadService.status = getString(R.string.wd_dl_hash_format);
            return;
        }
        probing = true;
        final Downloader.Cancellation cancellation = new Downloader.Cancellation();
        probeCancellation = cancellation;
        status.setText(R.string.wd_dl_checking);
        refresh();
        final Downloader.Opener opener = DownloadService.opener(this, metered.isChecked());
        new Thread(() -> {
            Downloader.Info info = null;
            String error = null;
            try {
                info = Downloader.preview(opener, link, cancellation);
            } catch (Downloader.Fatal e) {
                error = Texts.download(this, e.getMessage());
            } catch (Exception e) {
                error = String.valueOf(e.getMessage()).contains("unmetered") ? getString(R.string.wd_dl_no_wifi_check)
                        : getString(R.string.wd_dl_unreachable, e.getClass().getSimpleName());
            }
            final Downloader.Info found = info;
            final String message = error;
            ui.post(() -> {
                if (probeCancellation != cancellation || cancellation.isStopped() || isFinishing() || isDestroyed()) return;
                probeCancellation = null;
                probing = false;
                DownloadService.percent = -1;
                if (found == null) DownloadService.status = message;
                else confirm(found, h);
                refresh();
            });
        }).start();
    }

    private void stopProbe() {
        Downloader.Cancellation cancellation = probeCancellation;
        probeCancellation = null;
        probing = false;
        if (cancellation != null) cancellation.stop();
    }

    private void confirm(final Downloader.Info info, final String sha) {
        DownloadService.status = "";
        boolean resumable = info.ranges && Downloader.resume(info.size, info.size, info.tag, info.tag,
                !sha.isEmpty()) == Downloader.Resume.RESUME;
        String msg = getString(R.string.wd_dl_size, info.size < 0 ? getString(R.string.wd_unknown) : Fmt.size(info.size))
                + "\n" + getString(!info.ranges ? R.string.wd_dl_no_ranges
                        : resumable ? R.string.wd_dl_ranges : R.string.wd_dl_unverified_ranges)
                + (info.insecure ? "\n\n" + getString(R.string.wd_dl_insecure) : "");
        int limit=DownloadService.limitIndex(this);
        long seconds=TrafficPeriod.floorSeconds(info.size,DownloadService.LIMITS[limit]);
        if(seconds>0)msg+="\n\n"+getString(R.string.plan_floor,rateName(limit),android.text.format.DateUtils.formatElapsedTime(seconds));
        if(probeDialog!=null)probeDialog.dismiss();
        probeDialog=new AlertDialog.Builder(this).setTitle(info.name).setMessage(msg)
                .setPositiveButton(R.string.wd_dl_choose, (x, w) -> {
                    Bundle request = new Bundle();
                    request.putString("url", info.url);
                    request.putString("name", info.name);
                    request.putLong("size", info.size);
                    request.putString("tag", info.tag);
                    request.putString("resource", info.resource);
                    request.putString("sha256", sha);
                    request.putInt("threads", chosenThreads());
                    request.putBoolean("metered", metered.isChecked());
                    createDocument("application/octet-stream", info.name, PICK_DOWNLOAD, request);
                })
                .setNegativeButton(R.string.wd_cancel, null).show();
    }

    @Override protected void onDocumentResult(String operation, Bundle request, android.net.Uri uri) {
        if (!PICK_DOWNLOAD.equals(operation)) { super.onDocumentResult(operation, request, uri); return; }
        // A different screen may have started a job while this picker was open.
        if (uri==null || !"content".equals(uri.getScheme()) || DownloadService.removing || DownloadService.running || unfinished()) {
            Ui.message(this, getString(R.string.wd_dl_title), getString(R.string.wd_dl_existing_job));
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (RuntimeException ignored) { }
        boolean saved = DownloadService.state(this).edit().clear()
                .putString("url", request.getString("url", ""))
                .putString("name", request.getString("name", ""))
                .putLong("size", request.getLong("size", -1))
                .putString("tag", request.getString("tag", ""))
                .putString("resource", request.getString("resource", ""))
                .putString("sha256", request.getString("sha256", ""))
                .putInt("threads", request.getInt("threads", 8))
                .putBoolean("metered", request.getBoolean("metered"))
                .putString("uri", uri.toString()).commit();
        if (saved) {
            DownloadService.completed = null;
            Notify.start(this, new Intent(this, DownloadService.class));
            if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)
                    && !askedPermissions(NOTIFY_PERMISSION))
                ask(new String[]{Manifest.permission.POST_NOTIFICATIONS}, R.string.wd_why_download_notify, NOTIFY_PERMISSION, null);
        }
        else Ui.message(this, getString(R.string.wd_dl_title), getString(R.string.wd_save_failed));
    }

    private void confirmCancel() {
        if (probing) {
            stopProbe();
            DownloadService.status = getString(R.string.wd_tool_cancelled);
            refresh();
            return;
        }
        String uri = DownloadService.state(this).getString("uri", "");
        String file = DownloadService.state(this).getString("name", "");
        Ui.confirm(this, getString(R.string.wd_dl_cancel_confirm), getString(R.string.wd_dl_cancel), () ->
                Ui.confirm(this, getString(R.string.desk_dl_delete) + "\n" + file, getString(R.string.wd_delete), () -> {
                    if (uri.isEmpty() || !uri.equals(DownloadService.state(this).getString("uri", ""))) return;
                    if (DownloadService.running) {
                        try {
                            startService(new Intent(this, DownloadService.class).setAction(DownloadService.CANCEL)
                                    .putExtra("destination", uri));
                        } catch (RuntimeException e) { DownloadService.status = getString(R.string.wd_dl_refused); }
                    } else DownloadService.discard(this, uri);
                }));
    }
    private void displaySamples(TransferTrace.Window window){
        chartLabel.setText(graph.show(window)+"\n"+getString(R.string.sample_window,visibleSamples)+" ▾");
    }
    private void reviewTransfer(){
        TransferTrace.Window data=DownloadService.transferWindow(visibleSamples);
        if(data.samples.length==0)return;
        StringBuilder text=new StringBuilder(getString(R.string.transfer_explain));
        text.append("\n\n").append(getString(R.string.transfer_elapsed,data.attempts,data.duration/1e9,Fmt.rate(data.mean)))
            .append("\n").append(getString(R.string.transfer_idle,data.zero/1e9,data.longest/1e9));
        int attempt=-1;
        for(TransferTrace.Interval row:data.samples){
            if(attempt!=row.attempt){
                attempt=row.attempt;text.append("\n\n").append(getString(R.string.transfer_attempt,attempt));
            }
            text.append('\n').append(Math.round(row.nanos/1e6)).append(" ms · ")
                .append(Fmt.size(row.bytes)).append(" · ").append(Fmt.rate(row.rate()));
        }
        new AlertDialog.Builder(this).setTitle(R.string.transfer_detail).setMessage(text)
            .setPositiveButton(android.R.string.ok,null).setNeutralButton(R.string.transfer_copy,(d,w)->{
                try{
                    ClipboardManager cb=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                    cb.setPrimaryClip(ClipData.newPlainText("transfer.csv",data.csv()));
                    if(Build.VERSION.SDK_INT<33)android.widget.Toast.makeText(this,R.string.desk_copy_done,android.widget.Toast.LENGTH_SHORT).show();
                }catch(RuntimeException unavailable){
                    android.widget.Toast.makeText(this,R.string.desk_copy_error,android.widget.Toast.LENGTH_SHORT).show();
                }
            }).show();
    }
}
