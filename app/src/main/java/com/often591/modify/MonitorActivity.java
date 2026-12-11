package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.EnumMap;
import java.util.Locale;

/** Live, foreground-only reads. Nothing clears logs, resets counters, or changes the system. */
public class MonitorActivity extends Activity {
    private static final int EXPORT=24;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final MonitorLoop.Dispatch DISPATCH=new MonitorLoop.Dispatch() {
        public void post(Runnable work) { MAIN.post(work); }
        public void later(Runnable work,long millis) { MAIN.postDelayed(work,millis); }
        public void remove(Runnable work) { MAIN.removeCallbacks(work); }
    };
    private static final MonitorLoop.Clock CLOCK=new MonitorLoop.Clock() {
        public long uptime() { return SystemClock.elapsedRealtime(); }
        public long wallTime() { return System.currentTimeMillis(); }
    };
    private static final MonitorLoop.Workers WORKERS=new MonitorLoop.Workers(DISPATCH);
    private final EnumMap<MonitorLoop.Topic,TextView> bodies=new EnumMap<>(MonitorLoop.Topic.class);
    private final EnumMap<MonitorLoop.Topic,TextView> statuses=new EnumMap<>(MonitorLoop.Topic.class);
    private final EnumMap<MonitorLoop.Topic,String> latest=new EnumMap<>(MonitorLoop.Topic.class);
    private final SimpleDateFormat time=new SimpleDateFormat("HH:mm:ss.SSS",Locale.ROOT);
    private final Runnable connection=this::connectionChanged;
    private MonitorLoop loop;
    private TextView status,memory,detailBody,detailStatus;
    private ScrollView detailScroll;
    private AlertDialog detailDialog;
    private MonitorLoop.Topic detailTopic;
    private MonitorData.Cpu previous;
    private boolean active;
    private Object lastIdentity;
    private String pendingExport;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("系统监测");
        LinearLayout box=Ui.page(this);
        Ui.text(box,"系统监测 · 实时更新",22);
        Ui.text(box,"页面在前台时，所有项目自动采样。电池、内存、CPU、频率与日志目标间隔 1 秒；温度、进程与进程 CPU 为 2 秒；累计耗电统计为 5 秒。实际速度取决于系统响应，各项显示自己的采样时间。离开页面即停止新采样。",14);
        status=Ui.text(box,"正在检查 Shizuku…",13);
        Ui.button(box,"立即重新采样",v -> { if (loop != null) loop.refresh(); });
        Ui.button(box,"导出当前全部快照",v -> export("系统监测",snapshotAll()));
        addCard(box,MonitorLoop.Topic.DEVICE,"电池与耗电",1,"电流和电池端功率随硬件报告更新；不支持的读数会明确说明。");
        Ui.text(box,"内存",18); memory=Ui.text(box,"读取中…",15);
        memory.setTag("monitor.DEVICE.secondary");
        addCard(box,MonitorLoop.Topic.CPU,"CPU 占用",1,"内核允许时，计算两次采样之间的全机平均占用；否则尝试系统 CPU 服务的采样窗口。");
        addCard(box,MonitorLoop.Topic.FREQUENCY,"CPU 频率",1,"单位 kHz，按内核调频策略组显示。离线核心或未公开节点不会伪造数值。");
        addCard(box,MonitorLoop.Topic.THERMAL,"温度与热限制",2,"自动读取系统热管理服务；Android 旧版本或厂商未公开时会显示原因。");
        addCard(box,MonitorLoop.Topic.PROCESSES,"进程列表",2,"自动更新 Shell 可见的进程；仅查看，不会结束进程。");
        addCard(box,MonitorLoop.Topic.TOP,"进程 CPU",2,"自动读取系统 top；CPU 计算口径和采样窗口由系统决定。");
        addCard(box,MonitorLoop.Topic.LOGS,"系统日志 · 最近 300 行",1,"持续更新最近日志，不清空系统日志；复制或导出的是点击时的快照。日志可能含应用信息。");
        addCard(box,MonitorLoop.Topic.POWER,"累计耗电统计",5,"自动更新自充电周期以来的系统估算；它是累计统计，不是瞬时功耗。");
        loop=new MonitorLoop(DISPATCH,CLOCK,WORKERS,new MonitorReader(getApplicationContext()),this::sampled);
    }

    private void addCard(LinearLayout box,MonitorLoop.Topic topic,String title,int seconds,String explanation) {
        Ui.text(box,title+" · 自动 "+seconds+" 秒",18); Ui.text(box,explanation,13);
        TextView stamp=Ui.text(box,"等待自动采样…",12); stamp.setTag("monitor."+topic+".status");
        TextView text=Ui.text(box,"读取中…",topic==MonitorLoop.Topic.DEVICE ? 15 : 13);
        text.setTag("monitor."+topic+".body");
        if (topic!=MonitorLoop.Topic.DEVICE) {
            text.setTypeface(Typeface.MONOSPACE);
            // Stable preview height prevents log/process updates moving the page underneath a finger.
            text.setMinLines(7); text.setMaxLines(7);
        }
        bodies.put(topic,text); statuses.put(topic,stamp);
        if (topic!=MonitorLoop.Topic.DEVICE) Ui.button(box,"展开实时内容 · 复制 / 导出",v -> openDetail(topic));
    }

    @Override protected void onResume() {
        super.onResume(); active=true; lastIdentity=Shell.connectionIdentity();
        clearSamples(); Shell.listen(connection); loop.start(); updateConnection();
    }

    @Override protected void onPause() {
        active=false; loop.stop(); previous=null; Shell.unlisten(connection); super.onPause();
    }

    @Override protected void onDestroy() {
        loop.stop(); Shell.unlisten(connection);
        if (detailDialog != null) detailDialog.dismiss();
        super.onDestroy();
    }

    private void connectionChanged() {
        if (!active || isDestroyed() || isFinishing()) return;
        Object identity=Shell.connectionIdentity();
        if (identity!=lastIdentity) {
            // A connection change invalidates every old in-flight result and the CPU baseline.
            lastIdentity=identity; loop.stop(); clearSamples(); loop.start();
        }
        updateConnection();
    }

    private void updateConnection() {
        status.setText("正在自动更新 · "+Shell.connectionMessage()
                +(Shell.ready() ? "" : "\n电池和内存继续更新；连接恢复后其余项目自动继续。"));
    }

    private void clearSamples() {
        previous=null; latest.clear();
        for (MonitorLoop.Topic topic : MonitorLoop.Topic.values()) {
            statuses.get(topic).setText("等待自动采样…"); bodies.get(topic).setText("读取中…");
        }
        memory.setText("读取中…"); updateDetail();
    }

    private void sampled(MonitorLoop.Topic topic,MonitorLoop.Sample sample,long sampledAt) {
        if (!active || isDestroyed() || isFinishing()) return;
        if (lastIdentity!=Shell.connectionIdentity()) { connectionChanged(); return; }
        if (topic!=MonitorLoop.Topic.DEVICE && !Shell.ready())
            sample=MonitorLoop.Sample.failure(Shell.connectionMessage()+"\n电池和内存继续更新；恢复连接后本项会自动继续。");
        String text=sample.text;
        if (topic==MonitorLoop.Topic.CPU) {
            if (sample.ok && sample.cpu != null) {
                Double usage=MonitorData.usage(previous,sample.cpu);
                text=usage==null ? "已取得样本，下一次自动采样显示区间占用率。"
                        : String.format(Locale.ROOT,"全机平均占用 %.1f%%\n两次已完成采样之间；等待 I/O 计入空闲。",usage);
            }
            previous=sample.ok ? sample.cpu : null;
        }
        String stamp=sampledAt<=0 ? "等待系统返回 · 当前没有有效新数据"
                : (sample.ok ? "最近采样 " : "最近尝试 ")+time.format(new Date(sampledAt))
                +(sample.ok ? " · 自动更新中" : " · 无法完整读取，将自动重试");
        statuses.get(topic).setText(stamp);
        String full=stamp+"\n\n"+text;
        if (topic==MonitorLoop.Topic.DEVICE) {
            setTextIfChanged(bodies.get(topic),text);
            setTextIfChanged(memory,sample.secondary==null ? "本次内存数据不可用。" : sample.secondary);
            full+="\n\n内存\n"+memory.getText();
        } else setTextIfChanged(bodies.get(topic),MonitorData.preview(text,6,topic==MonitorLoop.Topic.LOGS));
        latest.put(topic,full);
        if (topic==detailTopic) updateDetail();
    }

    private static void setTextIfChanged(TextView view,String value) {
        if (!view.getText().toString().equals(value)) view.setText(value);
    }

    private void openDetail(MonitorLoop.Topic topic) {
        if (detailDialog != null) detailDialog.dismiss();
        detailTopic=topic;
        LinearLayout content=new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        detailStatus=Ui.text(content,"",12); detailScroll=new ScrollView(this);
        detailBody=new TextView(this); detailBody.setTextSize(12); detailBody.setTypeface(Typeface.MONOSPACE);
        detailBody.setPadding(20,8,20,8); detailScroll.addView(detailBody);
        int detailHeight=(int)Math.min(320*getResources().getDisplayMetrics().density,
                getResources().getDisplayMetrics().heightPixels*0.5f);
        content.addView(detailScroll,new LinearLayout.LayoutParams(-1,detailHeight));
        final AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title(topic)+" · 实时")
                .setView(content).setPositiveButton("关闭",null)
                .setNeutralButton("复制快照",null).setNegativeButton("导出快照",null).create();
        detailDialog=dialog;
        dialog.setOnDismissListener(d -> {
            if (detailDialog!=dialog) return;
            detailDialog=null; detailTopic=null; detailBody=null; detailStatus=null; detailScroll=null;
        });
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                String text=latest.get(topic);
                if (clipboard != null && text != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(title(topic),text));
                    android.widget.Toast.makeText(this,"已复制当前快照",android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                String text=latest.get(topic); if (text!=null) export(title(topic),text);
            });
        });
        updateDetail(); dialog.show();
    }

    private void updateDetail() {
        if (detailTopic==null || detailBody==null || detailStatus==null) return;
        detailStatus.setText(statuses.get(detailTopic).getText());
        String text=latest.get(detailTopic);
        int separator=text==null ? -1 : text.indexOf("\n\n");
        String value=separator<0 ? "等待自动采样…" : text.substring(separator+2);
        if (!detailBody.getText().toString().equals(value)) {
            int y=detailScroll.getScrollY(); ScrollView scroll=detailScroll;
            detailBody.setText(value); scroll.post(() -> scroll.scrollTo(0,y));
        }
    }

    private static String title(MonitorLoop.Topic topic) {
        switch (topic) {
            case DEVICE: return "电池与内存";
            case CPU: return "CPU 占用";
            case FREQUENCY: return "CPU 频率";
            case THERMAL: return "温度与热限制";
            case PROCESSES: return "进程列表";
            case TOP: return "进程 CPU";
            case LOGS: return "系统日志";
            default: return "累计耗电统计";
        }
    }

    private String snapshotAll() {
        StringBuilder out=new StringBuilder("Modify 系统监测快照\n导出时刻：")
                .append(time.format(new Date())).append("\n各项为最近完成的独立采样，不代表同一时刻。\n");
        for (MonitorLoop.Topic topic : MonitorLoop.Topic.values())
            out.append("\n=== ").append(title(topic)).append(" ===\n")
                    .append(latest.containsKey(topic) ? latest.get(topic) : "尚未取得有效采样。").append('\n');
        return out.toString();
    }

    private void export(String title,String text) {
        pendingExport=text;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Modify-"+title+".txt");
        try { startActivityForResult(intent,EXPORT); }
        catch (RuntimeException e) { pendingExport=null; showMessage("无法导出","未找到可用的文档保存器："+e.getMessage()); }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=EXPORT) return;
        final String content=pendingExport; pendingExport=null;
        if (result!=RESULT_OK || data==null || data.getData()==null) return;
        if (content==null) { showMessage("请重新导出","页面重建后本次快照已失效，请重新导出。"); return; }
        final android.net.Uri destination=data.getData(); final Context context=getApplicationContext();
        Shell.background(() -> {
            String failure=null;
            try (OutputStream out=context.getContentResolver().openOutputStream(destination,"wt")) {
                if (out==null) throw new java.io.IOException("文档提供方未返回写入流");
                out.write(content.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { failure=e.getMessage(); }
            final String error=failure;
            Shell.ui(() -> showMessage(error==null ? "导出完成" : "导出失败",error==null ? "快照已写入所选位置。" : error));
        });
    }

    private void showMessage(String title,String message) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("知道了",null).show();
    }
}
