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
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Privileged scoped browser; destructive actions still go through the durable journal. */
public class FilesActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    static final class Entry {
        final String name, type, path, reason;
        final long size,modified;
        Entry(JSONObject object, String directory) {
            name = object.optString("name"); type = object.optString("type");
            path = FilePolicy.child(directory, name); size = object.optLong("size", -1);
            modified=object.optLong("modified",-1);
            reason = object.optString("reason");
        }
        boolean supported() { return path != null && ("file".equals(type) || "directory".equals(type)); }
        @Override public String toString() {
            return ("directory".equals(type) ? S.get(R.string.files_0) : "file".equals(type) ? "" : S.get(R.string.files_1))
                    + name + ("file".equals(type) ? "\n" + bytes(size) : "");
        }
    }

    private String current = FilePolicy.DATA, copied;
    private int nextOffset = -1, loadGeneration;
    private int folderDirection;
    private boolean busy, loading;
    private TextView location, status;
    private DeferredProgress progress;
    private Button up, next, paste, data, obb, refresh, recycle;
    private ListView list;
    private ArrayAdapter<Entry> adapter;
    private final List<Entry> shown = new ArrayList<>();
    private LoadedFilter<Entry> filter;
    private LoadedViewState.Folders folders=new LoadedViewState.Folders();
    private final Runnable connection = () -> {
        if (isFinishing() || isDestroyed()) return;
        updateButtons();
        if (!Shell.ready() && !busy) status.setText(S.get(R.string.files_2));
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE); setTitle(S.get(R.string.files_3));
        if (saved != null) {
            String path = saved.getString("path");
            if (FilePolicy.allowed(path, true)) current = path;
            String copy = saved.getString("copied");
            if (FilePolicy.allowed(copy, false)) copied = copy;
        }
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        ToolFinder.bar(this,box,R.string.files_3);
        int pad = (int)(12 * getResources().getDisplayMetrics().density); box.setPadding(pad,pad,pad,pad);
        box.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.ime());
                v.setPadding(pad + in.left, pad + in.top, pad + in.right, pad + in.bottom);
            }
            return insets;
        });
        Ui.text(box,S.get(R.string.files_4),14);
        LinearLayout roots = row(box);
        data = button(roots,"Android/data", () -> navigate(FilePolicy.DATA));
        obb = button(roots,"Android/obb", () -> navigate(FilePolicy.OBB));
        recycle = button(roots,S.get(R.string.files_5), this::openRecycle);
        location = Ui.text(box,current,13);
        // Selection support installs the text editor. Attach it once the initial layout is ready.
        location.post(()->location.setTextIsSelectable(true));
        LinearLayout navigation = row(box);
        up = button(navigation,S.get(R.string.files_6), () -> navigate(FilePolicy.parent(current)));
        refresh = button(navigation,S.get(R.string.files_7), () -> load(false));
        paste = button(navigation,S.get(R.string.files_8), this::paste);
        progress = new DeferredProgress(box,100);
        progress.setIndeterminate(true);
        status = Ui.text(box,"",13);
        list = new ListView(this);
        list.setScrollbarFadingEnabled(false);
        filter=new LoadedFilter<>(box,shown,e->e.name,e->e.size,e->"directory".equals(e.type)?
            getString(R.string.storage_directory):StorageProfile.suffix(e.name),e->e.modified,R.string.time_modified,()->{
            filter.update();adapter.notifyDataSetChanged();list.setSelection(0);
        });
        filter.review(R.string.depth_folders,this::compareFolder);
        if(getLastNonConfigurationInstance() instanceof LoadedViewState.Folders){
            folders=(LoadedViewState.Folders)getLastNonConfigurationInstance();
            filter.restore(folders.get(current));
        }
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, filter.visible);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,position,id) -> {
            if (busy || loading) return;
            Entry entry = adapter.getItem(position);
            if (entry == null) return;
            if ("directory".equals(entry.type)) navigate(entry.path); else actions(entry);
        });
        list.setOnItemLongClickListener((parent,v,position,id) -> {
            if (!busy && !loading) actions(adapter.getItem(position));
            return true;
        });
        box.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        next = Ui.button(box,S.get(R.string.files_9),v -> load(true));
        setContentView(box);
    }

    @Override protected void onResume() {
        super.onResume(); Shell.listen(connection);
        if (!busy) load(false);else updateButtons();
    }
    @Override protected void onPause() { Shell.unlisten(connection); super.onPause(); }
    @Override public Object onRetainNonConfigurationInstance(){
        folders.put(current,filter.snapshot(list,e->e.path));return folders;
    }
    @Override protected void onDestroy() { ++loadGeneration;filter.close();super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("path",current); state.putString("copied",copied); super.onSaveInstanceState(state);
    }

    private static LinearLayout row(LinearLayout box) {
        LinearLayout row = new LinearLayout(box.getContext()); row.setOrientation(LinearLayout.HORIZONTAL);row.setBaselineAligned(false);
        box.addView(row); return row;
    }
    private Button button(LinearLayout row, String title, Runnable click) {
        Button button = Ui.control(this);
        button.setText(title); button.setAllCaps(false); button.setTextSize(14);
        Desk.secondary(button);
        button.setMinimumHeight(Ui.dp(this,48));
        button.setOnClickListener(v -> { if (!busy && !loading) click.run(); });
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
        if(row.getChildCount()>0)params.setMarginStart(Ui.dp(this,4));
        row.addView(button,params); return button;
    }
    boolean willNavigate(){return FilePolicy.parent(current)!=null&&!busy&&!loading&&Shell.ready();}
    @Override public void onBackPressed(){
        String parent=FilePolicy.parent(current);
        if(parent!=null&&!busy&&!loading&&Shell.ready()){navigate(parent);return;}
        super.onBackPressed();
    }
    private void navigate(String path) {
        if (busy || loading || !FilePolicy.allowed(path,true)) return;
        if(!path.equals(current)){
            folderDirection=path.equals(FilePolicy.parent(current))?-1:1;
            folders.put(current,filter.snapshot(list,e->e.path));
            complete=false;shown.clear();filter.restore(folders.get(path));adapter.notifyDataSetChanged();nextOffset=-1;updateButtons();
        }
        current = path; location.setText(path); copied = copied != null && FilePolicy.allowed(copied,false) ? copied : null;
        load(false);
    }
    private void updateButtons() {
        boolean enabled = !busy && !loading;
        data.setEnabled(enabled); obb.setEnabled(enabled); refresh.setEnabled(enabled); recycle.setEnabled(enabled);
        up.setEnabled(enabled && FilePolicy.parent(current) != null);
        paste.setEnabled(enabled && copied != null && Shell.ready() && !FilePolicy.inRecycle(current));
        next.setVisibility(nextOffset >= 0 ? View.VISIBLE : View.GONE); next.setEnabled(enabled && nextOffset >= 0);
        list.setEnabled(enabled); progress.setVisibility(busy || loading ? View.VISIBLE : View.GONE);
    }

    static RecordDiff metadata(List<Entry> entries){
        RecordDiff out=new RecordDiff();
        for(Entry e:entries){
            if("unavailable".equals(e.type)||e.modified<0||e.size<0)throw new IllegalArgumentException();
            out.put(e.name,e.type+" · "+e.size+" B · "+e.modified);
        }
        return out;
    }
    private RecordDiff baseline;
    private String baselinePath;
    private boolean complete;
    private int expectedCount;
    private boolean consistent;
    private void compareFolder(){
        if(busy||loading||!complete||!Shell.ready()){
            message(getString(R.string.depth_folders),getString(R.string.depth_incomplete));return;
        }
        int revision=loadGeneration;
        final String folder=current;
        RecordDiff now;
        try{
            now=metadata(shown);
        }catch(IllegalArgumentException invalid){
            message(getString(R.string.depth_folders),getString(R.string.depth_incomplete));return;
        }
        boolean comparable=baseline!=null&&folder.equals(baselinePath);
        List<String> diff=comparable?baseline.compare(now,false):new java.util.ArrayList<>();
        int added=0,removed=0;
        for(String row:diff){
            if(row.startsWith("+ "))added++;
            if(row.startsWith("− "))removed++;
        }
        String detail=getString(R.string.depth_folder_note)+"\n\nA  "+(baseline==null?"—":baselinePath+" × "+baseline.rows.size())+
            "\nB  "+folder+" × "+now.rows.size()+(comparable?"\nΣ "+diff.size()+"   + "+added+"   − "+removed+"   Δ "+(diff.size()-added-removed):"");
        android.app.AlertDialog.Builder builder=new android.app.AlertDialog.Builder(this)
            .setTitle(R.string.depth_folders).setMessage(detail)
            .setPositiveButton(R.string.power_mark,(d,w)->{
                if(revision==loadGeneration&&!busy&&!loading&&folder.equals(current)){baseline=now;baselinePath=folder;}
            }).setNegativeButton(android.R.string.cancel,null);
        if(!diff.isEmpty())builder.setNeutralButton(R.string.depth_changes,(d,w)->
            SearchPicker.show(this,R.string.depth_changes,diff,i->message(getString(R.string.depth_changes),diff.get(i))));
        else if(baseline!=null)builder.setNeutralButton(R.string.power_mark_clear,(d,w)->{baseline=null;baselinePath=null;});
        builder.show();
    }
    private void load(boolean append) {
        if (busy || loading) return;
        if (!ChangeLog.primaryUser()) { updateButtons(); status.setText(S.get(R.string.files_10)); return; }
        if (!Shell.ready()) { connection.run(); return; }
        if (append && nextOffset < 0) return;
        final String requested = current;
        final int offset = append ? nextOffset : 0, token = ++loadGeneration;
        complete=false;
        loading = true; status.setText(S.get(R.string.files_11)); updateButtons();
        Shell.background(() -> {
            Shell.Result result = Shell.fileListNow(requested,offset);
            List<Entry> entries = new ArrayList<>(); String error = null; int following = -1, total = 0, unsupported = 0;
            if (result.ok) {
                try {
                    JSONObject object = new JSONObject(result.output);
                    if (!requested.equals(object.getString("path"))) throw new IllegalStateException(S.get(R.string.files_12));
                    JSONArray items = object.getJSONArray("entries");
                    if (items.length() > 200) throw new IllegalStateException(S.get(R.string.files_13));
                    for (int i = 0; i < items.length(); i++) entries.add(new Entry(items.getJSONObject(i),requested));
                    following = object.getInt("nextOffset"); total = object.getInt("total");
                    unsupported = object.optInt("unsupportedNames");
                    if (following != -1 && following <= offset) throw new IllegalStateException(S.get(R.string.files_14));
                } catch (Exception e) { error = S.get(R.string.files_15, e.getMessage()); }
            } else error = result.output;
            final String failure = error;
            final int nextPage = following, count = total, hidden = unsupported;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != loadGeneration) return;
                loading = false;
                if (failure != null) {
                    if (!append) { shown.clear(); filter.update();adapter.notifyDataSetChanged(); }
                    nextOffset = -1; status.setText(failure);
                } else {
                    if (!append) shown.clear();
                    shown.addAll(entries);filter.update();adapter.notifyDataSetChanged(); nextOffset = nextPage;
                    if(!append){expectedCount=count;consistent=true;}
                    consistent&=expectedCount==count&&hidden==0;
                    complete=consistent&&nextPage<0&&shown.size()==count;
                    boolean waiting=filter.align(list,e->e.path,nextPage>=0);
                    if(!append&&folderDirection!=0)Motion.page(list,folderDirection);
                    status.setText(S.get(R.string.files_16, shown.size(), count, (hidden > 0 ? S.get(R.string.files_17, hidden) : ""), (copied != null ? S.get(R.string.files_18, FilePolicy.name(copied)) : "")));
                    if(waiting)status.append("\n"+getString(R.string.folder_more));
                }
                folderDirection=0;updateButtons();
            });
        });
    }

    private void actions(Entry entry) {
        if (entry == null) return;
        if (!entry.supported()) {
            message(S.get(R.string.files_19),entry.reason.isEmpty() ? S.get(R.string.files_20) : entry.reason); return;
        }
        if (FilePolicy.inRecycle(entry.path)) {
            new AlertDialog.Builder(this).setTitle(S.get(R.string.files_21))
                    .setMessage(S.get(R.string.files_22))
                    .setPositiveButton(S.get(R.string.files_23),(d,w) -> openRecycle()).setNegativeButton(S.get(R.string.files_24),null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(entry.name).setItems(new String[]{S.get(R.string.files_25),S.get(R.string.files_26),S.get(R.string.files_27),S.get(R.string.files_28)},(dialog,index) -> {
            if (index == 0) {
                copied = entry.path; status.setText(S.get(R.string.files_29, entry.name)); updateButtons();
            } else if (index == 1) rename(entry); else if (index == 2) moveToRecycle(entry); else delete(entry);
        }).setNegativeButton(S.get(R.string.files_24),null).show();
    }

    private void rename(Entry entry) {
        EditText name = new EditText(this); name.setSingleLine(); name.setText(entry.name); name.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(S.get(R.string.files_26))
                .setMessage(S.get(R.string.files_30))
                .setView(name).setPositiveButton(S.get(R.string.files_26),null).setNegativeButton(S.get(R.string.files_24),null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String destination = FilePolicy.child(FilePolicy.parent(entry.path),name.getText().toString());
            if (!FilePolicy.validRename(entry.path,destination)) { name.setError(S.get(R.string.files_31)); return; }
            dialog.dismiss();
            mutate(S.get(R.string.files_32, entry.name),"rename",entry.path,destination,
                    new String[]{"modify-file","rename",destination,entry.path});
        }));
        dialog.show();
    }

    private void paste() {
        if (!FilePolicy.allowed(copied,false)) return;
        final String source = copied, directory = current;
        EditText name = new EditText(this); name.setSingleLine(); name.setText(FilePolicy.name(source));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(S.get(R.string.files_33))
                .setMessage(S.get(R.string.files_34, source, directory))
                .setView(name).setPositiveButton(S.get(R.string.files_25),null).setNegativeButton(S.get(R.string.files_24),null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String destination = FilePolicy.child(directory,name.getText().toString());
            if (destination == null || FilePolicy.nested(source,destination)) { name.setError(S.get(R.string.files_35)); return; }
            dialog.dismiss(); mutate(S.get(R.string.files_36, FilePolicy.name(source)),"copy",source,destination,null);
        }));
        dialog.show();
    }

    private void openRecycle() {
        try { startActivity(new android.content.Intent(this, RecycleActivity.class)); }
        catch (RuntimeException e) { message(S.get(R.string.files_37), String.valueOf(e.getMessage())); }
    }

    /** Measures first so a full bin is reported before anything moves; nothing is deleted automatically. */
    private void moveToRecycle(Entry entry) {
        if (busy || loading) return;
        if (!FilePolicy.recyclable(entry.path)) {
            new AlertDialog.Builder(this).setTitle(S.get(R.string.files_38))
                    .setMessage(S.get(R.string.files_39, entry.path))
                    .setPositiveButton(S.get(R.string.files_40),(d,w) -> delete(entry)).setNegativeButton(S.get(R.string.files_24),null).show();
            return;
        }
        busy = true; status.setText(S.get(R.string.files_41)); updateButtons();
        final int token = loadGeneration;
        Shell.background(() -> {
            String problem = null; long size = -1, used = -1;
            try {
                RecycleBin.Scan scan = RecycleBin.scanNow(getApplicationContext());
                used = scan.total; size = RecycleBin.measureNow(entry.path);
            } catch (Exception e) { problem = e.getMessage(); }
            final String failure = problem; final long itemSize = size, inBin = used;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != loadGeneration) { busy = false; return; }
                busy = false; updateButtons();
                long cap = RecycleBin.cap(this);
                if (failure != null) { message(S.get(R.string.files_42), failure); return; }
                if (inBin + itemSize > cap) {
                    new AlertDialog.Builder(this).setTitle(S.get(R.string.files_43))
                            .setMessage(S.get(R.string.files_44, InstallCheck.bytes(inBin), InstallCheck.bytes(cap), InstallCheck.bytes(itemSize)))
                            .setPositiveButton(S.get(R.string.files_23),(d,w) -> openRecycle())
                            .setNeutralButton(S.get(R.string.files_40),(d,w) -> delete(entry))
                            .setNegativeButton(S.get(R.string.files_24),null).show();
                    return;
                }
                busy = true; status.setText(S.get(R.string.files_45)); updateButtons();
                RecycleBin.moveIn(getApplicationContext(), entry.path, result -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    if (result.ok && FilePolicy.nested(entry.path, copied)) copied = null;
                    updateButtons();
                    if (!result.ok && result.output.contains("不支持原子且不覆盖的重命名")) {
                        new AlertDialog.Builder(this).setTitle(S.get(R.string.files_46))
                                .setMessage(S.get(R.string.files_47, result.output))
                                .setPositiveButton(S.get(R.string.files_40),(d,w) -> delete(entry)).setNegativeButton(S.get(R.string.files_24),null).show();
                    } else message(result.ok ? S.get(R.string.files_48) : S.get(R.string.files_49), result.ok
                            ? S.get(R.string.files_50, entry.name, InstallCheck.bytes(itemSize))
                            : result.output);
                    load(false);
                });
            });
        });
    }

    private void delete(Entry entry) {
        new AlertDialog.Builder(this).setTitle(S.get(R.string.files_51, entry.name))
                .setMessage(S.get(R.string.files_53, entry.path, ("directory".equals(entry.type) ? S.get(R.string.files_52) : "")))
                .setPositiveButton(S.get(R.string.files_54),(d,w) -> new AlertDialog.Builder(this).setTitle(S.get(R.string.files_55))
                        .setMessage(S.get(R.string.files_56, entry.path))
                        .setPositiveButton(S.get(R.string.files_57),(dd,ww) -> mutate(S.get(R.string.files_58, entry.name),"delete",entry.path,"",null))
                        .setNegativeButton(S.get(R.string.files_24),null).show())
                .setNegativeButton(S.get(R.string.files_24),null).show();
    }

    private void mutate(String title,String operation,String source,String destination,String[] undo) {
        if (busy || loading) return;
        busy = true; status.setText(S.get(R.string.files_59, title)); updateButtons();
        ChangeLog.apply(getApplicationContext(),title,"@file:" + source,
                () -> {
                    ChangeLog.Plan plan = new ChangeLog.Plan(() -> Shell.fileOperationNow(operation,source,destination),undo);
                    return "delete".equals(operation) ? plan.withTargets("@file:" + source)
                            : plan.withTargets("@file:" + source,"@file:" + destination);
                },result -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    if (result.ok && "delete".equals(operation) && FilePolicy.nested(source,copied)) copied = null;
                    // Renaming a directory also moves a file chosen for copying inside it.
                    if (result.ok && "rename".equals(operation) && FilePolicy.nested(source,copied)) {
                        String moved = destination + copied.substring(source.length());
                        copied = FilePolicy.allowed(moved,false) ? moved : null;
                    }
                    updateButtons();
                    message(result.ok ? S.get(R.string.files_60) : S.get(R.string.files_61),result.output);
                    load(false);
                });
    }
    private void message(String title,String text) {
        if (isDestroyed() || isFinishing()) return;
        SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton(S.get(R.string.files_62),null));
    }
    private static String bytes(long value) {
        if (value < 0) return S.get(R.string.rb_size_unknown);
        if (value >= 1024L*1024*1024) return String.format(Locale.ROOT,"%.2f GiB",value/(1024d*1024*1024));
        if (value >= 1024L*1024) return String.format(Locale.ROOT,"%.2f MiB",value/(1024d*1024));
        if (value >= 1024) return String.format(Locale.ROOT,"%.1f KiB",value/1024d);
        return value + " B";
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(loading||shown.isEmpty())return;
        int folders=0,unknown=0;long bytes=0,max=-1;
        for(Entry item:shown){
            if("directory".equals(item.type)){folders++;continue;}
            if(item.size<0){unknown++;continue;}
            bytes+=item.size;max=Math.max(max,item.size);
        }
        p.add(R.string.field_limit,shown.size());p.add(R.string.field_folders,folders);
        p.add(R.string.field_files,shown.size()-folders);p.sizes(bytes,unknown,max);
    }
}
