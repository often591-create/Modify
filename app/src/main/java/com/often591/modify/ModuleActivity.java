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
        setTitle("改动记录与还原");
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(16 * getResources().getDisplayMetrics().density); box.setPadding(padding,padding,padding,padding);
        box.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(padding+i.left,padding+i.top,padding+i.right,padding+i.bottom);
            } return in;
        });
        status = Ui.text(box,"正在读取…",14);
        Ui.button(box,"刷新",v -> load());
        all = Ui.button(box,"全部还原",v -> {
            if (busy) return;
            new AlertDialog.Builder(this).setMessage("按新到旧还原所有可恢复的改动。遇到不确定或保护限制立即停止；安装、清缓存、删除等不可逆记录会保留，被它们挡住的旧改动会跳过。")
                    .setPositiveButton("确认还原",(d,w) -> execute(() -> ChangeLog.restoreAll(getApplicationContext())))
                    .setNegativeButton("取消",null).show();
        });
        Ui.button(box,"导出记录 JSON",v -> {
            try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,"Modify-changes.json"),60); }
            catch (RuntimeException e) { message("文件选择器不可用："+e.getMessage()); }
        });
        clear = Ui.button(box,"清除已还原记录",v -> {
            if (busy) return;
            new AlertDialog.Builder(this).setMessage("仅清除已确认还原的记录。未还原、不可逆、结果待确认的记录会继续保留。")
                    .setPositiveButton("清除",(d,w) -> execute(() -> ChangeLog.clearRestored(getApplicationContext())))
                    .setNegativeButton("取消",null).show();
        });
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        list.setAdapter(adapter); list.setOnItemClickListener((parent,view,index,id) -> inspect(index));
        box.addView(list,new LinearLayout.LayoutParams(-1,0,1)); setContentView(box);
    }
    @Override protected void onResume() { super.onResume(); Shell.connect(); if (status != null) load(); }
    private void load() {
        if (busy) return; busy=true; buttons(); status.setText("正在读取与核对自动还原状态…");
        Shell.background(() -> {
            try {
                ChangeLog.reconcileDisplay(getApplicationContext());
                JSONArray list = ChangeLog.all(getApplicationContext());
                List<String> rows = new ArrayList<>(); List<Integer> positions = new ArrayList<>();
                DateFormat date = DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
                for (int i=list.length()-1;i>=Math.max(0,list.length()-1000);i--) {
                    JSONObject item=list.optJSONObject(i); positions.add(i);
                    if (item==null) rows.add("记录损坏：第 "+i+" 项");
                    else rows.add(item.optString("title")+"\n"+state(item)+" · "+date.format(new Date(item.optLong("time"))));
                }
                Shell.ui(() -> {
                    if (isDestroyed()||isFinishing()) return;
                    busy=false; records=list; indices.clear(); indices.addAll(positions); adapter.clear(); adapter.addAll(rows); buttons();
                    status.setText("共 "+list.length()+" 项；显示最近 "+rows.size()+" 项。点选查看结果与单项还原。\n结果待确认不代表成功；请核对手机状态后再操作。");
                });
            } catch (Exception e) { Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) { busy=false; buttons(); status.setText("无法读取记录："+e.getMessage()); } }); }
        });
    }
    private static String state(JSONObject item) {
        String state=item.optString("state","legacy");
        if ("restored".equals(state)) return "已还原";
        if ("cancelled".equals(state)) return "已取消，未确认有改动";
        if ("unchanged".equals(state)) return "未成功，没有改动任何内容";
        if (!"applied".equals(state)) return "legacy".equals(state)?"旧版记录，需核实":"结果待确认";
        return item.optBoolean("irreversible")?"已执行 · 不可自动还原":"已执行 · 可还原";
    }
    private void inspect(int row) {
        if (busy||row<0||row>=indices.size()) return;
        int index=indices.get(row); JSONObject item=records.optJSONObject(index);
        if (item==null) { message("此条记录已损坏，禁止执行。"); return; }
        String expected=item.toString();
        String detail=state(item)+"\n"+item.optString("package")+"\n\n"+item.optString("result","没有记录执行结果");
        if (ChangeLog.outstanding(item)&&!ChangeLog.canRestore(records,index)) detail+="\n\n请先处理同一对象较新的改动，避免覆盖新状态。";
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(item.optString("title")).setMessage(detail).setNegativeButton("关闭",null);
        if (ChangeLog.canRestore(records,index)) dialog.setPositiveButton("还原此项",(d,w) -> execute(() -> ChangeLog.restoreOne(getApplicationContext(),index,expected)));
        dialog.show();
    }
    private void buttons() { if (all!=null) { all.setEnabled(!busy); clear.setEnabled(!busy); } }
    private void execute(ChangeLog.Operation operation) {
        if (busy) return; busy=true; buttons(); status.setText("正在执行，请稍候…");
        Shell.background(() -> {
            Shell.Result result;
            try { result=operation.run(); } catch (Exception e) { result=new Shell.Result(false,"操作未完成："+e.getMessage()); }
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
                if (output==null) throw new IllegalStateException("没有输出流");
                output.write(ChangeLog.all(getApplicationContext()).toString(2).getBytes(StandardCharsets.UTF_8)); status="记录已导出";
            } catch (Exception e) { status="导出失败："+e.getMessage(); }
            String done=status; Shell.ui(() -> { if (!isDestroyed()&&!isFinishing()) message(done); });
        });
    }
    private void message(String text) { new AlertDialog.Builder(this).setMessage(text).setPositiveButton("知道了",null).show(); }
}
