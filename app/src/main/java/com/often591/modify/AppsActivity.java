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
        final String label, pkg;
        final int uid;
        final boolean system, enabled, installed;
        final AppTargetPolicy.Target reviewed;
        final long bytes;
        final int count, target, splits;
        final boolean debug;
        final AccessPolicy.Row grants;
        boolean shared;
        private static final java.util.regex.Pattern UNSAFE_LABEL =
                java.util.regex.Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
        App(String label, PackageInfo packageInfo) {
            ApplicationInfo info=packageInfo.applicationInfo;
            reviewed=AppTargetSnapshot.describe(packageInfo);
            this.label = UNSAFE_LABEL.matcher(label).replaceAll(" ").trim();
            uid=info.uid;pkg=info.packageName;system = AppOperations.system(info);
            enabled = info.enabled; installed = AppOperations.installed(info);
            target=info.targetSdkVersion;
            debug=(info.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0;
            splits=info.splitSourceDirs==null?0:info.splitSourceDirs.length;
            bytes=installed?AppDiagnostics.apkBytes(info.sourceDir,info.splitSourceDirs):-1;
            count=packageInfo.requestedPermissions==null?0:packageInfo.requestedPermissions.length;
            grants=AccessStore.describe(null,packageInfo,false);
            StringBuilder terms=new StringBuilder(label.length()+pkg.length()+16);
            terms.append(this.label).append(' ').append(pkg).append(' ').append(uid);
            if(packageInfo.requestedPermissions!=null)for(String perm:packageInfo.requestedPermissions){
                if(terms.length()>=32000)break;
                if(perm!=null)terms.append(' ').append(perm);
            }
            lookup=terms.toString().toLowerCase(Locale.ROOT);
        }
        final String lookup;
        int nGranted(){return grants==null||grants.known!=grants.declared?-1:Long.bitCount(grants.granted);}
        boolean accepts(int state,long now){
            switch(state){
                case 1:return installed&&enabled;
                case 2:return installed&&!enabled;
                case 3:return installed&&splits>0;
                case 4:return installed&&shared;
                case 5:return installed&&reviewed.updatedAt<=now&&reviewed.updatedAt>=now-604800000L;
                case 6:return grants!=null&&(grants.granted(0)||grants.granted(1));
                case 7:return grants!=null&&(grants.granted(2)||grants.granted(3)||grants.granted(4));
                case 8:return installed&&debug;
                default:return true;
            }
        }
        long metric(int sort){
            switch(sort){
                case 1:return reviewed.updatedAt;
                case 2:return reviewed.installedAt;
                case 3:return bytes;
                case 4:return count;
                case 5:return nGranted();
                case 6:return target;
                case 7:return uid;
                default:return 0;
            }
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
    private Button refine;
    private int sort,condition;
    private boolean reverse;
    private ListView appList;
    private TextView status;
    private Button selectMode, batchAction, selectVisible, stopButton;
    private DeferredProgress progress;
    private boolean selecting,reviewOnly;
    private Button reviewSelection;
    private ImageView resetSearch;
    private volatile int loadGeneration;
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
            sort=saved.getInt("order");condition=saved.getInt("condition");reverse=saved.getBoolean("reverse");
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
        LinearLayout toolbar = new LinearLayout(this); toolbar.setOrientation(LinearLayout.HORIZONTAL);toolbar.setBaselineAligned(false);
        selectMode = Ui.control(this); selectMode.setAllCaps(false); selectMode.setOnClickListener(v -> toggleSelection());
        selectVisible = Ui.control(this); selectVisible.setText(S.get(R.string.apps_18)); selectVisible.setOnClickListener(v -> {
            if (busy()) return;
            for (int i=0;i<adapter.getCount();i++) { App a=adapter.getItem(i); if(a!=null) selected.add(a.pkg); }
            syncChecks(); updateControls();
        });
        batchAction = Ui.control(this); batchAction.setText(S.get(R.string.apps_19)); batchAction.setOnClickListener(v -> batchActions());
        toolbar.addView(selectMode, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(selectVisible, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(batchAction, new LinearLayout.LayoutParams(0, -2, 1));
        stopButton = Ui.control(this); stopButton.setText(S.get(R.string.apps_20)); stopButton.setVisibility(View.GONE);
        stopButton.setOnClickListener(v -> {
            if (export != null) { export.cancelled.set(true); status.setText(S.get(R.string.apps_21)); }
            else if (job != null && job.running) { job.stop=true; status.setText(S.get(R.string.apps_22)); }
        });
        for(Button b:new Button[]{selectMode,selectVisible,batchAction,stopButton}){
            b.setAllCaps(false);b.setTextSize(13);b.setMinimumHeight(Ui.dp(this,48));Desk.secondary(b);
        }
        reviewSelection=Ui.secondary(box,getString(R.string.desk_selected_only),v->{reviewOnly=!reviewOnly;show();});
        appList = new ListView(this);
        appList.setScrollbarFadingEnabled(false);
        Desk.surface(appList,Desk.paper(this),18,true);appList.setClipToOutline(true);
        appList.setDivider(new android.graphics.drawable.ColorDrawable(Desk.edge(this)));appList.setDividerHeight(1);
        adapter = makeAdapter();
        appList.setAdapter(adapter); appList.setChoiceMode(selecting ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_NONE);
        appList.setOnItemLongClickListener((p,v,pos,id)->{
            App app=adapter.getItem(pos);
            if(!busy()&&!selecting&&app!=null&&app.installed){
                Origin.open(this,v,new Intent(this,AppDiagnosticsActivity.class).putExtra("package",app.pkg));
                return true;
            }
            return false;
        });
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
        }else if(getIntent().hasExtra("quick.query"))search.setText(getIntent().getStringExtra("quick.query"));
        LinearLayout selectors=Desk.line(this,true);
        selectors.addView(filter,Desk.flex());
        refine=Ui.button(selectors,getString(R.string.pi_sort),v->options());
        refine.setTag("apps.refine");Desk.secondary(refine);refine.setLayoutParams(Desk.flex());
        box.addView(selectors); box.addView(status); progress=new DeferredProgress(box,1000); box.addView(toolbar);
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
    private boolean inventoryReady;
    private void inventory(){
        prompt=ReferenceSlots.choose(this,R.string.inventory_diff_title,
            i->inventoryPrefs(i).getLong("@date",0),i->inventory(i),this::compareInventories);
    }
    private android.content.SharedPreferences inventoryPrefs(int slot){
        return getSharedPreferences(ReferenceSlots.prefix(slot)+"inventory_snapshot_v1",0);
    }
    private void compareInventories(){
        java.util.List<String> labels=new java.util.ArrayList<>();
        java.util.List<Integer> pairs=new java.util.ArrayList<>();
        for(int a=0;a<3;a++)for(int b=0;b<3;b++){
            long t=inventoryPrefs(a).getLong("@date",0),u=inventoryPrefs(b).getLong("@date",0);
            if(a==b||t==0||u==0||t>u||(t==u&&a>b))continue;
            labels.add(ReferenceSlots.label(this,a,t)+"\n→ "+ReferenceSlots.label(this,b,u));
            pairs.add(a*3+b);
        }
        prompt=new AlertDialog.Builder(this).setTitle(R.string.ref_compare)
            .setItems(labels.toArray(new String[0]),(d,i)->{
                int pair=pairs.get(i);
                java.util.Map<String,?> older=new java.util.HashMap<>(inventoryPrefs(pair/3).getAll());
                older.remove("@date");
                java.util.Map<String,String> newer=new java.util.HashMap<>();
                for(java.util.Map.Entry<String,?> entry:inventoryPrefs(pair%3).getAll().entrySet()){
                    if(entry.getKey().equals("@date"))continue;
                    if(!(entry.getValue() instanceof String)){
                        message(getString(R.string.ref_compare),getString(R.string.inventory_diff_invalid));return;
                    }
                    newer.put(entry.getKey(),(String)entry.getValue());
                }
                String[] types=getResources().getStringArray(R.array.inventory_diff_types);
                try{
                    InventoryDiff diff=new InventoryDiff(older,newer,types,getResources().getStringArray(R.array.inventory_diff_metrics));
                    StringBuilder summary=new StringBuilder(labels.get(i)).append("\n");
                    for(int k=0;k<types.length;k++)summary.append("\n").append(types[k]).append("  ").append(diff.totals[k]);
                    AlertDialog.Builder report=new AlertDialog.Builder(this).setTitle(R.string.ref_compare)
                        .setMessage(summary).setNegativeButton(android.R.string.cancel,null);
                    if(!diff.packages.isEmpty())report.setPositiveButton(R.string.inventory_diff_changes,(c,w)->
                        SearchPicker.show(this,R.string.inventory_diff_changes,diff.descriptions,n->
                            message(diff.packages.get(n),diff.descriptions.get(n))));
                    prompt=report.show();
                }catch(IllegalArgumentException invalid){message(getString(R.string.ref_compare),getString(R.string.inventory_diff_invalid));}
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void inventory(int slot){
        if(!inventoryReady||busy()||all.isEmpty()){
            message(getString(R.string.inventory_diff_title),getString(R.string.inventory_diff_invalid));return;
        }
        final int generation=loadGeneration;
        android.content.SharedPreferences prefs=inventoryPrefs(slot);
        java.util.Map<String,String> current=new java.util.TreeMap<>();
        long size=0;
        for(App item:all)if(item.installed){
            current.put(item.pkg,InventoryDiff.encode(item.reviewed.version,item.bytes,item.target,item.count,
                item.nGranted(),item.enabled?1:0,item.uid,item.reviewed.installedAt,item.reviewed.updatedAt));
            if(item.bytes>0)size+=item.bytes;
        }
        java.util.Map<String,?> saved=new java.util.HashMap<>(prefs.getAll());
        Object stamp=saved.remove("@date");
        String[] types=getResources().getStringArray(R.array.inventory_diff_types);
        StringBuilder summary=new StringBuilder(getString(R.string.inventory_diff_total,current.size(),
            android.text.format.Formatter.formatFileSize(this,size))).append("\n\n").append(getString(R.string.inventory_diff_help));
        LinearLayout panel=Desk.line(this,false);Desk.pad(panel,18,8);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        if(stamp instanceof Long){
            summary.append("\n\n").append(java.text.DateFormat.getDateTimeInstance().format(new java.util.Date((long)stamp)));
            try{
                InventoryDiff diff=new InventoryDiff(saved,current,types,getResources().getStringArray(R.array.inventory_diff_metrics));
                for(int n=0;n<types.length;n++)summary.append('\n').append(types[n]).append("  ").append(diff.totals[n]);
                if(!diff.packages.isEmpty()){
                    Ui.button(panel,getString(R.string.inventory_diff_changes),v->SearchPicker.show(this,R.string.inventory_diff_changes,
                        diff.descriptions,i->{
                            String key=diff.packages.get(i);
                            AlertDialog.Builder detail=new AlertDialog.Builder(this).setTitle(R.string.inventory_diff_changes)
                                .setMessage(diff.descriptions.get(i)).setNegativeButton(android.R.string.cancel,null);
                            if(current.containsKey(key))detail.setPositiveButton(R.string.inventory_diff_detail,(d,w)->{
                                if(!busy())startActivity(new Intent(this,AppDiagnosticsActivity.class).putExtra("package",key));
                            });
                            detail.show();
                        }));
                }
            }catch(IllegalArgumentException invalid){summary.append('\n').append(getString(R.string.inventory_diff_invalid));}
        }
        Ui.text(panel,summary.toString(),14);
        AlertDialog.Builder screen=new AlertDialog.Builder(this).setTitle(getResources().getStringArray(R.array.ref_slots)[slot]).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.inventory_diff_save,(dialog,w)->ReferenceSlots.save(this,stamp!=null,()->{
                if(generation!=loadGeneration||!inventoryReady||busy()||current.isEmpty()){
                    message(getString(R.string.inventory_diff_title),getString(R.string.inventory_diff_invalid));return;
                }
                android.content.SharedPreferences.Editor store=prefs.edit().clear().putLong("@date",System.currentTimeMillis());
                for(java.util.Map.Entry<String,String> item:current.entrySet())store.putString(item.getKey(),item.getValue());
                store.apply();inventory();
            }));
        if(stamp!=null)screen.setNeutralButton(R.string.inventory_diff_remove,(d,w)->
            new AlertDialog.Builder(this).setTitle(R.string.inventory_diff_remove).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(yes,which)->prefs.edit().clear().apply()).show());
        prompt=screen.show();Motion.rows(panel);
    }
    private void chooseApp(App first){
        if(!inventoryReady||busy())return;
        List<App> pool=new ArrayList<>();List<String> labels=new ArrayList<>();
        for(App app:all)if(app.installed&&(first==null||!first.pkg.equals(app.pkg))){
            pool.add(app);labels.add(app.label+"\n"+app.pkg);
        }
        int generation=loadGeneration;
        SearchPicker.show(this,first==null?R.string.compare_installed:R.string.matrix_second,labels,pos->{
            if(generation!=loadGeneration||!inventoryReady||busy())return;
            if(first==null)chooseApp(pool.get(pos));else compareApps(first,pool.get(pos));
        });
    }
    private String[] metrics(App a){
        return new String[]{a.bytes<0?"?":android.text.format.Formatter.formatFileSize(this,a.bytes),
            String.valueOf(a.reviewed.version),String.valueOf(a.target),String.valueOf(a.uid),String.valueOf(a.splits),
            String.valueOf(a.count),a.nGranted()<0?"?":String.valueOf(a.nGranted())};
    }
    private void compareApps(App a,App b){
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout body=Desk.line(this,false);scroll.addView(body);Desk.pad(body,16,6);
        Ui.text(body,"A · "+a.label+"\n"+a.pkg+"\n\nB · "+b.label+"\n"+b.pkg,15);
        if(a.uid==b.uid)Ui.text(body,getString(R.string.compare_shared),14);
        String[] fields=getResources().getStringArray(R.array.compare_fields),left=metrics(a),right=metrics(b);
        for(int i=0;i<fields.length;i++){
            LinearLayout row=Desk.line(this,true);body.addView(row);Desk.pad(row,0,6);
            row.addView(Desk.label(this,fields[i],14,Desk.ink(this),true),Desk.flex());
            row.addView(Desk.label(this,left[i],14,Desk.ink(this),false),Desk.flex());
            row.addView(Desk.label(this,right[i],14,left[i].equals(right[i])?Desk.ink(this):Desk.blue(this),false),Desk.flex());
        }
        Ui.section(body,getString(R.string.compare_perms));
        if(a.grants==null||b.grants==null)Ui.text(body,getString(R.string.pa_unknown),14);
        else{
            String[] names=getResources().getStringArray(R.array.pa_names),states=getResources().getStringArray(R.array.matrix_states);
            int diffs=0;
            for(int i=0;i<names.length;i++){
                int x=PermissionIntersection.state(a.grants,i),y=PermissionIntersection.state(b.grants,i);
                if(x!=y){Ui.text(body,names[i]+"\nA · "+states[x]+"    B · "+states[y]+"\n",14);diffs++;}
            }
            if(diffs==0)Ui.text(body,"0",14);
        }
        int generation=loadGeneration;
        prompt=new AlertDialog.Builder(this).setTitle(R.string.compare_installed).setView(scroll)
            .setNeutralButton(R.string.compare_again,(d,w)->chooseApp(generation==loadGeneration?a:null))
            .setPositiveButton(android.R.string.ok,null).show();
        Motion.rows(body);
    }
    private void footprint(){
        List<App> rows=new ArrayList<>();
        for(int i=0;i<adapter.getCount();i++){
            App app=adapter.getItem(i);
            if(app!=null&&app.installed)rows.add(app);
        }
        int n=rows.size();
        long[] sizes=new long[n];
        int[] targets=new int[n];
        for(int i=0;i<n;i++){
            sizes[i]=rows.get(i).bytes;
            targets[i]=rows.get(i).target;
        }
        ApkFootprint data=new ApkFootprint(sizes,targets);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout body=Desk.line(this,false);scroll.addView(body);Desk.pad(body,16,6);
        Ui.text(body,getString(R.string.foot_hint),14);
        Desk.secondary(Ui.button(body,getString(R.string.depth_target),tap->{
            int[] flags=new int[rows.size()];
            for(int i=0;i<rows.size();i++){
                App app=rows.get(i);
                flags[i]=(app.splits>0?1:0)|(app.enabled?0:2)|(app.shared?4:0);
            }
            boolean[] choices=new boolean[3];
            String[] filters={getString(R.string.depth_split),getString(R.string.depth_disabled),getString(R.string.depth_uid)};
            SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(R.string.depth_target).setMultiChoiceItems(filters,choices,(d,i,on)->choices[i]=on)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    int required=(choices[0]?1:0)|(choices[1]?2:0)|(choices[2]?4:0);
                    java.util.Map<Integer,ApkFootprint.Group> groups=ApkFootprint.matrix(sizes,targets,flags,required);
                    android.widget.ScrollView page=new android.widget.ScrollView(this);
                    LinearLayout sheet=Desk.line(this,false);Desk.pad(sheet,14,6);page.addView(sheet);
                    if(groups.isEmpty())Ui.text(sheet,getString(R.string.depth_none),14);
                    long total=0;
                    int matches=0,missing=0;
                    for(ApkFootprint.Group group:groups.values()){
                        total+=group.bytes;matches+=group.rows.size();missing+=group.missing;
                    }
                    if(matches>0)Ui.text(sheet,"Σ "+matches+" / "+rows.size()+" · "+
                        android.text.format.Formatter.formatFileSize(this,total)+" · ? "+missing,15);
                    for(int key:groups.keySet()){
                        int b=key%10-1;
                        int[] bounds=ApkFootprint.MIB;
                        String band=b<0?"?":bounds[b]+(b+1==bounds.length?"+":" – <"+bounds[b+1])+" MiB";
                        footprintGroup(sheet,rows,"Target SDK "+(key/10==0?"?":key/10)+" · "+band,groups.get(key),total);
                    }
                    SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(R.string.depth_target).setView(page)
                        .setPositiveButton(android.R.string.ok,null));
                }));
        }));
        footprintGroup(body,rows,getString(R.string.foot_total),data.all,data.all.bytes);
        if(data.all.bytes>0)footprintGroup(body,rows,getString(R.string.foot_largest),data.largest,data.all.bytes);
        for(int b:data.bands.keySet()){
            int[] limits=ApkFootprint.MIB;
            String label=b<0?"APK · ?":limits[b]+(b+1==limits.length?" +":" – <"+limits[b+1])+" MiB";
            footprintGroup(body,rows,label,data.bands.get(b),data.all.bytes);
        }
        for(int sdk:data.targets.keySet()){
            footprintGroup(body,rows,"Target SDK "+(sdk==0?"?":sdk),data.targets.get(sdk),data.all.bytes);
        }
        prompt=new AlertDialog.Builder(this).setTitle(R.string.foot_title).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).show();
    }
    private void footprintGroup(LinearLayout body,List<App> rows,String title,ApkFootprint.Group group,long total){
        String amount=group.rows.size()==group.missing?"—":android.text.format.Formatter.formatFileSize(this,group.bytes);
        String share=total==0||group.bytes==0?"—":java.text.NumberFormat.getPercentInstance().format((double)group.bytes/total);
        String summary=getString(R.string.foot_count,group.rows.size(),amount,share,group.missing);
        Button b=Ui.button(body,title+"\n"+summary,v->{
            List<String> labels=new ArrayList<>();
            for(int index:group.rows){
                App a=rows.get(index);
                labels.add(a.label+" · "+metrics(a)[0]+"\n"+a.pkg);
            }
            SearchPicker.show(this,R.string.foot_title,labels,i->{
                App a=rows.get(group.rows.get(i));
                startActivity(new Intent(this,AppDiagnosticsActivity.class).putExtra("package",a.pkg));
            });
        });
        Desk.secondary(b);b.setSingleLine(false);b.setEnabled(!group.rows.isEmpty());
    }
    private void options(){
        LinearLayout inner=Desk.line(this,false);Desk.pad(inner,18,8);
        android.widget.ScrollView pane=new android.widget.ScrollView(this);pane.addView(inner);
        Spinner order=new Spinner(this),scope=new Spinner(this);
        order.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,getResources().getStringArray(R.array.pi_order)));
        scope.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,getResources().getStringArray(R.array.pi_filter)));
        order.setSelection(sort);scope.setSelection(condition);
        android.widget.CheckBox rev=new android.widget.CheckBox(this);
        rev.setText(R.string.pi_desc);rev.setChecked(reverse);
        inner.addView(order);inner.addView(rev);Ui.section(inner,getString(R.string.pi_state));inner.addView(scope);
        Ui.text(inner,getString(R.string.pi_hint),14);
        Button size=Ui.button(inner,getString(R.string.foot_title),v->{prompt.dismiss();footprint();});
        Desk.secondary(size);size.setEnabled(inventoryReady&&!busy());size.setTag("apps.footprint");
        Button compare=Ui.button(inner,getString(R.string.inventory_diff_title),v->{prompt.dismiss();inventory();});
        Desk.secondary(compare);compare.setTag("apps.inventory");
        Button pair=Ui.button(inner,getString(R.string.compare_installed),v->{prompt.dismiss();chooseApp(null);});
        Desk.secondary(pair);pair.setEnabled(inventoryReady&&!busy());
        Ui.text(inner,getString(R.string.power_hint),14);
        android.content.SharedPreferences prefs=getSharedPreferences("inventory_views",0);
        for(int slot=1;slot<=3;slot++){
            String key="view"+slot;
            String saved=prefs.getString(key,null);
            LinearLayout row=Desk.line(this,true);inner.addView(row);
            Button recall=Ui.button(row,getString(R.string.view_slot,slot),v->{
                if(saved==null)return;
                String[] parts=saved.split("/",5);
                if(parts.length!=5)return;
                sort=Integer.parseInt(parts[0]);condition=Integer.parseInt(parts[1]);reverse=Boolean.parseBoolean(parts[2]);
                filter.setSelection(Integer.parseInt(parts[3]));search.setText(parts[4]);
                prompt.dismiss();show();appList.setSelection(0);
            });
            recall.setEnabled(saved!=null);recall.setLayoutParams(Desk.flex());
            Desk.gap(row,6);
            Button store=Ui.button(row,getString(R.string.view_save),v->{
                prefs.edit().putString(key,order.getSelectedItemPosition()+"/"+scope.getSelectedItemPosition()+"/"+
                        rev.isChecked()+"/"+filter.getSelectedItemPosition()+"/"+search.getText()).apply();
                prompt.dismiss();options();
            });
            store.setLayoutParams(Desk.flex());Desk.secondary(store);
            if(saved!=null){
                String[] p=saved.split("/",5);
                if(p.length==5)Ui.text(inner,getResources().getStringArray(R.array.pi_order)[Integer.parseInt(p[0])]
                        +" · "+getResources().getStringArray(R.array.pi_filter)[Integer.parseInt(p[1])]+"  "+p[4],13);
            }
        }
        Desk.secondary(Ui.button(inner,getString(R.string.view_clear),v->{
            prefs.edit().clear().apply();prompt.dismiss();options();
        }));
        prompt=new AlertDialog.Builder(this).setTitle(R.string.pi_sort).setView(pane)
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.pi_reset,(d,w)->{sort=condition=0;reverse=false;filter.setSelection(0);search.setText("");show();})
                .setPositiveButton(android.R.string.ok,(d,w)->{
                    sort=order.getSelectedItemPosition();condition=scope.getSelectedItemPosition();reverse=rev.isChecked();
                    show();appList.setSelection(0);
                }).show();
    }
    private String extra(App app){
        if(sort==1||sort==2){
            long when=app.metric(sort);
            return getString(sort==1?R.string.pi_updated:R.string.pi_installed)+" · "+
                    (when<=0?"?":java.text.DateFormat.getDateTimeInstance(3,3).format(new java.util.Date(when)));
        }
        if(sort==4||sort==5||condition==6||condition==7)return getString(R.string.pi_declared,app.count,
                app.nGranted()<0?"?":String.valueOf(app.nGranted()));
        return "UID "+app.uid+" · SDK "+app.target+" · "+
                (app.bytes<0?"?":android.text.format.Formatter.formatShortFileSize(this,app.bytes))+
                (app.splits==0?"":" · +"+app.splits);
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
                    String raw=current.toString()+"\n"+extra(current);int split=raw.indexOf('\n');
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
        super.onResume(); Shell.listen(shellChanged);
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
        out.putInt("order",sort);out.putInt("condition",condition);out.putBoolean("reverse",reverse);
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
        inventoryReady=false;
        final int generation = ++loadGeneration;
        if (!busy()) status.setText(S.get(R.string.apps_23));
        final Context app = getApplicationContext();
        Runnable enumerate = () -> {
            if(generation!=loadGeneration||isFinishing()||isDestroyed())return;
            new Thread(() -> scanPackages(app,generation), "modify-app-list").start();
        };
        // Let the search and selection controls draw before competing for package resources.
        if(appList.isLaidOut())enumerate.run();else appList.post(enumerate);
    }

    private void scanPackages(Context app,int generation){
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        List<App> found = new ArrayList<>(); String error = null;
        try {
            PackageManager pm = app.getPackageManager();
            java.util.Map<Integer,Integer> owners=new java.util.HashMap<>();
            for (PackageInfo packageInfo : pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES|PackageManager.GET_PERMISSIONS)) {
                if(generation!=loadGeneration)return;
                ApplicationInfo info=packageInfo.applicationInfo;
                if(info==null||!AppOperations.installed(info)&&!AppOperations.system(info))continue;
                String label;
                try { CharSequence text=info.loadLabel(pm); label=text==null ? info.packageName : text.toString(); }
                catch (RuntimeException e) { label=info.packageName; }
                if (label.length() > 200) label = label.substring(0, 200) + "…";
                try{
                    App entry=new App(label,packageInfo);
                    found.add(entry);
                    if(entry.installed)owners.put(entry.uid,owners.getOrDefault(entry.uid,0)+1);
                }catch(IllegalArgumentException invalid){/* malformed identity is not a selectable target */}
            }
            for(App item:found)item.shared=owners.getOrDefault(item.uid,0)>1;
            found.sort(java.util.Comparator.comparing((App a)->a.label,String.CASE_INSENSITIVE_ORDER).thenComparing(a->a.pkg));
        } catch (RuntimeException e) { error=S.get(R.string.apps_24, e.getMessage()); }
        final String failure=error;
        Shell.ui(()-> {
            if (isDestroyed() || isFinishing() || generation!=loadGeneration) return;
            if (failure!=null) { if(!busy()) status.setText(failure); return; }
            Set<String> valid=new HashSet<>();for(App item:found)valid.add(item.pkg);
            selected.retainAll(valid);if(selected.isEmpty())reviewOnly=false;
            all.clear(); all.addAll(found); inventoryReady=true;show();
        });
    }
    private void show() {
        if (adapter==null || search==null || filter==null || (!inventoryReady && all.isEmpty())) return;
        String q=search.getText().toString().trim().toLowerCase(Locale.ROOT); int f=filter.getSelectedItemPosition();
        List<App> visible=new ArrayList<>();
        long now=System.currentTimeMillis();
        SmartQuery terms=q.isEmpty()?null:new SmartQuery(q,true,true);
        for (App app:all) {
            if(reviewOnly){if(selected.contains(app.pkg))visible.add(app);continue;}
            if (f==0 && (app.system || !app.installed) || f==1 && (!app.system || !app.installed)
                    || f==2 && (!app.installed || app.enabled) || f==3 && (!app.system || app.installed)) continue;
            if(!app.accepts(condition,now))continue;
            if(terms==null||terms.matches(app.lookup,app.bytes,app.target,app.uid,app.count))visible.add(app);
        }
        if(sort!=0||reverse)visible.sort((a,b)->{
            long x=a.metric(sort),y=b.metric(sort);
            if((x<0)!=(y<0))return x<0?1:-1;
            int cmp=sort==0?a.label.compareToIgnoreCase(b.label):Long.compare(y,x);
            if(cmp==0)cmp=a.pkg.compareTo(b.pkg);
            return reverse?-cmp:cmp;
        });
        if(refine!=null)refine.setText(sort==0&&condition==0&&!reverse?getString(R.string.pi_sort):
                getResources().getStringArray(R.array.pi_order)[sort]+((sort==0)!=reverse?" ↑":" ↓")+(condition==0?"":" •"));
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
        if(refine!=null)refine.setEnabled(!busy()&&!reviewOnly);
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
        AppOperations.Action[] actions=AppOperations.Action.values();String[] titles=new String[actions.length+1];
        for(int i=0;i<actions.length;i++)titles[i]=actions[i].title;
        titles[actions.length]=getString(R.string.pi_batch);
        prompt=new AlertDialog.Builder(this).setTitle(S.get(R.string.apps_44, targets.size()))
                .setItems(titles,(d,index)->{
                    if(index<actions.length){confirm(targets,actions[index]);return;}
                    ArrayList<String> packages=new ArrayList<>();
                    for(App app:targets)if(app.installed)packages.add(app.pkg);
                    if(packages.size()!=targets.size()||packages.size()>20){message(getString(R.string.pi_batch),getString(R.string.pi_limit));return;}
                    startActivity(new Intent(this,BatchAuditActivity.class).putStringArrayListExtra("packages",packages));
                }).show();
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
    public void measurePage(com.often591.modify.PageStats p){
        if(!inventoryReady||adapter==null)return;
        int hidden=selected.size(),system=0,disabled=0,missing=0;long size=0,max=-1;
        for(int i=0;i<adapter.getCount();i++){
            App app=adapter.getItem(i);if(app==null)continue;
            if(selected.contains(app.pkg))hidden--;
            if(app.system)system++;if(!app.enabled)disabled++;
            if(app.bytes<0)missing++;else{size+=app.bytes;max=Math.max(max,app.bytes);}
        }
        p.add(R.string.field_visible,adapter.getCount());p.add(R.string.field_outsidefilter,Math.max(0,hidden));
        p.add(R.string.field_system,system);p.add(R.string.field_disabled,disabled);
        p.sizes(size,missing,max);
    }
}
