package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Reference list of common preinstalled apps; every change still goes through Guard and the journal. */
public class PreinstalledActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final String[] EDITIONS = {S.get(R.string.pre_0), S.get(R.string.pre_1), S.get(R.string.pre_2)};
    private static final class Row {
        final PreinstalledList.App app; final boolean installed, disabled; final String protection;
        final String deviceLabel;
        Row(PreinstalledList.App app, boolean installed, boolean disabled, String protection,String deviceLabel) {
            this.deviceLabel=deviceLabel;
            this.app = app; this.installed = installed; this.disabled = disabled; this.protection = protection;
        }
        String state() {
            if (!installed) return protection==null?S.get(R.string.pre_installed_no):protection;
            return (disabled ? S.get(R.string.pre_3) : S.get(R.string.pre_4)) + (protection != null ? S.get(R.string.pre_5, protection) : "");
        }
        @Override public String toString() {
            return S.get(R.string.pre_6, "[", app.levelLabel(), app.name, app.pkg, app.editionLabel(), app.purpose, state())+deviceNote();
        }
        String deviceNote(){return deviceLabel.isEmpty()||deviceLabel.equals(app.name)?"":"\n"+S.get(R.string.pre_device_label,deviceLabel);}
    }

    private static final java.util.regex.Pattern UNSAFE_LABEL =
            java.util.regex.Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    private PreinstalledList list;
    private int brand, edition; private boolean onlyInstalled = true, busy; private volatile int generation;
    private TextView header, status; private ProgressBar progress;
    private final List<Button> brandButtons = new ArrayList<>();
    private Button editionButton, installedButton;
    private ArrayAdapter<Row> adapter; private ListView view;
    private final List<Row> rows = new ArrayList<>();
    private String keyword="";
    private int stateFilter;
    private Button search;
    private AlertDialog dialog;
    private final Runnable connection = () -> { if (!isFinishing() && !isDestroyed()) status.setText(statusText()); };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE); setTitle(S.get(R.string.pre_7));
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        ToolFinder.bar(this,box,R.string.pre_7);
        int pad = (int) (12 * getResources().getDisplayMetrics().density); box.setPadding(pad, pad, pad, pad);
        view=new ListView(this);
        view.setScrollbarFadingEnabled(false);
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(pad + in.left, pad + in.top, pad + in.right, pad + in.bottom);
            }
            return insets;
        });
        header = Ui.text(box, "", 13);
        if (saved != null) { brand = saved.getInt("brand", -1); edition = saved.getInt("edition"); onlyInstalled = saved.getBoolean("onlyInstalled", true); }
        else brand = -1;
        LinearLayout controls=new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);box.addView(controls);
        header.setText(R.string.pre_11);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(View.GONE); box.addView(progress);
        status = Ui.text(box, "", 13);
        if(saved!=null){keyword=saved.getString("keyword","");stateFilter=saved.getInt("stateFilter");}
        search=Ui.button(box,"",v->pickFilter());Desk.secondary(search);filterLabel();
        Desk.secondary(Ui.button(box,getString(R.string.pre_map),v->groups()));
        Button compare=Ui.button(box,getString(R.string.depth_brands),v->compareBrands());
        Desk.secondary(compare);compare.setEnabled(false);
        view.setItemsCanFocus(true);
        view.addHeaderView(box,null,false);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        view.setAdapter(adapter);
        view.setOnItemClickListener((parent, v, position, id) -> {
            Object item=parent.getItemAtPosition(position);
            if(!busy&&item instanceof Row)actions((Row)item);
        });
        setContentView(view);
        android.content.Context app=getApplicationContext();
        Shell.background(()->{
            PreinstalledList result;
            try {result=PreinstalledList.load(app);}
            catch(Exception e){
                Shell.ui(()->{if(!isDestroyed()&&!isFinishing())header.setText(S.get(R.string.pre_8,e.getMessage()));});
                return;
            }
            Shell.ui(()->{
                if(isDestroyed()||isFinishing())return;
                list=result;
                if (brand < 0 || brand >= list.brands.size()) {
                    int detected = list.detect(Build.MANUFACTURER, Build.BRAND);
                    brand = Math.max(0, detected);
                    if (detected < 0) onlyInstalled = false;
                }
                header.setText(S.get(R.string.pre_9, list.note, list.updated, Build.MANUFACTURER, Build.MODEL));
                LinearLayout brands = row(controls);
                for (int i = 0; i < list.brands.size(); i++) {
                    final int index = i;
                    brandButtons.add(button(brands, list.brands.get(i).id, () -> { brand = index; refresh(); }));
                }
                LinearLayout filters = row(controls);
                editionButton = button(filters, "", () -> { edition = (edition + 1) % EDITIONS.length; refresh(); });
                installedButton = button(filters, "", () -> { onlyInstalled = !onlyInstalled; refresh(); });
                button(filters, S.get(R.string.pre_10), this::openHistory);
                compare.setEnabled(true);
                if(active)refresh();
            });
        });
    }
    private boolean active;
    @Override protected void onResume() { super.onResume(); active=true; Shell.listen(connection); Shell.connect(); refresh(); }
    @Override protected void onPause() { active=false;Shell.unlisten(connection); super.onPause(); }
    @Override protected void onDestroy() { ++generation; if (dialog != null) { dialog.dismiss(); dialog = null; } super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("brand", brand); state.putInt("edition", edition); state.putBoolean("onlyInstalled", onlyInstalled);
        state.putString("keyword",keyword);state.putInt("stateFilter",stateFilter);
        super.onSaveInstanceState(state);
    }

    private static LinearLayout row(LinearLayout box) {
        LinearLayout row = new LinearLayout(box.getContext()); row.setOrientation(LinearLayout.HORIZONTAL); row.setBaselineAligned(false); box.addView(row); return row;
    }
    private Button button(LinearLayout row, String title, Runnable click) {
        Button b = Ui.control(this); b.setText(title); b.setAllCaps(false);
        b.setMinimumHeight(Ui.dp(this,48));b.setTextSize(14);
        Desk.secondary(b);Desk.pad(b,4,6);
        b.setOnClickListener(v -> { if (!busy) click.run(); });
        LinearLayout.LayoutParams params=Desk.flex();
        params.setMargins(Ui.dp(this,2),Ui.dp(this,2),Ui.dp(this,2),Ui.dp(this,2));
        row.addView(b,params); return b;
    }
    private String statusText() {
        String base = busy ? S.get(R.string.pre_11) : rows.isEmpty() ? (onlyInstalled ? S.get(R.string.pre_12) : S.get(R.string.pre_13))
                : S.get(R.string.pre_14, rows.size());
        return base + (Shell.ready() ? "" : S.get(R.string.pre_15));
    }

    private void filterLabel(){
        String name=getResources().getStringArray(R.array.pre_states)[stateFilter];
        search.setText(getString(R.string.pre_filter_title,name,keyword));
    }
    private void pickFilter(){
        android.widget.EditText input=new android.widget.EditText(this);
        input.setSingleLine(true);input.setHint(R.string.loaded_hint);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        input.setText(keyword);
        int[] value={stateFilter};
        show(new AlertDialog.Builder(this).setView(input)
                .setSingleChoiceItems(R.array.pre_states,stateFilter,(d,i)->value[0]=i)
                .setPositiveButton(android.R.string.ok,(d,i)->{
                    keyword=input.getText().toString().trim();stateFilter=value[0];filterLabel();refresh();
                }).setNeutralButton(R.string.loaded_reset,(d,i)->{keyword="";stateFilter=0;filterLabel();refresh();})
                .setNegativeButton(android.R.string.cancel,null));
    }
    private void refresh() {
        if (list == null || isFinishing() || isDestroyed()) return;
        for (int i = 0; i < brandButtons.size(); i++)
            brandButtons.get(i).setText((i == brand ? "● " : "") + list.brands.get(i).id);
        editionButton.setText(S.get(R.string.pre_16, EDITIONS[edition]));
        installedButton.setText(onlyInstalled ? S.get(R.string.pre_17) : S.get(R.string.pre_18));
        final PreinstalledList.Brand selected = list.brands.get(brand);
        final int choice=stateFilter;
        final SmartQuery query=keyword.isEmpty()?null:new SmartQuery(keyword,false,false);
        final int filter = edition; final boolean installedOnly = onlyInstalled; final int token = ++generation;
        busy = true;
        // Most local lookups finish before the first animation cycle.
        view.postDelayed(()->{
            if(token==generation&&busy&&!isDestroyed())progress.setVisibility(View.VISIBLE);
        },200);
        status.setText(statusText());
        Shell.background(() -> {
            List<Row> next = new ArrayList<>();
            PackageManager pm = getApplicationContext().getPackageManager();
            for (PreinstalledList.App app : selected.apps) {
                if(token!=generation)return;
                String label="";
                if (filter == 1 && "global".equals(app.edition)) continue;
                if (filter == 2 && "cn".equals(app.edition)) continue;
                boolean installed = false, disabled = false; String protection = null;
                try {
                    ApplicationInfo info = pm.getApplicationInfo(app.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    installed = (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
                    if(installed)try{
                        CharSequence name=info.loadLabel(pm);
                        if(name!=null)label=UNSAFE_LABEL.matcher(name.subSequence(0,Math.min(160,name.length())))
                                .replaceAll(" ").trim();
                    }catch(RuntimeException unavailable){/* retain the catalog name */}
                    int state = installed ? pm.getApplicationEnabledSetting(app.pkg) : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
                    disabled = !info.enabled || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                            || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
                    if (installed) protection = Guard.protectionReason(getApplicationContext(), app.pkg);
                } catch (PackageManager.NameNotFoundException absent) { /* not on this device */ }
                catch (RuntimeException e) { protection = S.get(R.string.pre_19, e.getClass().getSimpleName()); }
                if (installedOnly && !installed) continue;
                if(choice==1&&(!installed||disabled)||choice==2&&(!installed||!disabled)||choice==3&&protection==null)continue;
                if(query!=null&&!query.matches(app.pkg+" "+app.name+" "+label+" "+app.purpose+" "+app.levelLabel()+" "+app.editionLabel()))continue;
                next.add(new Row(app, installed, disabled, protection,label));
            }
            Shell.ui(() -> {
                if (isFinishing() || isDestroyed() || token != generation) return;
                busy = false; progress.setVisibility(View.GONE);
                rows.clear(); rows.addAll(next); adapter.notifyDataSetChanged(); status.setText(statusText());
            });
        });
    }

    private RecordDiff catalog(int index){
        RecordDiff out=new RecordDiff();
        for(PreinstalledList.App item:list.brands.get(index).apps)
            out.rows.merge(item.pkg,item.name+" · "+item.levelLabel()+" · "+item.editionLabel()+"\n"+item.purpose,(a,b)->a+"\n"+b);
        return out;
    }
    private void compareBrands(){
        int a=brand;
        List<String> options=new ArrayList<>();
        List<Integer> ids=new ArrayList<>();
        for(int i=0;i<list.brands.size();i++)if(i!=a){
            ids.add(i);options.add(list.brands.get(i).name+" · "+list.brands.get(i).apps.size());
        }
        SearchPicker.show(this,R.string.depth_brands,options,choice->{
            int b=ids.get(choice);
            RecordDiff left=catalog(a),right=catalog(b);
            List<String> rows=left.compare(right,true);
            String[] keys={"+ ","− ","Δ ","= "};
            String[] labels={"B − A","A − B",getString(R.string.depth_changes),getString(R.string.depth_same)};
            List<List<String>> groups=new ArrayList<>();
            for(int i=0;i<keys.length;i++){
                List<String> items=new ArrayList<>();
                for(String text:rows)if(text.startsWith(keys[i]))items.add(text);
                groups.add(items);labels[i]+=" · "+items.size();
            }
            android.widget.ListView table=new android.widget.ListView(this);
            TextView note=new TextView(this);Desk.pad(note,16,8);
            note.setText(android.text.TextUtils.concat(getString(R.string.depth_brand_note),"\nA  ",list.brands.get(a).name,"\nB  ",list.brands.get(b).name,
                "\nA ∩ B   "+(groups.get(2).size()+groups.get(3).size())+" / "+rows.size()+
                (rows.isEmpty()?"":String.format(java.util.Locale.ROOT,"   %.1f%%",100d*(groups.get(2).size()+groups.get(3).size())/rows.size()))));
            table.addHeaderView(note,null,false);
            table.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
            table.setOnItemClickListener((p,v,pos,id)->{
                int n=pos-table.getHeaderViewsCount();if(n<0||n>=groups.size())return;
                List<String> group=groups.get(n);
                SearchPicker.show(this,R.string.depth_brands,group,i->new AlertDialog.Builder(this)
                    .setTitle(R.string.depth_brands).setMessage(group.get(i)).setPositiveButton(android.R.string.ok,null).show());
            });
            new AlertDialog.Builder(this).setTitle(R.string.depth_brands).setView(table).setPositiveButton(android.R.string.ok,null).show();
        });
    }
    private void groups(){
        if(!busy&&rows.isEmpty()&&list!=null){
            new AlertDialog.Builder(this).setMessage(status.getText()).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.loaded_reset,(d,w)->{
                    keyword="";stateFilter=0;onlyInstalled=false;edition=0;filterLabel();refresh();
                }).show();
            return;
        }
        if(busy||rows.isEmpty()){
            new AlertDialog.Builder(this).setMessage(status.getText()).setPositiveButton(android.R.string.ok,null).show();return;
        }
        List<Row> snapshot=new ArrayList<>(rows);
        new AlertDialog.Builder(this).setTitle(R.string.pre_map).setItems(R.array.pre_groups,(d,mode)->{
            java.util.Map<String,List<Row>> map=new java.util.TreeMap<>();
            for(Row row:snapshot){
                String group=mode==0?row.app.levelLabel():mode==1?row.app.editionLabel():row.state();
                map.computeIfAbsent(group,key->new ArrayList<>()).add(row);
            }
            List<String> keys=new ArrayList<>(map.keySet()),labels=new ArrayList<>();
            keys.sort((a,b)->Integer.compare(map.get(b).size(),map.get(a).size()));
            for(String key:keys)labels.add(key+" · "+map.get(key).size()+" / "+snapshot.size());
            SearchPicker.show(this,R.string.pre_map,labels,index->{
                List<String> data=new ArrayList<>();
                for(Row r:map.get(keys.get(index)))data.add(r.app.levelLabel()+" · "+r.app.editionLabel()+"\n"+r.app.name+" · "+r.app.pkg+r.deviceNote()+"\n"+r.app.purpose+"\n"+r.state());
                SearchPicker.show(this,R.string.pre_map,data,i->new AlertDialog.Builder(this)
                    .setTitle(keys.get(index)).setMessage(data.get(i)+"\n\n"+getString(R.string.pre_note))
                    .setPositiveButton(android.R.string.ok,null).show());
            });
        }).show();
    }
    private void actions(Row row) {
        if (row == null) return;
        PreinstalledList.App app = row.app;
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(app.name)
                .setMessage(S.get(R.string.pre_20, app.pkg, app.editionLabel(), app.levelLabel(), app.purpose, row.state())+row.deviceNote())
                .setNegativeButton(S.get(R.string.pre_21), null);
        if(row.installed)builder.setNeutralButton(R.string.appdiag_title,(d,w)->
                startActivity(new Intent(this,AppDiagnosticsActivity.class).putExtra("package",app.pkg)));
        if (row.installed && !row.disabled && row.protection == null && Shell.ready())
            builder.setPositiveButton(S.get(R.string.pre_22), (d, w) -> confirm(row));
        else if (row.installed && row.disabled) builder.setPositiveButton(S.get(R.string.pre_23), (d, w) -> openHistory());
        show(builder);
    }

    private void confirm(Row row) {
        PreinstalledList.App app = row.app;
        if (app.safe()) { disable(app); return; }
        show(new AlertDialog.Builder(this).setTitle(S.get(R.string.pre_24))
                .setMessage(S.get(R.string.pre_25, app.name, app.pkg, app.purpose))
                .setPositiveButton(S.get(R.string.pre_26), (d, w) -> disable(app)).setNegativeButton(S.get(R.string.pre_27), null));
    }

    private void disable(PreinstalledList.App app) {
        busy = true; progress.setVisibility(View.VISIBLE); status.setText(S.get(R.string.pre_28, app.name));
        ChangeLog.apply(getApplicationContext(), S.get(R.string.pre_29, app.name, app.pkg), app.pkg,
                () -> AppOperations.plan(getApplicationContext(), app.pkg, AppOperations.Action.DISABLE), result -> {
                    if (isFinishing() || isDestroyed()) return;
                    busy = false; progress.setVisibility(View.GONE);
                    show(new AlertDialog.Builder(this).setTitle(result.ok ? S.get(R.string.pre_3) : S.get(R.string.pre_30))
                            .setMessage(result.output + (result.ok ? S.get(R.string.pre_31) : ""))
                            .setPositiveButton(S.get(R.string.pre_32), null));
                    refresh();
                });
    }

    private void openHistory() {
        try { startActivity(new Intent(this, ModuleActivity.class).putExtra("module", Module.HISTORY.name())); }
        catch (RuntimeException e) { show(new AlertDialog.Builder(this).setMessage(S.get(R.string.pre_33, e.getMessage())).setPositiveButton(S.get(R.string.pre_32), null)); }
    }

    private void show(AlertDialog.Builder builder) {
        if (isDestroyed() || isFinishing()) return;
        if (dialog != null) dialog.dismiss();
        AlertDialog next = builder.create(); dialog = next;
        next.setOnDismissListener(d -> { if (dialog == d) dialog = null; }); next.show();
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(rows.isEmpty())return;
        int installed=0,disabled=0,protectedRows=0;
        for(Row r:rows){
            if(!r.installed)continue;
            installed++;if(r.disabled)disabled++;if(r.protection!=null)protectedRows++;
        }
        p.add(R.string.field_total,rows.size());p.add(R.string.field_installed,installed);
        p.add(R.string.field_disabled,disabled);p.add(R.string.field_protected,protectedRows);
    }
}
