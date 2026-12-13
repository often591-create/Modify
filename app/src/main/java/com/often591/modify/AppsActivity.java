package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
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
    private static final int EXPORT_FILE = 30;
    private static final class App {
        final String label, pkg;
        final boolean system, enabled, installed;
        App(String label, ApplicationInfo info) {
            this.label = label; pkg = info.packageName; system = AppOperations.system(info);
            enabled = info.enabled; installed = AppOperations.installed(info);
        }
        @Override public String toString() {
            return label + (!installed ? "（已为主用户移除）" : !enabled ? "（已停用）" : "") + "\n" + pkg;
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
        private static String clipped(String text) { return text.length() <= 1500 ? text : text.substring(0, 1500) + "\n[输出已截断]"; }
        void update() { if (observer != null) observer.run(); }
        void next() {
            if (stop || index >= apps.size() || !Shell.ready()) {
                if (index < apps.size()) results.append("\n其余 ").append(apps.size()-index).append(" 项未执行：")
                        .append(stop ? "已停止后续操作" : "Shizuku 连接已失效").append('\n');
                running = false; update(); return;
            }
            App app = apps.get(index); update();
            ChangeLog.apply(context, action.title + " " + app.label, app.pkg, () -> {
                ApplicationInfo current = context.getPackageManager().getApplicationInfo(app.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                if (AppOperations.system(current) != app.system || AppOperations.installed(current) != app.installed)
                    throw new IllegalStateException("应用类型或安装状态已变化，请刷新后重试");
                return AppOperations.plan(context, app.pkg, action);
            }, result -> {
                results.append(result.ok ? "✓ " : "未确认完成：").append(app.label).append("（").append(app.pkg).append("）\n")
                        .append(result.output.isEmpty() ? (result.ok ? "已完成" : "系统没有返回结果") : clipped(result.output)).append("\n\n");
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
    private boolean selecting;
    private int loadGeneration;
    private BatchJob job;
    private AppExporter.Snapshot pendingExport;
    private ExportJob export;
    private final Runnable shellChanged = () -> { Shell.connect(); updateIdleStatus(); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("应用管理");
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof Retained) { job = ((Retained) retained).job; export = ((Retained) retained).export; }
        if (saved != null) {
            selecting = saved.getBoolean("selecting");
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
        search = new EditText(this); search.setHint("搜索名称或包名"); search.setSingleLine();
        filter = new Spinner(this);
        filter.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"自己装的", "系统自带", "已停用", "已移除的系统应用", "全部"}));
        status = new TextView(this); status.setPadding(0, 10, 0, 10);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE); progress.setMax(1000);
        LinearLayout toolbar = new LinearLayout(this); toolbar.setOrientation(LinearLayout.HORIZONTAL);
        selectMode = new Button(this); selectMode.setAllCaps(false); selectMode.setOnClickListener(v -> toggleSelection());
        selectVisible = new Button(this); selectVisible.setText("全选当前"); selectVisible.setOnClickListener(v -> {
            if (busy()) return;
            for (int i=0;i<adapter.getCount();i++) { App a=adapter.getItem(i); if(a!=null) selected.add(a.pkg); }
            syncChecks(); updateControls();
        });
        batchAction = new Button(this); batchAction.setText("批量操作"); batchAction.setOnClickListener(v -> batchActions());
        toolbar.addView(selectMode, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(selectVisible, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(batchAction, new LinearLayout.LayoutParams(0, -2, 1));
        stopButton = new Button(this); stopButton.setText("停止后续操作"); stopButton.setVisibility(View.GONE);
        stopButton.setOnClickListener(v -> {
            if (export != null) { export.cancelled.set(true); status.setText("正在取消导出…"); }
            else if (job != null && job.running) { job.stop=true; status.setText("当前操作结束后停止；不会重复执行。"); }
        });
        appList = new ListView(this);
        adapter = new ArrayAdapter<>(this, selecting ? android.R.layout.simple_list_item_multiple_choice : android.R.layout.simple_list_item_1, new ArrayList<>());
        appList.setAdapter(adapter); appList.setChoiceMode(selecting ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_NONE);
        appList.setOnItemClickListener((p,v,pos,id) -> {
            App app = adapter.getItem(pos); if (app == null) return;
            if (busy()) { syncChecks(); return; }
            if (selecting) {
                if (appList.isItemChecked(pos)) selected.add(app.pkg); else selected.remove(app.pkg);
                updateControls();
            } else actions(app);
        });
        box.addView(search); box.addView(filter); box.addView(status); box.addView(progress); box.addView(toolbar);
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
        out.putBoolean("selecting",selecting); out.putStringArrayList("selected",new ArrayList<>(selected));
        if (pendingExport != null) {
            out.putString("export_pkg",pendingExport.pkg); out.putLong("export_version",pendingExport.version);
            out.putStringArray("export_paths",pendingExport.paths); out.putLongArray("export_sizes",pendingExport.lengths);
            out.putLong("export_total",pendingExport.total);
        }
    }
    @Override protected void onDestroy() {
        loadGeneration++;
        // Leaving the page stops the export; a rotation or other configuration change keeps it running.
        if (export != null && !isChangingConfigurations()) { export.cancelled.set(true); export.observer=null; }
        super.onDestroy();
    }
    private boolean busy() { return export != null || job != null && job.running; }

    private void load() {
        final int generation = ++loadGeneration;
        if (!busy()) status.setText("正在读取应用列表…");
        final Context app = getApplicationContext();
        new Thread(() -> {
            List<App> found = new ArrayList<>(); String error = null;
            try {
                PackageManager pm = app.getPackageManager();
                for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                    if (!AppOperations.installed(info) && !AppOperations.system(info)) continue;
                    String label;
                    try { CharSequence text=info.loadLabel(pm); label=text==null ? info.packageName : text.toString(); }
                    catch (RuntimeException e) { label=info.packageName; }
                    if (label.length() > 200) label = label.substring(0, 200) + "…";
                    found.add(new App(label, info));
                }
                found.sort((a,b)->a.label.compareToIgnoreCase(b.label));
            } catch (RuntimeException e) { error="读取应用失败："+e.getMessage(); }
            final String failure=error;
            Shell.ui(()-> {
                if (isDestroyed() || isFinishing() || generation!=loadGeneration) return;
                if (failure!=null) { if(!busy()) status.setText(failure); return; }
                all.clear(); all.addAll(found); show(); updateIdleStatus();
            });
        }, "modify-app-list").start();
    }
    private void show() {
        if (adapter==null || search==null || filter==null) return;
        String q=search.getText().toString().toLowerCase(Locale.ROOT); int f=filter.getSelectedItemPosition();
        List<App> visible=new ArrayList<>();
        for (App app:all) {
            if (f==0 && (app.system || !app.installed) || f==1 && (!app.system || !app.installed)
                    || f==2 && (!app.installed || app.enabled) || f==3 && (!app.system || app.installed)) continue;
            if (!q.isEmpty() && !app.label.toLowerCase(Locale.ROOT).contains(q) && !app.pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
            visible.add(app);
        }
        adapter.clear(); adapter.addAll(visible); syncChecks(); updateControls();
    }
    private void syncChecks() {
        appList.clearChoices();
        if (selecting) for (int i=0;i<adapter.getCount();i++) { App app=adapter.getItem(i); if(app!=null) appList.setItemChecked(i,selected.contains(app.pkg)); }
    }
    private void toggleSelection() {
        if (busy()) return;
        selecting=!selecting; selected.clear();
        adapter=new ArrayAdapter<>(this,selecting ? android.R.layout.simple_list_item_multiple_choice : android.R.layout.simple_list_item_1,new ArrayList<>());
        appList.setAdapter(adapter); appList.setChoiceMode(selecting ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_NONE); show();
    }
    private void updateControls() {
        if (selectMode==null) return;
        selectMode.setText(selecting ? "退出选择" : "批量选择"); selectMode.setEnabled(!busy());
        selectVisible.setVisibility(selecting ? View.VISIBLE : View.GONE); selectVisible.setEnabled(!busy());
        batchAction.setVisibility(selecting ? View.VISIBLE : View.GONE);
        batchAction.setText("操作("+selected.size()+")"); batchAction.setEnabled(!busy() && !selected.isEmpty());
        appList.setEnabled(!busy());
    }
    private void updateIdleStatus() {
        if(status==null || isDestroyed() || isFinishing() || busy())return;
        status.setText("共 "+all.size()+" 项；当前显示 "+(adapter==null?0:adapter.getCount())+" 项。"
                + (!Shell.ready() ? "\nShizuku 未就绪；仍可查看、导出 APK 和打开系统设置。" : ""));
    }
    private void actions(App app) {
        if (busy()) return;
        String[] items=app.installed ? new String[]{app.enabled?"停用":"启用","卸载／移除","强制停止","限制后台","解除后台限制","权限授予／收回","导出 APK","清理缓存","系统应用详情"}
                : new String[]{"装回系统应用","系统应用详情"};
        new AlertDialog.Builder(this).setTitle(app.label).setItems(items,(d,index)-> {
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
                default:details(app);
            }
        }).show();
    }
    private static List<App> single(App app) { List<App> items=new ArrayList<>();items.add(app);return items; }
    private void details(App app) {
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+app.pkg)));}
        catch(RuntimeException e){message("无法打开系统设置",e.getMessage());}
    }
    private void batchActions() {
        if(busy())return;
        List<App> targets=new ArrayList<>();for(App app:all)if(selected.contains(app.pkg))targets.add(app);
        if(targets.isEmpty()){message("未选择应用","请先选择应用。");return;}
        AppOperations.Action[] actions=AppOperations.Action.values();String[] titles=new String[actions.length];
        for(int i=0;i<actions.length;i++)titles[i]=actions[i].title;
        new AlertDialog.Builder(this).setTitle("批量操作 "+targets.size()+" 个应用")
                .setItems(titles,(d,index)->confirm(targets,actions[index])).show();
    }
    private void confirm(List<App> targets,AppOperations.Action action) {
        if(busy())return;
        if(!Shell.ready()){message("Shizuku 未就绪","请在首页完成授权并等待连接，再执行应用修改。");return;}
        StringBuilder text=new StringBuilder();boolean userUninstall=false;
        for(int i=0;i<targets.size();i++) {
            App app=targets.get(i);if(i<15)text.append(app.label).append("\n").append(app.pkg).append('\n');
            if(!app.system)userUninstall=true;
        }
        if(targets.size()>15)text.append("另有 ").append(targets.size()-15).append(" 项\n");
        text.append("\n只作用于主用户；关键组件会被保护。遇到失败或不确定结果会停止后续操作。");
        if(action==AppOperations.Action.UNINSTALL)text.append("\n系统应用仅为主用户移除并保留数据，可装回；自装应用的卸载及数据无法自动还原。");
        else if(action==AppOperations.Action.FORCE_STOP)text.append("\n应用的运行状态无法自动还原。");
        else if(action==AppOperations.Action.CACHE)text.append("\n仅清理缓存，缓存内容无法还原。不支持缓存专用指令的系统会拒绝操作。");
        else if(action==AppOperations.Action.RESTORE)text.append("\n仅支持装回仍保留在系统中的预装应用。");
        final boolean again=action==AppOperations.Action.UNINSTALL && userUninstall;
        new AlertDialog.Builder(this).setTitle(action.title+" "+targets.size()+" 项？").setMessage(text)
                .setNegativeButton("取消",null).setPositiveButton(again?"继续":"确认",(d,w)-> {
                    if(again)new AlertDialog.Builder(this).setTitle("再次确认卸载自装应用")
                            .setMessage("列表中包含自装应用。卸载可能永久删除应用数据，不能从改动记录自动还原。是否确认卸载这 "+targets.size()+" 项？")
                            .setNegativeButton("取消",null).setPositiveButton("确认卸载",(dd,ww)->startJob(targets,action)).show();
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
        stopButton.setVisibility(job.running?View.VISIBLE:View.GONE);stopButton.setText("停止后续操作");
        status.setText(job.running?"正在"+job.action.title+"："+(job.index+1)+" / "+job.apps.size()
                :"已完成 "+job.success+" / "+job.apps.size()+" 项；详细结果已记录。");
        updateControls();
        if(!job.running && !job.shown){job.shown=true;selected.clear();message("应用操作结果",job.results.toString());load();}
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
        if(task.stage==ExportJob.INSPECT){status.setText("正在检查 APK 和分包…");updateControls();return;}
        if(task.stage==ExportJob.PICK){
            export=null;updateControls();
            if(task.snapshot==null){message("不能导出 APK",task.failure);updateIdleStatus();return;}
            AppExporter.Snapshot ready=task.snapshot;pendingExport=ready;
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(ready.split()?"application/zip":"application/vnd.android.package-archive")
                    .putExtra(Intent.EXTRA_TITLE,ready.filename());
            try{startActivityForResult(intent,EXPORT_FILE);}
            catch(RuntimeException e){pendingExport=null;message("没有可用的文件选择器",e.getMessage());}
            updateIdleStatus();return;
        }
        if(task.stage==ExportJob.WRITE){
            progress.setVisibility(View.VISIBLE);progress.setIndeterminate(false);
            progress.setProgress(task.total<=0?0:(int)Math.min(1000,1000d*task.copied/task.total));
            stopButton.setText("取消导出");stopButton.setVisibility(View.VISIBLE);
            status.setText(task.part.isEmpty()?"正在导出…":"正在导出 "+task.part+" · "+(task.copied/1048576)+" / "+(task.total/1048576)+" MB");
            updateControls();return;
        }
        export=null;
        progress.setVisibility(View.GONE);stopButton.setVisibility(View.GONE);updateControls();
        AppExporter.Snapshot snapshot=task.snapshot;
        message(task.failure==null?"APK 导出完成":"导出未完成",task.failure==null?
                snapshot.filename()+"\n"+(snapshot.split()?"已包含 base APK 和全部已安装分包，可由 Modify 读取安装。":"已保存完整 APK。")
                :task.failure+"\n保存位置可能保留未完成文件，请不要安装该文件。");
        updateIdleStatus();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=EXPORT_FILE)return;
        AppExporter.Snapshot snapshot=pendingExport;pendingExport=null;
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(snapshot==null){message("导出未开始","导出信息已失效，请重新选择应用。");return;}
        if(busy()){message("导出未开始","另一项操作仍在进行，请完成后重新导出。");return;}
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
        final String raw=text==null?"没有更多错误信息":text;
        final String safe=raw.length()<=32000?raw:raw.substring(0,32000)+"\n[结果较长，已截断显示与复制；请在改动记录查看各项结果]";
        new AlertDialog.Builder(this).setTitle(title).setMessage(safe).setPositiveButton("好",null)
                .setNeutralButton("复制结果",(d,w)->{
                    ClipboardManager clipboard=getSystemService(ClipboardManager.class);
                    if(clipboard!=null)clipboard.setPrimaryClip(ClipData.newPlainText("Modify 应用操作",safe));
                }).show();
    }
}
