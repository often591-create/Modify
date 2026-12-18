package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import rikka.shizuku.Shizuku;

/** External callers provide files only. The user must confirm the entire visible plan once. */
public class InstallActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView connection, stage, details, results;
    private android.widget.Button issues;
    private android.widget.Button packages;
    private Button components;
    private ProgressBar progress;
    private Button install, systemInstall, choose, cancel, open, authorize;
    private InstallWork work;
    private TextView[] steps;
    private Button copy;
    private LinearLayout intro;
    private boolean picking;
    private AlertDialog activeDialog;
    private String externalId;
    private final Runnable observer = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code == 41) Shell.ui(this::refresh);
    };
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setTitle(getString(R.string.inst_0));
        picking = saved != null && saved.getBoolean("picking");
        LinearLayout box = Ui.page(this);
        Desk.top(this,box,getString(R.string.inst_0),v->help());
        steps=Desk.steps(box,R.string.desk_picked,R.string.desk_review,R.string.desk_apply);
        intro=Desk.line(this,false);box.addView(intro);
        Desk.banner(intro,R.drawable.desk_install,getString(R.string.inst_1),
                getString(R.string.desk_install_tip)+"\n\nAPK · XAPK · APKS · APKM · ZIP · 7Z · RAR");
        connection=Ui.text(box,"",14);
        Desk.surface(connection,Desk.tint(this),14,false);Desk.pad(connection,12,10);
        authorize = Ui.button(box, S.get(R.string.inst_3), v -> {
            try { if (Shell.running() && !Shell.granted()) Shell.requestPermission(41); else Shell.connect(); }
            catch (RuntimeException e) { message(S.get(R.string.inst_4, e.getMessage())); }
            refresh();
        });
        stage = Ui.text(box, S.get(R.string.inst_5), 16);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000); box.addView(progress);
        choose = Ui.button(box, S.get(R.string.inst_6), v -> {
            if (picking || work != null && work.busy()) return;
            try {
                picking=true;refresh();
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1);
            } catch (RuntimeException e) { picking=false;refresh();message(S.get(R.string.inst_7, e.getMessage())); }
        });
        issues=Ui.button(box,getString(R.string.pick_issues),v->{
            if(work==null||work.issues.isEmpty())return;
            java.util.List<String> lines=java.util.Arrays.asList(work.issues.split("\n"));
            SearchPicker.show(this,R.string.pick_issues,lines,index->
                new android.app.AlertDialog.Builder(this).setTitle(R.string.pick_issues)
                    .setMessage(lines.get(index)).setPositiveButton(android.R.string.ok,null).show());
        });
        Desk.secondary(issues);
        packages=Ui.button(box,getString(R.string.ins_packages),v->{
            if(work==null||work.packageChecks.isEmpty())return;
            java.util.List<String> data=work.packageChecks,names=new java.util.ArrayList<>();
            for(String text:data){
                String[] lines=text.split("\n",3);
                names.add(lines[0]+(lines.length>1?"\n"+lines[1]:""));
            }
            SearchPicker.show(this,R.string.ins_packages,names,index->message(data.get(index)+"\n\n"+getString(R.string.ins_note)));
        });
        Desk.secondary(packages);
        components=Ui.button(box,getString(R.string.parts_title),v->{
            if(work!=null&&!work.packages.isEmpty())PackageHashes.show(this,work.packages);
        });
        components.setTag("install.hashes");Desk.secondary(components);
        details = Ui.text(box, "", 14); details.setTextIsSelectable(true);
        install = Ui.button(box, S.get(R.string.inst_8), v -> { if (work != null) work.install(); refresh(); });
        systemInstall = Ui.button(box, S.get(R.string.inst_9), v -> startSystemInstall());
        cancel = Ui.button(box, S.get(R.string.inst_10), v -> { if (work != null) work.cancel(); refresh(); });
        open = Ui.button(box, S.get(R.string.inst_11), v -> {
            if (work == null || work.lastInstalled == null) return;
            try {
                Intent intent = getPackageManager().getLaunchIntentForPackage(work.lastInstalled);
                if (intent == null) message(S.get(R.string.inst_12)); else startActivity(intent);
            } catch (RuntimeException e) { message(S.get(R.string.inst_13, e.getMessage())); }
        });
        results = Ui.text(box, "", 13); results.setTextIsSelectable(true);
        copy=Ui.button(box,getString(R.string.inst_14),v->{
            String text=connection.getText()+"\n"+stage.getText()+"\n"+details.getText()+"\n"+results.getText();
            Desk.copyReport(this,getString(R.string.inst_15),text);
        });
        Desk.secondary(copy); Desk.secondary(authorize); Desk.secondary(cancel);
        Desk.secondary(Ui.button(box,getString(R.string.inst_16),v->help()));
        Shizuku.addRequestPermissionResultListener(permission);
        attach(InstallWork.current());
        if (saved != null) {
            externalId = saved.getString("externalId");
        }
        if (saved == null) receive(getIntent());
        refresh();
    }
    private void help(){
        showDialog(new AlertDialog.Builder(this).setTitle(R.string.inst_17)
                .setMessage(getString(R.string.inst_2)+"\n\n"+getString(R.string.inst_18))
                .setPositiveButton(R.string.inst_19,null));
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if(picking){message(getString(R.string.inst_27));return;}
        setIntent(intent);receive(intent);
    }
    @Override protected void onResume() { super.onResume(); Shell.listen(observer); attach(InstallWork.current()); refresh(); }
    @Override protected void onPause() { Shell.unlisten(observer); if (work != null) work.unlisten(observer); super.onPause(); }
    @Override protected void onDestroy() {
        if (work != null) work.unlisten(observer);
        if (activeDialog != null) { activeDialog.dismiss(); activeDialog = null; }
        Shizuku.removeRequestPermissionResultListener(permission); super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("picking",picking);
        state.putString("externalId", externalId);
        super.onSaveInstanceState(state);
    }
    private void attach(InstallWork next) { if (work != null) work.unlisten(observer); work = next; if (work != null) work.listen(observer); }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1) {
            if(!picking)return;
            picking=false;
            if(result==RESULT_OK && data!=null)receive(data);
            refresh();
        }
        if (request == 62 && externalId != null) {
            String id = externalId; externalId = null;
            InstallWork selected = work;
            ChangeLog.externalResult(getApplicationContext(), id, result, value -> {
                // A result restored after process death belongs to its journal
                // entry; it must never finish or delete a newly selected job.
                if (selected != null && id.equals(selected.externalId)) selected.externalFinished(value);
                if (!isDestroyed() && !isFinishing()) { message(value.output); refresh(); }
            });
        }
    }
    private void startSystemInstall() {
        if (work == null || work.state != InstallWork.State.READY) return;
        if (!SystemInstallBridge.canRequestInstalls(this)) {
            showDialog(new AlertDialog.Builder(this).setMessage(S.get(R.string.inst_20))
                    .setPositiveButton(S.get(R.string.inst_21), (d,w) -> {
                        try { startActivity(SystemInstallBridge.settingsIntent(this)); }
                        catch (RuntimeException e) { message(S.get(R.string.inst_22, e.getMessage())); }
                    }).setNegativeButton(S.get(R.string.inst_23), null)); return;
        }
        if (work.blocked != null) { message(work.blocked); return; }
        if (!work.reserveSystemInstall()) { message(S.get(R.string.inst_24)); return; }
        InstallWork selected = work;
        ChangeLog.apply(getApplicationContext(), selected.packages.get(0), (result, intent, id) -> {
            if (!result.ok || selected.cancelled() || isDestroyed() || isFinishing()) {
                if (id != null) ChangeLog.externalResult(getApplicationContext(), id, RESULT_CANCELED, selected::externalFinished);
                else selected.externalFinished(result);
                if (!isDestroyed() && !isFinishing()) message(result.output); return;
            }
            externalId = id; selected.externalId = id;
            try { startActivityForResult(intent, 62); }
            catch (RuntimeException e) {
                externalId = null;
                ChangeLog.externalResult(getApplicationContext(), id, RESULT_CANCELED, selected::externalFinished);
                message(S.get(R.string.inst_25, e.getMessage()));
            }
        });
        refresh();
    }
    private void receive(Intent intent) {
        if (intent == null) return;
        List<Uri> uris = new ArrayList<>();
        try {
            if (intent.getData() != null) uris.add(intent.getData());
            if (Intent.ACTION_SEND.equals(intent.getAction())) {
                Uri shared = intent.getParcelableExtra(Intent.EXTRA_STREAM); if (shared != null && !uris.contains(shared)) uris.add(shared);
            }
            if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                ArrayList<Uri> shared = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (shared != null) {
                    if (shared.size() > ArchivePolicy.MAX_INPUTS) { message(S.get(R.string.inst_26)); return; }
                    for (Uri uri : shared) if (uri != null && !uris.contains(uri)) uris.add(uri);
                }
            }
            ClipData clip = intent.getClipData();
            if (clip != null && clip.getItemCount() > ArchivePolicy.MAX_INPUTS) { message(S.get(R.string.inst_26)); return; }
            if (clip != null) for (int i = 0; i < clip.getItemCount() && uris.size() <= ArchivePolicy.MAX_INPUTS; i++) {
                Uri uri = clip.getItemAt(i).getUri(); if (uri != null && !uris.contains(uri)) uris.add(uri);
            }
            if (uris.isEmpty()) return;
            if (work != null && work.busy()) { message(S.get(R.string.inst_27)); return; }
            if (uris.size() > ArchivePolicy.MAX_INPUTS) { message(S.get(R.string.inst_26)); return; }
            attach(InstallWork.prepare(this, uris)); refresh();
        } catch (RuntimeException e) { message(S.get(R.string.inst_28, e.getMessage())); }
    }
    private void refresh() {
        if (isDestroyed() || isFinishing() || connection == null) return;
        Shell.connect(); boolean ready = Shell.ready();
        connection.setText(Shell.connectionMessage() + (!ready
                ? S.get(R.string.inst_29) : ""));
        authorize.setEnabled(Shell.running() && !ready);
        boolean busy = work != null && work.busy();
        choose.setEnabled(!busy&&!picking); cancel.setEnabled(busy); cancel.setVisibility(busy ? View.VISIBLE : View.GONE);
        boolean allowed = !picking && work != null && work.state == InstallWork.State.READY && work.blocked == null;
        install.setEnabled(allowed && ready);
        systemInstall.setEnabled(allowed && work.packages.size() == 1
                && work.packages.get(0).parts.size() == 1 && work.packages.get(0).obbs.isEmpty());
        cancel.setEnabled(busy && work.externalId == null && externalId == null);
        install.setText(work != null && !work.packages.isEmpty() ? S.get(R.string.inst_30, work.packages.size()) : S.get(R.string.inst_8));
        open.setEnabled(work != null && work.lastInstalled != null && !busy);
        boolean review=work!=null && work.state==InstallWork.State.READY;
        Desk.stage(steps,work==null?0:work.state==InstallWork.State.INSTALLING||work.state==InstallWork.State.DONE?2:1);
        intro.setVisibility(work==null?View.VISIBLE:View.GONE);
        copy.setVisibility(work!=null&&!busy?View.VISIBLE:View.GONE);
        open.setVisibility(open.isEnabled()?View.VISIBLE:View.GONE);
        stage.setVisibility(work==null?View.GONE:View.VISIBLE);
        details.setVisibility(work!=null&&!work.preview.isEmpty()?View.VISIBLE:View.GONE);
        issues.setVisibility(work!=null&&!work.preview.isEmpty()&&!work.issues.isEmpty()?View.VISIBLE:View.GONE);
        packages.setVisibility(work!=null&&!work.preview.isEmpty()&&!work.packageChecks.isEmpty()?View.VISIBLE:View.GONE);
        components.setVisibility(work!=null&&!work.preview.isEmpty()&&!work.packages.isEmpty()&&!work.busy()?View.VISIBLE:View.GONE);
        results.setVisibility(work!=null&&!work.results().isEmpty()?View.VISIBLE:View.GONE);
        authorize.setVisibility(!ready&&Shell.running()?View.VISIBLE:View.GONE);
        install.setVisibility(review&&(ready||!systemInstall.isEnabled())?View.VISIBLE:View.GONE);
        systemInstall.setVisibility(systemInstall.isEnabled()?View.VISIBLE:View.GONE);
        choose.setVisibility(busy?View.GONE:View.VISIBLE);
        progress.setVisibility(busy?View.VISIBLE:View.GONE);
        if (work == null) return;
        boolean indeterminate = work.total <= 0 || work.stage.contains("提交");
        progress.setIndeterminate(busy && indeterminate);
        if (!indeterminate) progress.setProgress((int)Math.min(1000, work.done * 1000.0 / work.total));
        String amounts = work.done > 0 && work.state != InstallWork.State.DONE
                ? String.format(java.util.Locale.ROOT, "\n%.1f MiB%s", work.done / 1048576.0,
                    work.total > 0 ? String.format(java.util.Locale.ROOT, " / %.1f MiB · %.0f%%",
                            work.total / 1048576.0, Math.min(100.0, work.done * 100.0 / work.total)) : "") : "";
        stage.setText(work.stage+amounts);
        if(!android.text.TextUtils.equals(details.getText(),work.preview))details.setText(work.preview);
        String current=work.results();
        if(!android.text.TextUtils.equals(results.getText(),current))results.setText(current);
    }
    private void showDialog(AlertDialog.Builder builder) {
        present(builder.create());
    }
    void present(AlertDialog dialog) {
        if (isDestroyed() || isFinishing()) return;
        if (activeDialog != null) activeDialog.dismiss();
        activeDialog = dialog;
        dialog.setOnDismissListener(d -> { if (activeDialog == d) activeDialog = null; });
        dialog.show();
    }
    private void message(String value) { showDialog(new AlertDialog.Builder(this).setMessage(value).setPositiveButton(S.get(R.string.inst_19), null)); }
    public void measurePage(com.often591.modify.PageStats p){
        if(work==null||work.packages.isEmpty())return;
        long apk=0,obb=0;int parts=0,data=0;
        for(ArchiveReader.InstallSet set:work.packages){
            for(ArchiveReader.Part part:set.parts){apk+=part.reviewed.bytes;parts++;}
            for(ArchiveReader.Obb part:set.obbs){obb+=part.reviewed.bytes;data++;}
        }
        p.add(R.string.field_total,work.packages.size());p.add("APK",parts,"");p.add("OBB",data,"");
        p.add("Σ APK",apk," B");p.add("Σ OBB",obb," B");p.add(R.string.field_size,apk+obb," B");
    }
}
