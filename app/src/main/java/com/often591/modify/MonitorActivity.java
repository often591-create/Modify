package com.often591.modify;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/** Reads only. No log clearing, battery reset, process killing, or network telemetry. */
public class MonitorActivity extends Activity {
    private static final int EXPORT = 24;
    private static final String CPU_ROOT = "/sys/devices/system/cpu/cpufreq/";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::refresh;
    private TextView battery,memory,cpu,frequency,status;
    private Button refresh;
    private ProgressBar progress;
    private Switch automatic;
    private boolean active,inFlight,detailBusy;
    private int generation;
    private MonitorData.Cpu previous;
    private String pendingExport;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); setTitle("系统监测");
        LinearLayout box = Ui.page(this);
        Ui.text(box,"系统监测",22);
        Ui.text(box,"普通权限可读取电池和内存；CPU、温度详情、进程及日志使用 Shizuku。无法读取时会说明原因。",14);
        status = Ui.text(box,"",13);
        automatic = new Switch(this); automatic.setText("每 5 秒刷新（仅在此页面前台）"); automatic.setChecked(true);
        automatic.setOnCheckedChangeListener((v,checked) -> {
            handler.removeCallbacks(tick);
            if (checked && active && !inFlight) handler.post(tick);
        }); box.addView(automatic);
        refresh = Ui.button(box,"立即刷新",v -> refresh());
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(View.GONE); box.addView(progress);
        Ui.text(box,"电池与耗电",18); battery = Ui.text(box,"读取中…",15);
        Ui.text(box,"内存",18); memory = Ui.text(box,"读取中…",15);
        Ui.text(box,"CPU 占用",18); cpu = Ui.text(box,"读取中…",15);
        Ui.text(box,"CPU 频率（kHz，按调频策略组）",18); frequency = Ui.text(box,"读取中…",14);
        Ui.button(box,"电池耗电统计",v -> detail("电池耗电统计",new String[]{"dumpsys","batterystats","--charged"},
                "系统自上次充电周期累计的耗电估算；不同厂商输出不同，不能当成实时功率。"));
        Ui.button(box,"温度与热限制",v -> detail("温度与热限制",new String[]{"dumpsys","thermalservice"},
                "Android 热管理服务报告；未公开的温度不会显示为 0℃。旧系统可能没有此服务。"));
        Ui.button(box,"进程列表",v -> detail("进程列表",new String[]{"ps","-A"},
                "当前 Shell 可见的进程快照；不执行结束进程。"));
        Ui.button(box,"CPU 进程快照",v -> detail("CPU 进程快照",new String[]{"top","-b","-n","1"},
                "系统 top 单次采样；CPU 统计口径由系统决定。"));
        Ui.button(box,"最近 300 行系统日志",v -> detail("系统日志",new String[]{"logcat","-d","-t","300","-v","threadtime"},
                "只读最近日志；日志可能含应用信息，复制或导出前请自行检查。"));
    }

    @Override protected void onResume() {
        super.onResume(); active = true; Shell.connect(); refresh();
    }
    @Override protected void onPause() {
        active = false; handler.removeCallbacks(tick); super.onPause();
    }
    @Override protected void onDestroy() { ++generation; handler.removeCallbacksAndMessages(null); super.onDestroy(); }

    private void refresh() {
        handler.removeCallbacks(tick);
        if (!active || inFlight || isDestroyed() || isFinishing()) return;
        inFlight = true; refresh.setEnabled(false); progress.setVisibility(View.VISIBLE);
        final int token = generation;
        final Context context = getApplicationContext();
        Shell.background(() -> {
            String batteryText = readBattery(context), memoryText = readMemory(context);
            MonitorData.Cpu sample = null; String cpuFailure = null, frequencies;
            if (Shell.ready()) {
                Shell.Result ticks = Shell.runNow("cat","/proc/stat");
                if (ticks.ok) sample = MonitorData.cpu(ticks.output);
                if (!ticks.ok || sample == null) cpuFailure = "CPU 累计计数不可用：" +
                        (ticks.ok ? "内核未返回可识别的 cpu 计数" : MonitorData.limit(ticks.output,500));
                frequencies = readFrequencies();
            } else {
                cpuFailure = "Shizuku 未连接或授权已失效；普通应用无法保证读取系统 CPU 计数。";
                frequencies = "请先连接 Shizuku。";
            }
            final MonitorData.Cpu current = sample;
            final String failure = cpuFailure, frequencyText = frequencies;
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing() || token != generation) return;
                inFlight = false; refresh.setEnabled(true); progress.setVisibility(detailBusy ? View.VISIBLE : View.GONE);
                if (active) {
                    battery.setText(batteryText); memory.setText(memoryText);
                    Double usage = MonitorData.usage(previous,current);
                    cpu.setText(failure != null ? failure : usage == null ? "已取得样本，下一次刷新显示区间占用率。"
                            : String.format(Locale.ROOT,"全机平均占用 %.1f%%（两次采样之间，等待 I/O 计入空闲）",usage));
                    frequency.setText(MonitorData.limit(frequencyText,6000));
                    status.setText("最近采样：" + DateFormat.getTimeInstance().format(new Date())
                            + (Shell.ready() ? " · Shizuku 已连接" : " · 仅普通权限数据"));
                    previous = current;
                    if (automatic.isChecked()) handler.postDelayed(tick,5000);
                } else previous = null;
            });
        });
    }

    private static String readFrequencies() {
        Shell.Result directory = Shell.runNow("ls","-1",CPU_ROOT);
        if (!directory.ok) return "频率节点不可读：" + MonitorData.limit(directory.output,500);
        StringBuilder text = new StringBuilder(); int count = 0;
        for (String name : directory.output.split("\\s+")) {
            if (!name.matches("policy[0-9]{1,5}")) continue;
            if (++count > 64) { text.append("[策略组过多，已限制读取范围]\n"); break; }
            Shell.Result result = Shell.runNow("cat",CPU_ROOT + name + "/scaling_cur_freq");
            if (!result.ok) result = Shell.runNow("cat",CPU_ROOT + name + "/cpuinfo_cur_freq");
            String value = result.output.trim();
            text.append(name).append(": ");
            if (result.ok && value.matches("[0-9]{1,12}")) text.append(value).append(" kHz");
            else text.append("不可用（核心离线、驱动未公开或系统拒绝）");
            text.append('\n');
        }
        return count == 0 ? "当前内核未公开可识别的 CPU 调频策略组。" : text.toString();
    }

    private static String readBattery(Context context) {
        try {
            Intent value = context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (value == null) return "系统没有提供电池信息";
            int level = value.getIntExtra(BatteryManager.EXTRA_LEVEL,-1), scale = value.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            int temperature = value.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
            int voltage = value.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);
            int status = value.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
            String state = status == BatteryManager.BATTERY_STATUS_CHARGING ? "充电中"
                    : status == BatteryManager.BATTERY_STATUS_FULL ? "已充满"
                    : status == BatteryManager.BATTERY_STATUS_DISCHARGING ? "放电中"
                    : status == BatteryManager.BATTERY_STATUS_NOT_CHARGING ? "未充电" : "状态未知";
            StringBuilder out = new StringBuilder(level >= 0 && scale > 0
                    ? String.format(Locale.ROOT,"电量 %.1f%%",100d*level/scale) : "电量不可用");
            out.append(" · ").append(state);
            out.append("\n电池温度：").append(temperature == Integer.MIN_VALUE ? "不可用"
                    : String.format(Locale.ROOT,"%.1f℃",temperature/10d));
            out.append("\n电池电压：").append(voltage < 0 ? "不可用" : voltage + " mV");
            out.append("\n健康状态：").append(health(value.getIntExtra(BatteryManager.EXTRA_HEALTH,BatteryManager.BATTERY_HEALTH_UNKNOWN)));
            BatteryManager manager = (BatteryManager)context.getSystemService(Context.BATTERY_SERVICE);
            if (manager != null) {
                // API 26's getIntProperty casts the unsupported Long.MIN_VALUE to 0.
                // Read long values so absent hardware readings never become false zeroes.
                long current = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                long average = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                long charge = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                out.append("\n瞬时电流：").append(current == Long.MIN_VALUE ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.1f mA",current/1000d));
                out.append("\n平均电流：").append(average == Long.MIN_VALUE ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.1f mA",average/1000d));
                out.append("\n剩余电荷：").append(charge == Long.MIN_VALUE || charge < 0 ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.1f mAh",charge/1000d));
                out.append("\n电流正负号和采样间隔按系统报告；不等于电池健康百分比。");
            }
            return out.toString();
        } catch (RuntimeException e) { return "电池信息不可用：" + e.getMessage(); }
    }

    private static String health(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "系统报告正常";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "过热";
            case BatteryManager.BATTERY_HEALTH_COLD: return "过冷";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "失效";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "电压过高";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "未指定故障";
            default: return "系统未提供";
        }
    }

    private static String readMemory(Context context) {
        try {
            ActivityManager manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return "内存服务不可用";
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo(); manager.getMemoryInfo(info);
            if (info.totalMem <= 0 || info.availMem < 0 || info.availMem > info.totalMem) return "内存统计无效";
            return String.format(Locale.ROOT,"可用 %.2f GiB / 总计 %.2f GiB\n已使用 %.2f GiB（含系统及缓存）\n内存压力：%s",
                    info.availMem/1073741824d,info.totalMem/1073741824d,(info.totalMem-info.availMem)/1073741824d,
                    info.lowMemory ? "系统报告偏高" : "正常");
        } catch (RuntimeException e) { return "内存信息不可用：" + e.getMessage(); }
    }

    private void detail(String title,String[] command,String explanation) {
        if (detailBusy) return;
        if (!Shell.ready()) { showMessage("无法读取","Shizuku 未连接或授权已失效，请先回首页检查。"); return; }
        detailBusy = true; progress.setVisibility(View.VISIBLE);
        Shell.background(() -> {
            Shell.Result result = Shell.runNow(command);
            Shell.ui(() -> {
                if (isDestroyed() || isFinishing()) return;
                detailBusy = false; progress.setVisibility(inFlight ? View.VISIBLE : View.GONE);
                if (!active) return;
                String text = explanation + "\n\n" + (result.ok ? "" : "无法完整读取：\n") +
                        (result.output.isEmpty() ? "系统没有返回此项数据。" : result.output);
                ScrollView scroll = new ScrollView(this); TextView view = new TextView(this);
                view.setText(MonitorData.limit(text,60000)); view.setTextIsSelectable(true); view.setTextSize(12);
                view.setTypeface(Typeface.MONOSPACE); view.setPadding(20,16,20,16); scroll.addView(view);
                new AlertDialog.Builder(this).setTitle(title).setView(scroll)
                        .setPositiveButton("关闭",null)
                        .setNeutralButton("复制",(d,w) -> {
                            ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText(title,MonitorData.limit(text,60000)));
                        })
                        .setNegativeButton("导出文本",(d,w) -> export(title,text)).show();
            });
        });
    }

    private void export(String title,String text) {
        pendingExport = text;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Modify-" + title + ".txt");
        try { startActivityForResult(intent,EXPORT); }
        catch (RuntimeException e) { pendingExport = null; showMessage("无法导出","未找到可用的文档保存器：" + e.getMessage()); }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request != EXPORT) return;
        final String content = pendingExport; pendingExport = null;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (content == null) { showMessage("请重新导出","页面重建后本次快照已失效，请重新读取再导出。"); return; }
        final android.net.Uri destination = data.getData(); final Context context = getApplicationContext();
        Shell.background(() -> {
            String failure = null;
            try (OutputStream out = context.getContentResolver().openOutputStream(destination,"wt")) {
                if (out == null) throw new java.io.IOException("文档提供方未返回写入流");
                out.write(content.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { failure = e.getMessage(); }
            final String error = failure;
            Shell.ui(() -> showMessage(error == null ? "导出完成" : "导出失败",error == null ? "文本已写入所选位置。" : error));
        });
    }

    private void showMessage(String title,String message) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("知道了",null).show();
    }
}
