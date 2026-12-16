package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AppsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int EXPORT_FILE = 30;
    private static final class App {
        final String label, pkg, match;
        final int uid;
        final boolean system, enabled, installed;
        final AppTargetPolicy.Target reviewed;
        App(String label, PackageInfo packageInfo) {
            ApplicationInfo info=packageInfo.applicationInfo;
            reviewed=AppTargetSnapshot.describe(packageInfo);
            this.label = label.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").trim();
            uid=info.uid;pkg=info.packageName;match=(this.label+" "+pkg).toLowerCase(Locale.ROOT); system = AppOperations.system(info);
            enabled = info.enabled; installed = AppOperations.installed(info);
        }
        @Override public String toString() {
            return label + (!installed ? S.get(R.string.apps_0) : !enabled ? S.get(R.string.apps_1) : "") + "\n" + pkg;
        }
    }
    /** Retained across rotation; callbacks never retain an Activity. */
    private static final class BatchJob {
        final Context context;
        final List<App> apps;
        final AppOperations.Action action;
        final StringBuilder results = new StringBuilder();
        int index, success;
        boolean running = true, stop, shown;
        Runnable observer;
        BatchJob(Context context, List<App> apps, AppOperations.Action action) {
            this.context = context.getApplicationContext(); this.apps = new ArrayList<>(apps); this.action = action;
        }
        private static String clipped(String text) { return text.length() <= 1500 ? text : S.get(R.string.apps_2, text.substring(0, 1500)); }
        void update() { if (observer != null) observer.run(); }
        void next() {
            if (stop || index >= apps.size() || !Shell.ready()) {
                if (index < apps.size()) results.append(S.get(R.string.apps_3, (apps.size()-index)))
                        .append(stop ? S.get(R.string.apps_4) : S.get(R.string.apps_5)).append('\n');
                running = false; update(); return;
            }
            App app = apps.get(index); update();
            ChangeLog.apply(context, action.title + " " + app.label, app.pkg, () -> {
                AppTargetSnapshot current=AppTargetSnapshot.read(context,app.pkg);
                if(!app.reviewed.sameReviewedState(current.target))
                    throw new IllegalStateException(S.get(R.string.apps_6));
                return AppOperations.plan(context,app.pkg,action,current);
            }, result -> {
                results.append(result.ok ? "✓ " : S.get(R.string.apps_7)).append(app.label).append(S.get(R.string.apps_8, app.pkg))
                        .append(result.output.isEmpty() ? (result.ok ? S.get(R.string.apps_9) : S.get(R.string.apps_10)) : clipped(result.output)).append("\n\n");
                if (result.ok) success++; else stop = true;
                index++;
                next();
            });
        }
    }
    /** Retained across rotation, folding and theme changes: a configuration change must not cancel an export or drop its result. */
    private static final class ExportJob {
        static final int INSPECT = 0, PICK = 1, WRITE = 2, DONE = 3;
        final AtomicBoolean cancelled = new AtomicBoolean();
        int stage = INSPECT;
        AppExporter.Snapshot snapshot;
        String failure, part = "";
        long copied, total;
        Runnable observer;
        void update() { if (observer != null) observer.run(); }
    }
    private static final class Retained {
        final BatchJob job; final ExportJob export;
        Retained(BatchJob job, ExportJob export) { this.job = job; this.export = export; }
    }
    private final List<App> all = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();
    private ArrayAdapter<App> adapter;
    private EditText search;
    private Spinner filter;
    private ListView appList;
    private TextView status;
    private Button selectMode, batchAction, selectVisible, stopButton;
    private ProgressBar progress;
    private boolean selecting,reviewOnly;
    private Button reviewSelection;
    private ImageView resetSearch;
    private int loadGeneration;
    private BatchJob job;
    private AppExporter.Snapshot pendingExport;
    private ExportJob export;
    private final Runnable shellChanged = () -> { Shell.connect(); updateIdleStatus(); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setTitle(S.get(R.string.apps_11));
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof Retained) { job = ((Retained) retained).job; export = ((Retained) retained).export; }
        if (saved != null) {
            selecting = saved.getBoolean("selecting");reviewOnly=selecting&&saved.getBoolean("reviewOnly");
            ArrayList<String> packages = saved.getStringArrayList("selected");
            if (packages != null) selected.addAll(packages);
            String exportPkg = saved.getString("export_pkg");
            String[] paths = saved.getStringArray("export_paths");
            long[] sizes = saved.getLongArray("export_sizes");
            if (exportPkg != null && paths != null && sizes != null && paths.length == sizes.length)
                pendingExport = new AppExporter.Snapshot(exportPkg, saved.getLong("export_version"), paths, sizes, saved.getLong("export_total"));
        }
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(12 * getResources().getDisplayMetrics().density);
        box.setPadding(padding, padding, padding, padding);
        box.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(padding + i.left, padding + i.top, padding + i.right, padding + i.bottom);
            }
            return in;
        });
        box.setBackgroundColor(Desk.canvas(this));box.setFocusableInTouchMode(true);box.requestFocus();
        Desk.top(this,box,getString(R.string.apps_11),null);
        search = new EditText(this); search.setHint(S.get(R.string.apps_12)); search.setSingleLine();
        LinearLayout searchLine=Desk.searchBox(box,search);
        resetSearch=Desk.action(searchLine,R.drawable.desk_clear,getString(R.string.desk_clear),v->search.setText(""));
        resetSearch.setVisibility(View.GONE);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});
        filter = new Spinner(this);
        filter.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{S.get(R.string.apps_13), S.get(R.string.apps_14), S.get(R.string.apps_15), S.get(R.string.apps_16), S.get(R.string.apps_17)}));
        status = new TextView(this); status.setPadding(0, 10, 0, 10);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE); progress.setMax(1000);
        LinearLayout toolbar = new LinearLayout(this); toolbar.setOrientation(LinearLayout.HORIZONTAL);
        selectMode = new Button(this); selectMode.setAllCaps(false); selectMode.setOnClickListener(v -> toggleSelection());
        selectVisible = new Button(this); selectVisible.setText(S.get(R.string.apps_18)); selectVisible.setOnClickListener(v -> {
            if (busy()) return;
            for (int i=0;i<adapter.getCount();i++) { App a=adapter.getItem(i); if(a!=null) selected.add(a.pkg); }
            syncChecks(); updateControls();
        });
        batchAction = new Button(this); batchAction.setText(S.get(R.string.apps_19)); batchAction.setOnClickListener(v -> batchActions());
        toolbar.addView(selectMode, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(selectVisible, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(batchAction, new LinearLayout.LayoutParams(0, -2, 1));
        stopButton = new Button(this); stopButton.setText(S.get(R.string.apps_20)); stopButton.setVisibility(View.GONE);
        stopButton.setOnClickListener(v -> {
            if (export != null) { export.cancelled.set(true); status.setText(S.get(R.string.apps_21)); }
            else if (job != null && job.running) { job.stop=true; status.setText(S.get(R.string.apps_22)); }
        });
        for(Button b:new Button[]{selectMode,selectVisible,batchAction,stopButton}){
            b.setAllCaps(false);b.setTextSize(13);b.setMinimumHeight(Ui.dp(this,48));b.setStateListAnimator(null);Desk.secondary(b);
        }
        reviewSelection=Ui.button(box,getString(R.string.desk_selected_only),v->{reviewOnly=!reviewOnly;show();});
        Desk.secondary(reviewSelection);
        appList = new ListView(this);
        Desk.surface(appList,Desk.paper(this),18,true);appList.setClipToOutline(true);
        appList.setDivider(new android.graphics.drawable.ColorDrawable(Desk.edge(this)));appList.setDividerHeight(1);
        adapter = makeAdapter();
        appList.setAdapter(adapter); appList.setChoiceMode(selecting ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_NONE);
        appList.setOnItemClickListener((p,v,pos,id) -> {
            App app = adapter.getItem(pos); if (app == null) return;
            if (busy()) { syncChecks(); return; }
            if (selecting) {
                if (appList.isItemChecked(pos)) selected.add(app.pkg); else selected.remove(app.pkg);
                if(reviewOnly){if(selected.isEmpty())reviewOnly=false;show();}else updateControls();
            } else actions(app);
        });
        if(saved!=null){
            search.setText(saved.getString("search",""));
            filter.setSelection(Math.max(0,Math.min(saved.getInt("filter"),filter.getCount()-1)));
        }
        box.addView(filter); box.addView(status); box.addView(progress); box.addView(toolbar);
        box.addView(stopButton); box.addView(appList, new LinearLayout.LayoutParams(-1, 0, 1)); setContentView(box);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
            @Override public void onTextChanged(CharSequence s,int a,int b,int c) {}
            @Override public void afterTextChanged(Editable s) { show(); }
        });
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p,View v,int pos,long id) { show(); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        updateControls();
    }
    private ArrayAdapter<App> makeAdapter(){
        return new ArrayAdapter<App>(this,selecting?android.R.layout.simple_list_item_multiple_choice:android.R.layout.simple_list_item_1,new ArrayList<>()){
            @Override public View getView(int position,View recycled,android.view.ViewGroup parent){
                TextView v=(TextView)super.getView(position,recycled,parent);
                App current=getItem(position);
                v.setSingleLine(false);v.setMaxLines(4);v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                v.setTextSize(16);v.setTextColor(Desk.ink(AppsActivity.this));v.setMinHeight(Ui.dp(AppsActivity.this,66));
                int side=Ui.dp(AppsActivity.this,16),vertical=Ui.dp(AppsActivity.this,10);
                v.setPaddingRelative(side,vertical,side,vertical);
                if(current!=null){
                    String raw=current.toString();int split=raw.lastIndexOf('\n');
                    android.text.SpannableString text=new android.text.SpannableString(raw);
                    if(split>0){
                        text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,split,33);
                        text.setSpan(new android.text.style.RelativeSizeSpan(.80f),split+1,raw.length(),33);
                        text.setSpan(new android.text.style.ForegroundColorSpan(Ui.muted(AppsActivity.this)),split+1,raw.length(),33);
                    }
                    v.setText(text);
                }
                return v;
            }
        };
    }
    @Override protected void onResume() {
        super.onResume(); Shell.listen(shellChanged); Shell.connect();
        if (job != null) { job.observer=this::updateJob; updateJob(); }
        if (export != null) { export.observer=this::updateExport; updateExport(); }
        load();
    }
    @Override protected void onPause() {
        Shell.unlisten(shellChanged);
        if (job != null) job.observer=null;
        if (export != null) export.observer=null;
        super.onPause();
    }
    @Override public Object onRetainNonConfigurationInstance() { return job == null && export == null ? null : new Retained(job, export); }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("search",search.getText().toString());out.putInt("filter",filter.getSelectedItemPosition());
        out.putBoolean("reviewOnly",reviewOnly);
        out.putBoolean("selecting",selecting); out.putStringArrayList("selected",new ArrayList<>(selected));
        if (pendingExport != null) {
            out.putString("export_pkg",pendingExport.pkg); out.putLong("export_version",pendingExport.version);
            out.putStringArray("export_paths",pendingExport.paths); out.putLongArray("export_sizes",pendingExport.lengths);
            out.putLong("export_total",pendingExport.total);
        }
    }
    @Override protected void onDestroy() {
        loadGeneration++;
        if(prompt!=null)prompt.dismiss();
        // Leaving the page stops the export; a rotation or other configuration change keeps it running.
        if (export != null && !isChangingConfigurations()) { export.cancelled.set(true); export.observer=null; }
        super.onDestroy();
    }
    private boolean busy() { return export != null || job != null && job.running; }

    private void load() {
        final int generation = ++loadGeneration;
        if (!busy()) status.setText(S.get(R.string.apps_23));
        final Context app = getApplicationContext();
        new Thread(() -> {
            List<App> found = new ArrayList<>(); String error = null;
            try {
                PackageManager pm = app.getPackageManager();
                for (PackageInfo packageInfo : pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                    ApplicationInfo info=packageInfo.applicationInfo;
                    if(info==null||!AppOperations.installed(info)&&!AppOperations.system(info))continue;
                    String label;
                    try { CharSequence text=info.loadLabel(pm); label=text==null ? info.packageName : text.toString(); }
                    catch (RuntimeException e) { label=info.packageName; }
                    if (label.length() > 200) label = label.substring(0, 200) + "…";
                    try{found.add(new App(label,packageInfo));}catch(IllegalArgumentException invalid){/* malformed identity is not a selectable target */}
                }
                found.sort((a,b)->a.label.compareToIgnoreCase(b.label));
            } catch (RuntimeException e) { error=S.get(R.string.apps_24, e.getMessage()); }
            final String failure=error;
            Shell.ui(()-> {
                if (isDestroyed() || isFinishing() || generation!=loadGeneration) return;
                if (failure!=null) { if(!busy()) status.setText(failure); return; }
                Set<String> valid=new HashSet<>();for(App item:found)valid.add(item.pkg);
                selected.retainAll(valid);if(selected.isEmpty())reviewOnly=false;
                all.clear(); all.addAll(found); show(); updateIdleStatus();
            });
        }, "modify-app-list").start();
    }
    private void show() {
        if (adapter==null || search==null || filter==null) return;
        String q=search.getText().toString().trim().toLowerCase(Locale.ROOT); int f=filter.getSelectedItemPosition();
        List<App> visible=new ArrayList<>();
        for (App app:all) {
            if(reviewOnly){if(selected.contains(app.pkg))visible.add(app);continue;}
            if (f==0 && (app.system || !app.installed) || f==1 && (!app.system || !app.installed)
                    || f==2 && (!app.installed || app.enabled) || f==3 && (!app.system || app.installed)) continue;
            if (!q.isEmpty() && !app.match.contains(q)) continue;
            visible.add(app);
        }
        adapter.setNotifyOnChange(false);adapter.clear();adapter.addAll(visible);adapter.notifyDataSetChanged();
        syncChecks();updateControls();updateIdleStatus();
    }
    private void syncChecks() {
        appList.clearChoices();
        if (selecting) for (int i=0;i<adapter.getCount();i++) { App app=adapter.getItem(i); if(app!=null) appList.setItemChecked(i,selected.contains(app.pkg)); }
    }
    private void toggleSelection() {
        if (busy()) return;
        selecting=!selecting;reviewOnly=false;selected.clear();
        adapter=makeAdapter();
        appList.setAdapter(adapter); appList.setChoiceMode(selecting ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_NONE); show();
    }
    private void updateControls() {
        if (selectMode==null) return;
        resetSearch.setVisibility(!reviewOnly&&search.length()>0?View.VISIBLE:View.GONE);
        reviewSelection.setVisibility(selecting&&!selected.isEmpty()?View.VISIBLE:View.GONE);
        reviewSelection.setText(reviewOnly?R.string.desk_selected_back:R.string.desk_selected_only);
        reviewSelection.setEnabled(!busy());filter.setEnabled(!reviewOnly);search.setEnabled(!reviewOnly);
        selectMode.setText(selecting ? S.get(R.string.apps_25) : S.get(R.string.apps_26)); selectMode.setEnabled(!busy());
        selectVisible.setVisibility(selecting ? View.VISIBLE : View.GONE); selectVisible.setEnabled(!busy());
        batchAction.setVisibility(selecting ? View.VISIBLE : View.GONE);
        batchAction.setText(S.get(R.string.apps_27, selected.size())); batchAction.setEnabled(!busy() && !selected.isEmpty());
        appList.setEnabled(!busy());
    }
    private void updateIdleStatus() {
        if(status==null || isDestroyed() || isFinishing() || busy())return;
        status.setText(S.get(R.string.apps_28, all.size(), (adapter==null?0:adapter.getCount()), (!Shell.ready() ? S.get(R.string.apps_29) : "")));
    }
    private AlertDialog prompt;
    private void actions(App app) {
        if (busy()) return;
        String[] items=app.installed ? new String[]{app.enabled?S.get(R.string.apps_30):S.get(R.string.apps_31),S.get(R.string.apps_32),S.get(R.string.apps_33),S.get(R.string.apps_34),S.get(R.string.apps_35),S.get(R.string.apps_36),S.get(R.string.apps_37),S.get(R.string.apps_38),getString(R.string.appdiag_title),S.get(R.string.apps_39)}
                : new String[]{S.get(R.string.apps_40),S.get(R.string.apps_39)};
        prompt=new AlertDialog.Builder(this).setTitle(app.label).setItems(items,(d,index)-> {
            if(!app.installed){if(index==0)confirm(single(app),AppOperations.Action.RESTORE);else details(app);return;}
            switch(index){
                case 0:confirm(single(app),app.enabled?AppOperations.Action.DISABLE:AppOperations.Action.ENABLE);break;
                case 1:confirm(single(app),AppOperations.Action.UNINSTALL);break;
                case 2:confirm(single(app),AppOperations.Action.FORCE_STOP);break;
                case 3:confirm(single(app),AppOperations.Action.RESTRICT);break;
                case 4:confirm(single(app),AppOperations.Action.UNRESTRICT);break;
                case 5:startActivity(new Intent(this,PermissionsActivity.class).putExtra("package",app.pkg));break;
                case 6:chooseExport(app);break;
                case 7:confirm(single(app),AppOperations.Action.CACHE);break;
                case 8:startActivity(new Intent(this,AppDiagnosticsActivity.class).putExtra("package",app.pkg));break;
                default:details(app);
            }
        }).show();
    }
    private static List<App> single(App app) { List<App> items=new ArrayList<>();items.add(app);return items; }
    private void details(App app) {
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+app.pkg)));}
        catch(RuntimeException e){message(S.get(R.string.apps_41),e.getMessage());}
    }
    private void batchActions() {
        if(busy())return;
        List<App> targets=new ArrayList<>();for(App app:all)if(selected.contains(app.pkg))targets.add(app);
        if(targets.size()!=selected.size()){message(getString(R.string.apps_42),getString(R.string.desk_apps_changed));return;}
        if(targets.isEmpty()){message(S.get(R.string.apps_42),S.get(R.string.apps_43));return;}
        AppOperations.Action[] actions=AppOperations.Action.values();String[] titles=new String[actions.length];
        for(int i=0;i<actions.length;i++)titles[i]=actions[i].title;
        prompt=new AlertDialog.Builder(this).setTitle(S.get(R.string.apps_44, targets.size()))
                .setItems(titles,(d,index)->confirm(targets,actions[index])).show();
    }
    private void confirm(List<App> targets,AppOperations.Action action) {
        if(busy())return;
        if(!Shell.ready()){message(S.get(R.string.apps_45),S.get(R.string.apps_46));return;}
        StringBuilder text=new StringBuilder();
        for(int i=0;i<Math.min(targets.size(),15);i++) {
            App app=targets.get(i);text.append(app.label).append("\n").append(app.pkg).append('\n');
        }
        if(targets.size()>15)text.append(S.get(R.string.apps_47, (targets.size()-15)));
        text.append(S.get(R.string.apps_48));
        if(action==AppOperations.Action.UNINSTALL)text.append(S.get(R.string.apps_49));
        else if(action==AppOperations.Action.FORCE_STOP)text.append(S.get(R.string.apps_50));
        else if(action==AppOperations.Action.CACHE)text.append(S.get(R.string.apps_51));
        else if(action==AppOperations.Action.RESTORE)text.append(S.get(R.string.apps_52));
        final boolean again=action==AppOperations.Action.UNINSTALL;
        prompt=new AlertDialog.Builder(this).setTitle(S.get(R.string.apps_53, action.title, targets.size())).setMessage(text)
                .setNegativeButton(S.get(R.string.apps_54),null).setPositiveButton(again?S.get(R.string.apps_55):S.get(R.string.apps_56),(d,w)-> {
                    if(again){
                        List<String> names=new ArrayList<>();
                        for(App app:targets)names.add(app.label+"\n"+app.pkg);
                        ListView list=new ListView(this);
                        TextView warning=Desk.label(this,getString(R.string.desk_confirm_detail),15,Desk.ink(this),true);
                        Desk.pad(warning,20,16);
                        list.addHeaderView(warning,null,false);
                        list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,names){
                            @Override public View getView(int pos,View recycled,android.view.ViewGroup parent) {
                                TextView row=recycled instanceof TextView?(TextView)recycled:
                                        Desk.label(AppsActivity.this,"",15,Desk.ink(AppsActivity.this),false);
                                row.setText(getItem(pos));Desk.pad(row,20,12);
                                return row;
                            }
                            @Override public boolean isEnabled(int pos) { return false; }
                            @Override public boolean areAllItemsEnabled(){return false;}
                        });
                        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
                        int max=Math.min(Ui.dp(this,380),getResources().getDisplayMetrics().heightPixels/2);
                        frame.addView(list,new android.widget.FrameLayout.LayoutParams(-1,max));
                        prompt=new AlertDialog.Builder(this).setTitle(getResources().getQuantityString(R.plurals.desk_confirm_remove,targets.size(),targets.size()))
                            .setView(frame)
                            .setNegativeButton(S.get(R.string.apps_54),null).setPositiveButton(S.get(R.string.apps_59),(dd,ww)->startJob(targets,action)).show();
                    }
                    else startJob(targets,action);
                }).show();
    }
    private void startJob(List<App> targets,AppOperations.Action action) {
        if(busy())return;
        job=new BatchJob(getApplicationContext(),targets,action);job.observer=this::updateJob;job.next();
    }
    private void updateJob() {
        if(job==null || isDestroyed() || isFinishing())return;
        progress.setVisibility(job.running?View.VISIBLE:View.GONE);progress.setIndeterminate(false);
        progress.setProgress(job.apps.isEmpty()?0:(int)(1000L*job.index/job.apps.size()));
        stopButton.setVisibility(job.running?View.VISIBLE:View.GONE);stopButton.setText(S.get(R.string.apps_20));
        status.setText(job.running?S.get(R.string.apps_60, job.action.title, (job.index+1), job.apps.size())
                :S.get(R.string.apps_61, job.success, job.apps.size()));
        updateControls();
        if(!job.running && !job.shown){job.shown=true;selected.clear();reviewOnly=false;message(S.get(R.string.apps_62),job.results.toString());load();}
    }
    private void chooseExport(App app) {
        if(busy())return;
        final ExportJob task=new ExportJob();export=task;task.observer=this::updateExport;updateExport();
        final Context context=getApplicationContext();
        new Thread(()->{
            AppExporter.Snapshot snapshot=null;String failure=null;
            try{snapshot=AppExporter.inspect(context,app.pkg);}catch(Exception e){failure=e.getMessage();}
            final AppExporter.Snapshot ready=snapshot;final String error=failure;
            Shell.ui(()->{task.snapshot=ready;task.failure=error;task.stage=ExportJob.PICK;task.update();});
        },"modify-export-inspect").start();
    }
    /** Runs on the current Activity only; results that arrive during a rotation are shown by the new page. */
    private void updateExport() {
        final ExportJob task=export;
        if(task==null || isDestroyed() || isFinishing())return;
        if(task.stage==ExportJob.INSPECT){status.setText(S.get(R.string.apps_63));updateControls();return;}
        if(task.stage==ExportJob.PICK){
            export=null;updateControls();
            if(task.snapshot==null){message(S.get(R.string.apps_64),task.failure);updateIdleStatus();return;}
            AppExporter.Snapshot ready=task.snapshot;pendingExport=ready;
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(ready.split()?"application/zip":"application/vnd.android.package-archive")
                    .putExtra(Intent.EXTRA_TITLE,ready.filename());
            try{startActivityForResult(intent,EXPORT_FILE);}
            catch(RuntimeException e){pendingExport=null;message(S.get(R.string.apps_65),e.getMessage());}
            updateIdleStatus();return;
        }
        if(task.stage==ExportJob.WRITE){
            progress.setVisibility(View.VISIBLE);progress.setIndeterminate(false);
            progress.setProgress(task.total<=0?0:(int)Math.min(1000,1000d*task.copied/task.total));
            stopButton.setText(S.get(R.string.apps_66));stopButton.setVisibility(View.VISIBLE);
            status.setText(task.part.isEmpty()?S.get(R.string.apps_67):S.get(R.string.apps_68, task.part, (task.copied/1048576), (task.total/1048576)));
            updateControls();return;
        }
        export=null;
        progress.setVisibility(View.GONE);stopButton.setVisibility(View.GONE);updateControls();
        AppExporter.Snapshot snapshot=task.snapshot;
        message(task.failure==null?S.get(R.string.apps_69):S.get(R.string.apps_70),task.failure==null?
                snapshot.filename()+"\n"+(snapshot.split()?S.get(R.string.apps_71):S.get(R.string.apps_72))
                :S.get(R.string.apps_73, task.failure));
        updateIdleStatus();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=EXPORT_FILE)return;
        AppExporter.Snapshot snapshot=pendingExport;pendingExport=null;
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(snapshot==null){message(S.get(R.string.apps_74),S.get(R.string.apps_75));return;}
        if(busy()){message(S.get(R.string.apps_74),S.get(R.string.apps_76));return;}
        final ExportJob task=new ExportJob();task.stage=ExportJob.WRITE;task.snapshot=snapshot;task.total=snapshot.total;
        export=task;task.observer=this::updateExport;updateExport();
        Uri destination=data.getData();Context context=getApplicationContext();
        new Thread(()->{
            String error=null;
            try{AppExporter.write(context,snapshot,destination,task.cancelled,(copied,total,part)->Shell.ui(()->{
                if(task.stage!=ExportJob.WRITE)return;
                task.copied=copied;task.total=total;task.part=part;task.update();
            }));}catch(Exception e){error=e.getMessage();}
            final String failure=error;
            Shell.ui(()->{task.failure=failure;task.stage=ExportJob.DONE;task.update();});
        },"modify-apk-export").start();
    }
    private void message(String title,String text) {
        if(isDestroyed()||isFinishing())return;
        final String raw=text==null?S.get(R.string.apps_77):text;
        final String safe=raw.length()<=32000?raw:S.get(R.string.apps_78, raw.substring(0,32000));
        prompt=new AlertDialog.Builder(this).setTitle(title).setMessage(safe).setPositiveButton(S.get(R.string.apps_79),null)
                .setNeutralButton(S.get(R.string.apps_80),(d,w)->{
                    Desk.copyReport(this,S.get(R.string.apps_81),safe);
                }).show();
    }
}

