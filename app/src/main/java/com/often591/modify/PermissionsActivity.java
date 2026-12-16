package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import static com.often591.modify.Desk.*;
import android.widget.EditText;
import android.widget.CheckBox;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Declared permission inventory plus reversible primary-user runtime grants. */
public final class PermissionsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final class Entry {
        final String name, label, detail, reason;
        final boolean granted,known;
        Entry(String name, String label, String detail, boolean granted, String reason,boolean known) {
            this.name = name; this.label = label; this.detail = detail;
            this.granted = granted; this.reason = reason;this.known=known;
        }
    }
    private String pkg;
    private LinearLayout list;
    private TextView status,heading;
    private boolean busy, previouslyReady;
    private int generation, limit = 10;
    private EditText search;
    private CheckBox grantedOnly, editableOnly;
    private Button ops;
    private List<Entry> rows = new ArrayList<>();
    private AccessPolicy.Row owner;
    private String locked;
    private Object session;
    private boolean resumed;
    private AlertDialog dialog;
    private void show(AlertDialog.Builder builder) {
        if (!resumed || isDestroyed() || isFinishing()) return;
        if (dialog != null) dialog.dismiss();
        dialog = builder.show();
    }
    private void notice(int title,String message){
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton(R.string.perm_47,null));
    }
    private final Runnable shellChanged = () -> {
        Shell.connect();
        if (isDestroyed() || isFinishing()) return;
        boolean now = Shell.ready();
        if (now != previouslyReady || now && session!=null && session!=Shell.connectionIdentity()) { previouslyReady = now; if (!busy) load(); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        pkg = getIntent().getStringExtra("package");
        if (pkg == null) pkg = getPackageName();
        if (!Guard.validPackage(pkg)) { finish(); return; }
        setTitle(S.get(R.string.perm_0));
        LinearLayout box = Ui.page(this);
        android.widget.ScrollView viewport=searchViewport(box);
        box.setPadding(dp(this,16),dp(this,6),dp(this,16),dp(this,20));
        top(this,box,getString(R.string.perm_0),v->notice(R.string.pa_levels,getString(R.string.pa_intro)+"\n\n"+getString(R.string.cap_13)));
        LinearLayout card=panel(box);
        heading=label(this,"",17,ink(this),true);heading.setMaxLines(2);card.addView(heading);
        TextView name=label(this,pkg,13,Ui.muted(this),false);name.setTextIsSelectable(true);card.addView(name);
        status = Ui.text(card, S.get(R.string.perm_2), 14);
        LinearLayout actions=line(this,true);card.addView(actions);
        Button links=Ui.button(actions,getString(R.string.pa_special),v->AccessLinks.show(this,pkg));links.setLayoutParams(flex());
        action(actions,R.drawable.desk_history,getString(R.string.pa_history),v->
                startActivity(new Intent(this,ModuleActivity.class).putExtra("module",Module.HISTORY.name())));
        ops=Ui.button(card,getString(R.string.pa_ops),v->inspect());ops.setTag("perm.ops");secondary(ops);ops.setEnabled(false);
        gap(box,12);
        search=new EditText(this);search.setTag("perm.search");search.setHint(R.string.pa_find);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        LinearLayout field=searchBox(box,search);searchDone(search,viewport);
        action(field,R.drawable.desk_clear,getString(R.string.desk_clear),v->search.setText(""));
        LinearLayout filters=line(this,true);box.addView(filters);
        grantedOnly=toggle(filters,R.string.pa_granted);editableOnly=toggle(filters,R.string.pa_editable);
        list=line(this,false);box.addView(list,lp(-1,-2));
        grantedOnly.setTag("perm.granted");editableOnly.setTag("perm.editable");
        if(saved!=null){
            search.setText(saved.getString("query",""));
            grantedOnly.setChecked(saved.getBoolean("granted"));editableOnly.setChecked(saved.getBoolean("editable"));
            limit=saved.getInt("limit",10);
        }
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){limit=10;render();}
        });
        secondary(Ui.button(box,getString(R.string.perm_4),v->{if(!busy)load();}));
        secondary(Ui.button(box,getString(R.string.perm_3),v->AccessLinks.details(this,pkg)));
    }
    @Override protected void onSaveInstanceState(Bundle state){
        if(search!=null){
            state.putString("query",search.getText().toString());state.putInt("limit",limit);
            state.putBoolean("granted",grantedOnly.isChecked());state.putBoolean("editable",editableOnly.isChecked());
        }
        super.onSaveInstanceState(state);
    }
    private CheckBox toggle(LinearLayout parent,int title){
        CheckBox b=new CheckBox(this);b.setText(title);b.setTextColor(ink(this));b.setMinHeight(dp(this,48));
        b.setOnCheckedChangeListener((v,value)->{limit=10;render();});parent.addView(b,flex());return b;
    }
    @Override protected void onResume() {
        super.onResume(); resumed=true;Shell.listen(shellChanged); Shell.connect();
        previouslyReady = Shell.ready(); if (!busy) load();
    }
    @Override protected void onPause() { resumed=false;Shell.unlisten(shellChanged); super.onPause(); }
    @Override protected void onDestroy() { generation++;if(dialog!=null)dialog.dismiss();super.onDestroy(); }

    private void load() {
        final int token = ++generation;
        status.setText(S.get(R.string.perm_6));
        ops.setText(R.string.pa_ops);ops.setEnabled(false);owner=null;session=null;rows=new ArrayList<>();list.removeAllViews();
        final android.content.Context app = getApplicationContext();
        String[] names=getResources().getStringArray(R.array.pa_names);
        Shell.background(() -> {
            List<Entry> entries = new ArrayList<>();
            String message, gate=null;
            AccessPolicy.Row observed=null;
            Object connection=Shell.connectionIdentity();
            try {
                PackageManager pm = app.getPackageManager();
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                observed=AccessStore.describe(pm,info,true,true);
                if(observed==null)throw new PackageManager.NameNotFoundException(pkg);
                String protection=PermissionControl.reason(app,observed);
                if(protection!=null&&(pkg.equals(getPackageName())||pkg.equals("moe.shizuku.privileged.api")))
                    protection=getString(R.string.pa_core);
                gate=protection;
                boolean ready=connection!=null&&ChangeLog.primaryUser();
                Shell.Result dump = ready ? Shell.runNow("dumpsys", "package", pkg)
                        : new Shell.Result(false, S.get(R.string.perm_7));
                if (info.requestedPermissions != null) for (int i = 0; i < info.requestedPermissions.length; i++) {
                    String name = info.requestedPermissions[i];
                    if(name==null)continue;
                    boolean known=info.requestedPermissionsFlags != null && i < info.requestedPermissionsFlags.length;
                    boolean granted = known
                            && (info.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                    String label = name, detail = "", reason = null;
                    try {
                        PermissionInfo permission = pm.getPermissionInfo(name, 0);
                        CharSequence title = permission.loadLabel(pm), description = permission.loadDescription(pm);
                        if (title != null) label = title.toString();
                        if (description != null) detail = description.toString();
                        int type = permission.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
                        if (!known) reason=getString(R.string.pa_unknown);
                        else if (type != PermissionInfo.PROTECTION_DANGEROUS)
                            reason = type == PermissionInfo.PROTECTION_NORMAL ? S.get(R.string.perm_8)
                                    : S.get(R.string.perm_9);
                        else if (info.applicationInfo == null || info.applicationInfo.targetSdkVersion < 23)
                            reason = S.get(R.string.perm_10);
                        else if (protection != null) reason = protection;
                        else if (!ChangeLog.primaryUser()) reason = S.get(R.string.perm_11);
                        else if (!ready || !dump.ok) reason = S.get(R.string.perm_12);
                        else {
                            AppPermissionPolicy.State state = AppPermissionPolicy.parse(dump.output, pkg, name);
                            if (state.granted != granted) reason = S.get(R.string.perm_13);
                            else reason = state.blockedReason();
                        }
                    } catch (PackageManager.NameNotFoundException e) { reason = S.get(R.string.perm_14); }
                    catch (RuntimeException e) { reason = e.getMessage() == null ? S.get(R.string.perm_15) : e.getMessage(); }
                    int at=AccessPolicy.index(name);
                    if(at>=0)label=names[at];
                    entries.add(new Entry(name,AccessPolicy.cleanLabel(label),AccessPolicy.cleanDescription(detail),granted,reason,known));
                }
                entries.sort((a,b) -> {
                    int c = Boolean.compare(a.reason != null, b.reason != null);
                    return c != 0 ? c : a.name.compareTo(b.name);
                });
                message = entries.isEmpty() ? S.get(R.string.perm_16) : S.get(R.string.perm_17, entries.size());
                if (connection==null) message += S.get(R.string.perm_18);
                else if (!ready) message += " "+getString(R.string.perm_11);
                if(protection!=null)message += "\n"+protection;
            } catch (Exception e) { entries.clear();observed=null;message = S.get(R.string.perm_19, e.getMessage()); }
            final String done = message, blocked=gate;
            final AccessPolicy.Row scanned=observed;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                if(connection!=Shell.connectionIdentity()&&resumed){load();return;}
                owner=scanned;session=connection;rows=entries;locked=blocked;
                heading.setText(owner==null?pkg:owner.label);
                heading.setVisibility(owner==null||owner.label.equals(pkg)?android.view.View.GONE:android.view.View.VISIBLE);
                status.setText(done);ops.setEnabled(owner!=null&&connection!=null&&ChangeLog.primaryUser());render();
            });
        });
    }
    private void render(){
        list.removeAllViews();if(owner==null)return;
        String query=ToolSearch.key(search.getText().toString());
        int count=0;
        for(Entry entry:rows){
            if(grantedOnly.isChecked()&&!entry.granted || editableOnly.isChecked()&&entry.reason!=null)continue;
            if(!query.isEmpty()&&!ToolSearch.key(entry.label+" "+entry.name).contains(query))continue;
            if(++count>limit)break;
            LinearLayout card=panel(list);gap(list,10);
            card.addView(label(this,entry.label,16,ink(this),true));
            gap(card,4);
            card.addView(label(this,getString(!entry.known?R.string.pa_unknown:entry.granted?R.string.perm_20:R.string.perm_21),14,blue(this),true));
            TextView id=label(this,entry.name,12,Ui.muted(this),false);id.setTextIsSelectable(true);card.addView(id);
            if(!entry.detail.isEmpty())Ui.text(card,entry.detail,13);
            if(entry.reason!=null){
                if(!entry.reason.equals(locked))Ui.text(card,entry.reason,13);
            }else Ui.button(card,getString(entry.granted?R.string.perm_22:R.string.perm_23),v->confirm(entry));
        }
        if(count==0)Ui.text(list,getString(R.string.pa_empty),15);
        if(count>limit)secondary(Ui.button(list,getString(R.string.pa_more),v->{limit+=10;render();}));
    }
    private void confirm(Entry entry) {
        if(busy||owner==null||!rows.contains(entry))return;
        final AccessPolicy.Row observed=owner;
        final Object bound=session;
        if(bound==null || bound!=Shell.connectionIdentity()){notice(R.string.perm_46,getString(R.string.perm_24));load();return;}
        show(new AlertDialog.Builder(this).setTitle(entry.granted?R.string.perm_25:R.string.perm_26)
                .setMessage(pkg+"\n"+entry.label+"\n"+entry.name+"\n\n"+getString(entry.granted?R.string.perm_27:R.string.perm_28))
                .setNegativeButton(R.string.perm_29,null)
                .setPositiveButton(R.string.perm_30,(d,w)->{
                    if(busy||!resumed)return;
                    if(owner!=observed||session!=bound){notice(R.string.perm_46,getString(R.string.pa_session));return;}
                    busy=true;ops.setEnabled(false);
                    status.setText(getString(R.string.perm_31,getString(entry.granted?R.string.perm_32:R.string.perm_33)));
                    PermissionControl.change(this,observed,entry.name,entry.granted,false,bound,this::done);
                }));
    }
    private void done(Shell.Result result){
        busy=false;
        if(isDestroyed()||isFinishing()||!resumed)return;
        notice(result.ok?R.string.perm_45:R.string.perm_46,result.output);load();
    }
    private static final String[] MODES={"CAMERA","RECORD_AUDIO","COARSE_LOCATION","FINE_LOCATION","READ_CONTACTS",
            "READ_CALENDAR","READ_SMS","READ_PHONE_STATE","POST_NOTIFICATION","SYSTEM_ALERT_WINDOW","GET_USAGE_STATS",
            "WRITE_SETTINGS","MANAGE_EXTERNAL_STORAGE","REQUEST_INSTALL_PACKAGES","RUN_ANY_IN_BACKGROUND"};
    private static final String[] LIMITED={"VIBRATE","PLAY_AUDIO"};
    private void inspect(){
        if(busy||owner==null||session==null||!resumed)return;
        final int index=generation;final Object bound=session;final AccessPolicy.Row observed=owner;
        ops.setEnabled(false);ops.setText(R.string.perm_6);
        String[] labels=getResources().getStringArray(R.array.pa_modes);
        Shell.background(()->{
            StringBuilder summary=new StringBuilder();
            String[] old=new String[LIMITED.length];
            try{
                Shell.Result r=Shell.runNow("cmd","appops","get","--user","0",pkg);
                if(r.ok)for(String op:MODES){
                    AccessPolicy.Mode m=AccessPolicy.mode(r.output,op);
                    if(m!=AccessPolicy.Mode.UNKNOWN)summary.append("\n").append(op).append(" · ").append(labels[m.ordinal()]);
                }
                for(int j=0;j<LIMITED.length;j++)old[j]=PermissionControl.readOp(pkg,LIMITED[j]);
            }catch(RuntimeException unavailable){summary.setLength(0);java.util.Arrays.fill(old,null);}
            Shell.ui(()->{
                if(isDestroyed()||isFinishing()||index!=generation)return;
                ops.setText(R.string.pa_ops);ops.setEnabled(!busy&&bound==Shell.connectionIdentity());
                if(!resumed||busy||bound!=Shell.connectionIdentity())return;
                android.widget.ScrollView scroll=new android.widget.ScrollView(this);
                LinearLayout view=line(this,false);pad(view,22,8);scroll.addView(view);
                Ui.text(view,pkg+"\n"+getString(R.string.pa_policy),14);
                if(locked!=null||observed.system)Ui.text(view,locked!=null?locked:getString(R.string.pa_system_read),13);
                for(int j=0;j<LIMITED.length;j++){
                    String op=LIMITED[j],mode=old[j],name=getString(j==0?R.string.pa_vibrate:R.string.pa_audio);
                    String value=getString(R.string.pa_unknown);
                    if(mode!=null)for(AccessPolicy.Mode m:AccessPolicy.Mode.values())
                        if(m.name().equalsIgnoreCase(mode))value=labels[m.ordinal()];
                    Ui.text(view,name+" · "+value,15);
                    if(locked==null&&!observed.system&&"allow".equals(mode))
                        secondary(Ui.button(view,getString(R.string.pa_restrict,name),v->{
                            if(busy||!resumed||index!=generation)return;
                            show(new AlertDialog.Builder(this).setTitle(getString(R.string.pa_restrict,name))
                                    .setMessage(pkg+"\n"+op+"\n\n"+getString(R.string.pa_effect))
                                    .setNegativeButton(android.R.string.cancel,null)
                                    .setPositiveButton(R.string.perm_30,(d,w)->{
                                        if(busy||!resumed)return;
                                        if(index!=generation){notice(R.string.perm_46,getString(R.string.pa_session));return;}
                                        busy=true;ops.setEnabled(false);status.setText(R.string.pa_running);
                                        PermissionControl.restrict(this,observed,op,mode,bound,this::done);
                                    }));
                        }));
                }
                TextView text=Ui.text(view,summary.length()>0?summary.toString():getString(R.string.pa_nodata),13);
                text.setTextIsSelectable(true);
                show(new AlertDialog.Builder(this).setTitle(R.string.pa_ops).setView(scroll).setPositiveButton(R.string.perm_47,null));
            });
        });
    }
}
