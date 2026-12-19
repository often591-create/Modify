package com.often591.modify;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only application Context is retained by an in-flight monitor read. All commands are read-only. */
final class MonitorReader implements MonitorLoop.Source {
    private static final String CPU_ROOT="/sys/devices/system/cpu/cpufreq/";
    private final Context context;
    MonitorReader(Context context) { this.context=context.getApplicationContext(); }

    private static final MonitorLoop.Sample OFFLINE=MonitorLoop.Sample.failure("Shizuku");
    @Override public MonitorLoop.Sample unavailable(MonitorLoop.Topic topic) {
        return topic!=MonitorLoop.Topic.NETWORK && topic!=MonitorLoop.Topic.DEVICE
                && Shell.connectionIdentity()==null ? OFFLINE : null;
    }

    @Override public MonitorLoop.Sample read(MonitorLoop.Topic topic,AtomicBoolean cancelled) {
        if (cancelled.get()) return MonitorLoop.Sample.failure("已停止采样。");
        if(topic==MonitorLoop.Topic.NETWORK)return readNetwork(cancelled);
        if (topic==MonitorLoop.Topic.DEVICE) {
            String battery=readBattery(context);
            if (cancelled.get()) return MonitorLoop.Sample.failure("已停止采样。");
            ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
            String memory=readMemory(context,info);
            Double percent=info.totalMem>0 && info.availMem>=0 && info.availMem<=info.totalMem
                    ? 100d*(info.totalMem-info.availMem)/info.totalMem : null;
            return new MonitorLoop.Sample(battery.startsWith("电量") && memory.startsWith("可用"),battery,memory,null,percent);
        }
        Object identity=Shell.connectionIdentity();
        if (identity==null) return MonitorLoop.Sample.failure(Shell.connectionMessage()+"\n恢复连接后会自动继续采样。");
        MonitorLoop.Sample sample;
        switch (topic) {
            case CPU: sample=readCpu(cancelled); break;
            case FREQUENCY: sample=readFrequencies(cancelled); break;
            case THERMAL: sample=output(command(cancelled,"dumpsys","thermalservice")); break;
            case PROCESSES: sample=output(command(cancelled,"ps","-A")); break;
            case TOP: sample=output(command(cancelled,"top","-b","-n","1")); break;
            case LOGS: sample=logs(command(cancelled,"logcat","-d","-t","300","-v","threadtime")); break;
            case POWER: sample=output(command(cancelled,"dumpsys","batterystats","--charged")); break;
            default: sample=MonitorLoop.Sample.failure("未知采样类别。");
        }
        if (identity!=Shell.connectionIdentity()) return MonitorLoop.Sample.failure("Shizuku 连接发生变化，已丢弃旧连接的数据；稍后自动重新采样。");
        return sample;
    }

    private static MonitorLoop.Sample readNetwork(AtomicBoolean cancelled){
        Object session=Shell.connectionIdentity();
        if(session!=null){
            Shell.Result raw=command(cancelled,"cat","/proc/net/dev");
            if(cancelled.get()||session!=Shell.connectionIdentity())return MonitorLoop.Sample.failure("采样已取消或 Shizuku 连接发生变化。");
            NetworkTraffic.Snapshot value=raw.ok?NetworkTraffic.interfaces(raw.output,session,android.os.SystemClock.elapsedRealtime()):null;
            if(value!=null)return MonitorLoop.Sample.network(value);
        }
        if(cancelled.get())return MonitorLoop.Sample.failure("已停止采样。");
        NetworkTraffic.Snapshot total=NetworkTraffic.total(android.net.TrafficStats.getTotalRxBytes(),
                android.net.TrafficStats.getTotalTxBytes(),android.os.SystemClock.elapsedRealtime());
        return total==null?MonitorLoop.Sample.failure("系统无法提供网络字节计数器；未显示虚假零值。"):MonitorLoop.Sample.network(total);
    }

    private static Shell.Result command(AtomicBoolean cancelled,String... command) {
        if (cancelled.get()) return new Shell.Result(false,"已停止采样。");
        return Shell.runNow(command);
    }

    private static MonitorLoop.Sample output(Shell.Result result) {
        String text=MonitorData.bounded(result.output,60000);
        if (text.trim().isEmpty()) return MonitorLoop.Sample.failure("系统没有返回此项数据；将自动重试。");
        if (!result.ok || MonitorData.serviceFailure(text))
            return MonitorLoop.Sample.failure("无法读取：\n"+text);
        return MonitorLoop.Sample.text(text);
    }

    private static MonitorLoop.Sample logs(Shell.Result result) {
        if (!result.ok || MonitorData.serviceFailure(result.output)) return output(result);
        if (result.output.trim().isEmpty()) return MonitorLoop.Sample.text("当前没有可读取的系统日志；自动等待下一次采样。");
        String text=MonitorData.boundedTail(result.output,60000);
        // Compatibility with an older still-running UserService. Current service retains the log tail.
        if (result.output.endsWith("[输出已截断]"))
            text+="\n[系统日志超过单次读取上限，本次内容可能不包含最新一行。下一次自动采样会继续读取新窗口。]";
        return MonitorLoop.Sample.text(text);
    }

    private static MonitorLoop.Sample readCpu(AtomicBoolean cancelled) {
        Shell.Result result=command(cancelled,"cat","/proc/stat");
        MonitorData.Cpu cpu=result.ok ? MonitorData.cpu(result.output) : null;
        if (cpu != null) return new MonitorLoop.Sample(true,"",null,cpu);
        // Newer kernels may deny /proc/stat even to Shell. cpuinfo supplies its own sample window.
        Shell.Result fallback=command(cancelled,"dumpsys","cpuinfo");
        Double percent=fallback.ok?MonitorData.systemCpuPercent(fallback.output):null;
        if (percent!=null)
            return MonitorLoop.Sample.systemCpu("内核计数不可读，改用系统 CPU 服务的采样窗口：\n"
                    +MonitorData.bounded(fallback.output,16000),percent);
        return MonitorLoop.Sample.failure("CPU 计数和系统 CPU 服务均不可用：\n"
                +MonitorData.bounded(result.output,1000)+"\n"+MonitorData.bounded(fallback.output,1000));
    }

    private static MonitorLoop.Sample readFrequencies(AtomicBoolean cancelled) {
        Shell.Result directory=command(cancelled,"ls","-1",CPU_ROOT);
        if (!directory.ok) return MonitorLoop.Sample.failure("频率节点不可读："+MonitorData.bounded(directory.output,1000));
        StringBuilder text=new StringBuilder(); int count=0,available=0;
        for (String name : directory.output.split("\\s+")) {
            if (cancelled.get()) return MonitorLoop.Sample.failure("本次频率读取已停止。");
            if (!name.matches("policy[0-9]{1,5}")) continue;
            if (++count>64) { text.append("[策略组过多，已限制读取范围]\n"); break; }
            Shell.Result result=command(cancelled,"cat",CPU_ROOT+name+"/scaling_cur_freq");
            if (!result.ok) result=command(cancelled,"cat",CPU_ROOT+name+"/cpuinfo_cur_freq");
            String value=result.output.trim();
            text.append(name).append(": ");
            if (result.ok && value.matches("[0-9]{1,12}")) { available++; text.append(value).append(" kHz"); }
            else text.append("不可用（核心离线、驱动未公开或系统拒绝）");
            text.append('\n');
        }
        if (count==0) return MonitorLoop.Sample.failure("当前内核未公开可识别的 CPU 调频策略组。");
        return new MonitorLoop.Sample(available>0,text.toString(),null,null);
    }

    private static String readBattery(Context context) {
        try {
            Intent value=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (value==null) return "系统没有提供电池信息";
            int level=value.getIntExtra(BatteryManager.EXTRA_LEVEL,-1), scale=value.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            int temperature=value.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
            int voltage=value.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);
            int status=value.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
            String state=status==BatteryManager.BATTERY_STATUS_CHARGING ? "充电中"
                    : status==BatteryManager.BATTERY_STATUS_FULL ? "已充满"
                    : status==BatteryManager.BATTERY_STATUS_DISCHARGING ? "放电中"
                    : status==BatteryManager.BATTERY_STATUS_NOT_CHARGING ? "未充电" : "状态未知";
            StringBuilder out=new StringBuilder(level>=0 && scale>0 && level<=scale
                    ? String.format(Locale.ROOT,"电量 %.1f%%",100d*level/scale) : "电量不可用");
            out.append(" · ").append(state);
            out.append("\n电池温度：").append(temperature==Integer.MIN_VALUE ? "不可用"
                    : String.format(Locale.ROOT,"%.1f℃",temperature/10d));
            out.append("\n电池电压：").append(voltage<=0 ? "不可用" : voltage+" mV");
            out.append("\n健康状态：").append(health(value.getIntExtra(BatteryManager.EXTRA_HEALTH,BatteryManager.BATTERY_HEALTH_UNKNOWN)));
            BatteryManager manager=(BatteryManager)context.getSystemService(Context.BATTERY_SERVICE);
            if (manager != null) {
                // Keep Long.MIN_VALUE: API 26's getIntProperty turns that sentinel into a false zero.
                long current=manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                long average=manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                long charge=manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                out.append("\n瞬时电流：").append(current==Long.MIN_VALUE ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.1f mA",current/1000d));
                out.append("\n平均电流：").append(average==Long.MIN_VALUE ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.1f mA",average/1000d));
                out.append("\n电池端功率估算：").append(current==Long.MIN_VALUE || voltage<=0 ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.3f W（电压 × 瞬时电流）",current/1000000d*voltage/1000d));
                out.append("\n剩余电荷：").append(charge==Long.MIN_VALUE || charge<0 ? "硬件未提供"
                        : String.format(Locale.ROOT,"%.1f mAh",charge/1000d));
                out.append("\n电流和功率正负号按系统报告；不是整机功耗或电池健康百分比。");
            } else out.append("\n电流、电荷及功率：电池服务不可用");
            return out.toString();
        } catch (RuntimeException e) { return "电池信息不可用："+e.getMessage(); }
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

    private static String readMemory(Context context,ActivityManager.MemoryInfo info) {
        try {
            ActivityManager manager=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager==null) return "内存服务不可用";
            manager.getMemoryInfo(info);
            if (info.totalMem<=0 || info.availMem<0 || info.availMem>info.totalMem) return "内存统计无效";
            return String.format(Locale.ROOT,"可用 %.2f GiB / 总计 %.2f GiB\n已使用 %.2f GiB（含系统及缓存）\n内存压力：%s",
                    info.availMem/1073741824d,info.totalMem/1073741824d,(info.totalMem-info.availMem)/1073741824d,
                    info.lowMemory ? "系统报告偏高" : "正常");
        } catch (RuntimeException e) { return "内存信息不可用："+e.getMessage(); }
    }
}

