package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Recycled history list; preferences and JSON are read/written on the serialized worker. */
public class ModuleActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private boolean busy;
    private TextView status;
    private ArrayAdapter<String> adapter;
    private JSONArray records = new JSONArray();
    private final List<Integer> indices = new ArrayList<>();
    private Button all, clear;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Module module;
        try { module = Module.valueOf(getIntent().getStringExtra("module")); }
        catch (RuntimeException e) { module = Module.HISTORY; }
        if (module != Module.HISTORY) { startActivity(new Intent(this,module.screen())); finish(); return; }
        setTitle(S.get(R.string.module_0));
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(16 * getResources().getDisplayMetrics().density); box.setPadding(padding,padding,padding,padding);
        box.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(padding+i.left,padding+i.top,padding+i.right,padding+i.bottom);
            } return in;
        });
        status = Ui.text(box,S.get(R.string.module_1),14);
        Ui.button(box,S.get(R.string.module_2),v -> load());
        all = Ui.button(box,S.get(R.string.module_3),v -> {
            if (busy) return;
            new AlertDialog.Builder(this).setMessage(S.get(R.string.module_4))
                    .setPositiveButton(S.get(R.string.module_5),(d,w) -> execute(() -> ChangeLog.restoreAll(getApplicationContext())))
                    .setNegativeButton(S.get(R.string.module_6),null).show();
        });
        Ui.button(box,S.get(R.string.module_7),v -> {
            try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,"Modify-changes.json"),60); }
            catch (RuntimeException e) { message(S.get(R.string.module_8, e.getMessage())); }
        });
        clear = Ui.button(box,S.get(R.string.module_9),v -> {
            if (busy) return;
            new AlertDialog.Builder(this).setMessage(S.get(R.string.module_10))
                    .setPositiveButton(S.get(R.string.module_11),(d,w) -> execute(() -> ChangeLog.clearRestored(getApplicationContext())))
                    .setNegativeButton(S.get(R.string.module_6),null).show();
        });
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        list.setAdapter(adapter); list.setOnItemClickListener((parent,view,index,id) -> inspect(index));
        box.addView(list,new LinearLayout.LayoutParams(-1,0,1)); setContentView(box);
    }
    @Override protected void onResume() { super.onResume(); Shell.connect(); if (status != null) load(); }
    private void load() {
        if (busy) return; busy=true; buttons(); status.setText(S.get(R.string.module_12));
        Shell.background(() -> {
            try {
                ChangeLog.reconcileDisplay(getApplicationContext());
                JSONArray list = ChangeLog.all(getApplicationContext());
                List<String> rows = new ArrayList<>(); List<Integer> positions = new ArrayList<>();
                DateFormat date = DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
                for (int i=list.length()-1;i>=Math.max(0,list.length()-1000);i--) {
                    JSONObject item=list.optJSONObject(i); positions.add(i);
                    if (item==null) rows.add(S.get(R.string.module_13, i));
                    else rows.add(item.optString("title")+"\n"+state(item)+" · "+date.format(new Date(item.optLong("time"))));
                }
                Shell.ui(() -> {
                    if (isDestroyed()||isFinishing()) return;
                    busy=false; records=list; indices.clear(); indices.addAll(positions); adapter.clear(); adapter.addAll(rows); buttons();
                    status.setText(S.get(R.string.module_14, list.length(), rows.size()));
                });
            } catch (Exception e) { Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) { busy=false; buttons(); status.setText(S.get(R.string.module_15, e.getMessage())); } }); }
        });
    }
    private static String state(JSONObject item) {
        String state=item.optString("state","legacy");
        if ("restored".equals(state)) return S.get(R.string.mod_st_restored);
        if ("cancelled".equals(state)) return S.get(R.string.mod_st_cancelled);
        if ("unchanged".equals(state)) return S.get(R.string.mod_st_unchanged);
        if (!"applied".equals(state)) return "legacy".equals(state)?S.get(R.string.module_16):S.get(R.string.module_17);
        return item.optBoolean("irreversible")?S.get(R.string.module_18):S.get(R.string.module_19);
    }
    private void inspect(int row) {
        if (busy||row<0||row>=indices.size()) return;
        int index=indices.get(row); JSONObject item=records.optJSONObject(index);
        if (item==null) { message(S.get(R.string.module_20)); return; }
        String expected=item.toString();
        String detail=state(item)+"\n"+item.optString("package")+"\n\n"+item.optString("result",S.get(R.string.module_21));
        if (ChangeLog.outstanding(item)&&!ChangeLog.canRestore(records,index)) detail+=S.get(R.string.module_22);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(item.optString("title")).setMessage(detail).setNegativeButton(S.get(R.string.module_23),null);
        if (ChangeLog.canRestore(records,index)) dialog.setPositiveButton(S.get(R.string.module_24),(d,w) -> execute(() -> ChangeLog.restoreOne(getApplicationContext(),index,expected)));
        dialog.show();
    }
    private void buttons() { if (all!=null) { all.setEnabled(!busy); clear.setEnabled(!busy); } }
    private void execute(ChangeLog.Operation operation) {
        if (busy) return; busy=true; buttons(); status.setText(S.get(R.string.module_25));
        Shell.background(() -> {
            Shell.Result result;
            try { result=operation.run(); } catch (Exception e) { result=new Shell.Result(false,S.get(R.string.module_26, e.getMessage())); }
            Shell.Result done=result;
            Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) { busy=false; buttons(); message(done.output); load(); } });
        });
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=60||result!=RESULT_OK||data==null||data.getData()==null) return;
        Uri target=data.getData();
        Shell.background(() -> {
            String status;
            try (OutputStream output=getContentResolver().openOutputStream(target,"wt")) {
                if (output==null) throw new IllegalStateException(S.get(R.string.module_27));
                output.write(ChangeLog.all(getApplicationContext()).toString(2).getBytes(StandardCharsets.UTF_8)); status=S.get(R.string.module_28);
            } catch (Exception e) { status=S.get(R.string.module_29, e.getMessage()); }
            String done=status; Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) message(done); });
        });
    }
    private void message(String text) { new AlertDialog.Builder(this).setMessage(text).setPositiveButton(S.get(R.string.module_30),null).show(); }
}
