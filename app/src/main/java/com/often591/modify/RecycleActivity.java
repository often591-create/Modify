package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Lists only what Modify moved into its bin; restore or permanently delete through the journal. */
public class RecycleActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private final class Row {
        final RecycleBin.Item item;
        Row(RecycleBin.Item item) { this.item = item; }
        @Override public String toString() {
            RecycleBin.Item i = item;
            if (i.empty) return getString(R.string.rb_row_empty,FilePolicy.name(i.slot),i.packageDir());
            String size = i.size >= 0 ? InstallCheck.bytes(i.size) : getString(R.string.rb_size_unknown);
            return ("directory".equals(i.type) ? getString(R.string.rb_tag_dir) : i.unavailable ? getString(R.string.rb_tag_unavail) : "") + i.name
                    + getString(R.string.rb_orig,(i.original != null ? i.original : getString(R.string.rb_orig_unknown,i.packageDir())))
                    + getString(R.string.rb_deleted,RecycleBin.date(i.deleted),size)+"\n#"+FilePolicy.name(i.slot)
                    + (i.reason.isEmpty() ? "" : "\n" + i.reason);
        }
    }

    private TextView summary, status;
    private ProgressBar progress;
    private Button refresh, capButton, empty;
    private ListView list;
    private ArrayAdapter<Row> adapter;
    private final List<Row> rows = new ArrayList<>();
    private LoadedFilter<Row> filter;
    private boolean busy; private int generation;
    private RecycleBin.Scan last;
    private AlertDialog dialog;
    private final Runnable connection = () -> { if (!isFinishing() && !isDestroyed()) updateButtons(); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE); setTitle(getString(R.string.rb_title));
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        ToolFinder.bar(this,box,R.string.rb_title);
        int pad = (int) (12 * getResources().getDisplayMetrics().density); box.setPadding(pad, pad, pad, pad);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(pad + in.left, pad + in.top, pad + in.right, pad + in.bottom);
            }
            return insets;
        });
        Ui.text(box, getString(R.string.rb_intro), 14);
        summary = Ui.text(box, "", 14);
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); box.addView(row);
        refresh = button(row, getString(R.string.rb_refresh), this::load);
        capButton = button(row, getString(R.string.rb_cap_btn), this::chooseCap);
        empty = button(row, getString(R.string.rb_empty_btn), this::confirmEmpty);
        empty.setTag("recycle.empty");
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(View.GONE); box.addView(progress);
        status = Ui.text(box, "", 13);
        list = new ListView(this);
        list.setScrollbarFadingEnabled(false);
        filter=new LoadedFilter<>(box,rows,r->r.item.name+" "+r.item.packageDir()+" #"+FilePolicy.name(r.item.slot)+" "+(r.item.original==null?"":r.item.original),r->r.item.size,r->r.item.packageDir(),
            r->r.item.deleted,R.string.time_deleted,()->{
            filter.update();adapter.notifyDataSetChanged();list.setSelection(0);updateButtons();
        });
        filter.review(R.string.depth_collisions,this::collisions);
        if(getLastNonConfigurationInstance() instanceof LoadedViewState)
            filter.restore((LoadedViewState)getLastNonConfigurationInstance());
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, filter.visible);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, v, position, id) -> { if (!busy) actions(adapter.getItem(position)); });
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(box); showSummary(); updateButtons();
    }
    @Override protected void onResume() { super.onResume(); Shell.listen(connection); Shell.connect(); if (!busy) load(); }
    @Override protected void onPause() { Shell.unlisten(connection); super.onPause(); }
    @Override public Object onRetainNonConfigurationInstance(){
        return filter.snapshot(list,r->r.item.slot);
    }
    @Override protected void onDestroy() { ++generation;filter.close(); if (dialog != null) { dialog.dismiss(); dialog = null; } super.onDestroy(); }

    private Button button(LinearLayout row, String title, Runnable click) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(v -> { if (!busy) click.run(); });
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1)); return b;
    }
    private void updateButtons() {
        boolean ready = Shell.ready();
        refresh.setEnabled(!busy); capButton.setEnabled(!busy);
        empty.setEnabled(!busy && ready && !rows.isEmpty()&&!filter.active());
        list.setEnabled(!busy); progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!ready && !busy) status.setText(getString(R.string.rb_no_shizuku));
    }
    private void showSummary() {
        long cap = RecycleBin.cap(this);
        if (last == null) { summary.setText(getString(R.string.rb_summary0,InstallCheck.bytes(cap),getString(R.string.rb_uninstall_warn))); return; }
        String used = (last.sizeUnknown ? getString(R.string.rb_above,InstallCheck.bytes(last.total)) : InstallCheck.bytes(last.total));
        summary.setText(getString(R.string.rb_summary,used,InstallCheck.bytes(cap),countItems())
                + (last.total >= cap ? getString(R.string.rb_full) : "")
                + (last.truncated ? getString(R.string.rb_truncated) : "")
                + "\n" + getString(R.string.rb_uninstall_warn));
    }
    private int countItems() { int n = 0; for (Row r : rows) if (!r.item.empty) n++; return n; }

    private void load() {
        if (busy) return;
        if (!ChangeLog.primaryUser()) { status.setText(getString(R.string.rb_only_primary)); return; }
        if (!Shell.ready()) { updateButtons(); return; }
        busy = true; int token = ++generation; status.setText(getString(R.string.rb_reading)); updateButtons();
        Shell.background(() -> {
            RecycleBin.Scan scan = null; String error = null;
            try { scan = RecycleBin.scanNow(getApplicationContext()); }
            catch (Exception e) { error = getString(R.string.rb_read_fail,e.getMessage()); }
            RecycleBin.Scan done = scan; String failure = error;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                busy=false;applyScan(done);
                status.setText(failure != null ? failure : rows.isEmpty() ? getString(R.string.rb_is_empty) : getString(R.string.rb_hint));
                showSummary(); updateButtons();
            });
        });
    }

    private void applyScan(RecycleBin.Scan done){
        rows.clear();last=done;
        if(done!=null)for(RecycleBin.Item item:done.items)rows.add(new Row(item));
        filter.update();adapter.notifyDataSetChanged();
        if(done!=null)filter.align(list,r->r.item.slot);
    }
    private void collisions(){
        if(busy||last==null){show(new AlertDialog.Builder(this).setMessage(status.getText()).setPositiveButton(android.R.string.ok,null));return;}
        int revision=generation;
        List<String> paths=new ArrayList<>(),groups=new ArrayList<>();
        int unknown=0;
        for(Row row:rows){
            String path=row.item.empty?null:row.item.original;
            if(path==null||path.isEmpty())unknown++;
            paths.add(path);
        }
        List<List<Integer>> groupsByIndex=new ArrayList<>();
        RecordDiff.collisions(paths).forEach((path,ids)->{
            ids.sort((a,b)->Long.compare(rows.get(b).item.deleted,rows.get(a).item.deleted));
            long recent=rows.get(ids.get(0)).item.deleted,oldest=rows.get(ids.get(ids.size()-1)).item.deleted;
            String range=oldest<=0?"":"\n"+new java.util.Date(oldest)+" → "+new java.util.Date(recent);
            groups.add("× "+ids.size()+"  "+path+range);groupsByIndex.add(ids);
        });
        AlertDialog.Builder review=new AlertDialog.Builder(this).setTitle(R.string.depth_collisions)
            .setMessage(getString(R.string.depth_collision_note)+(last.truncated?getString(R.string.rb_truncated):"")+"\n\n× "+groups.size()+" / "+paths.size()+"   ? "+unknown)
            .setNegativeButton(android.R.string.cancel,null);
        if(!groups.isEmpty())review.setPositiveButton(R.string.depth_collisions,(d,w)->
            SearchPicker.show(this,R.string.depth_collisions,groups,i->{
                if(busy||generation!=revision)return;
                List<String> items=new ArrayList<>();
                for(int id:groupsByIndex.get(i))items.add(rows.get(id).toString());
                SearchPicker.show(this,R.string.depth_collisions,items,n->{
                    if(!busy&&generation==revision)actions(rows.get(groupsByIndex.get(i).get(n)));
                });
            }));
        show(review);
    }
    private void actions(Row row) {
        if (row == null) return;
        RecycleBin.Item item = row.item;
        if (item.empty || item.unavailable) {
            show(new AlertDialog.Builder(this).setTitle(item.empty ? getString(R.string.rb_dlg_slot) : getString(R.string.rb_dlg_cannot))
                    .setMessage(item.slot + (item.reason.isEmpty() ? "" : "\n" + item.reason))
                    .setPositiveButton(getString(R.string.rb_purge_dots), (d, w) -> confirmPurge(item)).setNegativeButton(getString(R.string.rb_cancel), null));
            return;
        }
        show(new AlertDialog.Builder(this).setTitle(item.name).setItems(new String[]{getString(R.string.rb_restore), getString(R.string.rb_purge)}, (d, index) -> {
            if (index == 0) startRestore(item, item.original != null ? item.original : item.packageDir() + "/" + item.name, item.original == null);
            else confirmPurge(item);
        }).setNegativeButton(getString(R.string.rb_cancel), null));
    }

    /** Checks the target first so that an existing file is never overwritten and the user chooses. */
    private void startRestore(RecycleBin.Item item, String destination, boolean fallback) {
        if (!FilePolicy.validRestore(item.item, destination)) { message(getString(R.string.rb_restore_fail), getString(R.string.rb_bad_orig,destination)); return; }
        busy = true; status.setText(getString(R.string.rb_checking)); updateButtons();
        int token = generation;
        Shell.background(() -> {
            String free = null, error = null;
            try { free = RecycleBin.freeNameNow(destination); }
            catch (Exception e) { error = e.getMessage(); }
            String result = free, failure = error;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                busy = false; updateButtons();
                if (failure != null && failure.contains("原目录已不存在") && !fallback) {
                    String root = item.packageDir() + "/" + item.name;
                    show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_dir_gone_title))
                            .setMessage(getString(R.string.rb_dir_gone_msg,FilePolicy.parent(destination),item.packageDir()))
                            .setPositiveButton(getString(R.string.rb_restore_appdir), (d, w) -> startRestore(item, root, true)).setNegativeButton(getString(R.string.rb_cancel), null));
                } else if (failure != null) message(getString(R.string.rb_cannot_restore), failure);
                else if (result.equals(destination)) restore(item, destination);
                else conflict(item, destination, result);
            });
        });
    }

    private void conflict(RecycleBin.Item item, String destination, String keepBoth) {
        show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_exists_title))
                .setMessage(getString(R.string.rb_exists_msg,destination,FilePolicy.name(keepBoth)))
                .setPositiveButton(getString(R.string.rb_keep_both), (d, w) -> restore(item, keepBoth))
                .setNeutralButton(getString(R.string.rb_rename), (d, w) -> rename(item, destination))
                .setNegativeButton(getString(R.string.rb_cancel), null));
    }

    private void rename(RecycleBin.Item item, String destination) {
        EditText name = new EditText(this); name.setSingleLine(); name.setText(FilePolicy.name(destination)); name.selectAll();
        AlertDialog prompt = new AlertDialog.Builder(this).setTitle(getString(R.string.rb_rename_title)).setMessage(getString(R.string.rb_restore_to,FilePolicy.parent(destination)))
                .setView(name).setPositiveButton(getString(R.string.rb_restore), null).setNegativeButton(getString(R.string.rb_cancel), null).create();
        prompt.setOnShowListener(ignored -> prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String target = FilePolicy.child(FilePolicy.parent(destination), name.getText().toString());
            if (target == null || !FilePolicy.validRestore(item.item, target)) { name.setError(getString(R.string.rb_name_invalid)); return; }
            prompt.dismiss(); startRestore(item, target, true);
        }));
        show(prompt);
    }

    private void restore(RecycleBin.Item item, String destination) {
        busy = true; status.setText(getString(R.string.rb_restoring,item.name)); updateButtons();
        RecycleBin.restore(getApplicationContext(), item.item, destination, result -> {
            if (isDestroyed() || isFinishing()) return;
            busy = false; updateButtons();
            String text = result.output;
            if (!result.ok && text.contains("目标已存在")) text += getString(R.string.rb_race);
            message(result.ok ? getString(R.string.rb_restored) : getString(R.string.rb_restore_unconfirmed), text + (result.ok ? getString(R.string.rb_logged) : ""));
            load();
        });
    }

    private void confirmPurge(RecycleBin.Item item) {
        String title = item.empty ? FilePolicy.name(item.slot) : item.name;
        show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_purge_title,title))
                .setMessage(getString(R.string.rb_purge_msg,(item.item != null ? item.item : item.slot)))
                .setPositiveButton(getString(R.string.rb_continue), (d, w) -> show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_again))
                        .setMessage(getString(R.string.rb_purge_msg2,title))
                        .setPositiveButton(getString(R.string.rb_confirm_purge), (dd, ww) -> purge(item, title))
                        .setNegativeButton(getString(R.string.rb_cancel), null)))
                .setNegativeButton(getString(R.string.rb_cancel), null));
    }
    private void purge(RecycleBin.Item item, String title) {
        busy = true; status.setText(getString(R.string.rb_purging,title)); updateButtons();
        RecycleBin.purge(getApplicationContext(), item.slot, title, result -> {
            if (isDestroyed() || isFinishing()) return;
            busy = false; updateButtons(); message(result.ok ? getString(R.string.rb_purged) : getString(R.string.rb_purge_unconfirmed), result.output); load();
        });
    }

    private void confirmEmpty() {
        if (rows.isEmpty()||filter.active()) return;
        List<RecycleBin.Item> targets = new ArrayList<>(); for (Row r : rows) targets.add(r.item);
        show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_empty_title)).setMessage(getString(R.string.rb_empty_msg,targets.size()))
                .setPositiveButton(getString(R.string.rb_continue), (d, w) -> show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_empty_again))
                        .setMessage(getString(R.string.rb_empty_msg2,targets.size()))
                        .setPositiveButton(getString(R.string.rb_confirm_empty), (dd, ww) -> { busy = true; updateButtons(); purgeAll(targets, 0, 0); })
                        .setNegativeButton(getString(R.string.rb_cancel), null)))
                .setNegativeButton(getString(R.string.rb_cancel), null));
    }
    private void purgeAll(List<RecycleBin.Item> targets, int index, int done) {
        if (isDestroyed() || isFinishing()) return;
        if (index >= targets.size()) { busy = false; updateButtons(); message(getString(R.string.rb_empty_done), getString(R.string.rb_empty_done_msg,done)); load(); return; }
        RecycleBin.Item item = targets.get(index);
        status.setText(getString(R.string.rb_purging_n,index + 1,targets.size()));
        RecycleBin.purge(getApplicationContext(), item.slot, item.empty ? FilePolicy.name(item.slot) : item.name, result -> {
            if (isDestroyed() || isFinishing()) return;
            if (!result.ok) { busy = false; updateButtons(); message(getString(R.string.rb_stopped), getString(R.string.rb_stopped_msg,done,item.slot,result.output)); load(); return; }
            purgeAll(targets, index + 1, done + 1);
        });
    }

    private void chooseCap() {
        String[] labels = new String[RecycleBin.CAP_CHOICES.length]; long cap = RecycleBin.cap(this); int checked = 2;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = (RecycleBin.CAP_CHOICES[i] == RecycleBin.DEFAULT_CAP ? getString(R.string.rb_cap_default,InstallCheck.bytes(RecycleBin.CAP_CHOICES[i])) : InstallCheck.bytes(RecycleBin.CAP_CHOICES[i]));
            if (RecycleBin.CAP_CHOICES[i] == cap) checked = i;
        }
        show(new AlertDialog.Builder(this).setTitle(getString(R.string.rb_cap_title)).setSingleChoiceItems(labels, checked, (d, which) -> {
            RecycleBin.setCap(getApplicationContext(), RecycleBin.CAP_CHOICES[which]); d.dismiss(); showSummary();
        }).setNegativeButton(getString(R.string.rb_cancel), null));
    }

    private void show(AlertDialog.Builder builder) { show(builder.create()); }
    private void show(AlertDialog next) {
        if (isDestroyed() || isFinishing()) return;
        if (dialog != null) dialog.dismiss();
        dialog = next; next.setOnDismissListener(d -> { if (dialog == d) dialog = null; }); next.show();
    }
    private void message(String title, String text) {
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton(getString(R.string.rb_ok), null));
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(busy||rows.isEmpty())return;
        long now=System.currentTimeMillis(),week=0,max=-1,aged=0;int n=0,unknown=0;
        for(Row r:rows)if(!r.item.empty&&r.item.deleted>0&&r.item.deleted<=now){
            long days=(now-r.item.deleted)/86400000L;max=Math.max(days,max);n++;
            if(days>=7){week++;if(r.item.size>=0)aged+=r.item.size;else unknown++;}
        }
        p.add(R.string.field_known,n);p.add(R.string.field_week,week);
        if(max>=0)p.add(R.string.field_oldest,max," d");
        p.add("≥ 7 d · Σ",aged," B");p.add(R.string.field_missing,unknown);
    }
}
