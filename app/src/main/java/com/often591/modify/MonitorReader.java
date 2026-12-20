package com.often591.modify;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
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
            return new MonitorLoop.Sample(batteryValid && percent!=null,battery,memory,null,percent);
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

    // DEVICE has a single worker. Read the sensors every time, reuse only identical display values.
    private long[] lastBattery;
    private String batteryLabel;
    private boolean batteryValid;
    private String readBattery(Context context) {
        batteryValid=false;
        try {
            Intent value=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if(value==null)return context.getString(R.string.read_bad);
            int level=value.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=value.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            int temp=value.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
            int mv=value.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);
            int status=value.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
            int health=value.getIntExtra(BatteryManager.EXTRA_HEALTH,BatteryManager.BATTERY_HEALTH_UNKNOWN);
            BatteryManager meter=context.getSystemService(BatteryManager.class);
            long now=Long.MIN_VALUE,avg=Long.MIN_VALUE,charge=Long.MIN_VALUE;
            if(meter!=null){
                now=meter.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                avg=meter.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                charge=meter.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            }
            long[] raw={level,scale,temp,mv,status,health,now,avg,charge};
            batteryValid=level>=0&&scale>0&&level<=scale;
            if(java.util.Arrays.equals(raw,lastBattery))return batteryLabel;
            String text=context.getString(R.string.read_cell)+"  "+PulseBoard.value(2,batteryValid?100d*level/scale:Double.NaN)
                +" · "+context.getString(status==BatteryManager.BATTERY_STATUS_CHARGING?R.string.read_charging:
                  status==BatteryManager.BATTERY_STATUS_FULL?R.string.read_full:
                  status==BatteryManager.BATTERY_STATUS_DISCHARGING?R.string.read_unplug:
                  status==BatteryManager.BATTERY_STATUS_NOT_CHARGING?R.string.read_idle:R.string.read_missing)
                +"\n"+context.getString(R.string.read_heat)+"  "+PulseBoard.value(3,temp==Integer.MIN_VALUE?Double.NaN:temp/10d)
                +"\n"+context.getString(R.string.read_voltage)+"  "+PulseBoard.value(13,mv>0&&mv<=30000?mv/1000d:Double.NaN)
                +"\n"+context.getString(R.string.read_health)+"  "+context.getString(healthLabel(health))
                +"\n"+context.getString(R.string.read_now)+"  "+current(now)
                +"\n"+context.getString(R.string.read_avg)+"  "+current(avg)
                +"\n"+context.getString(R.string.read_watts)+"  "+PulseBoard.value(14,BatteryWindow.watts(now,mv))
                +"\n"+context.getString(R.string.read_charge)+"  "+(charge<0||charge==Long.MAX_VALUE?"—":PulseBoard.number(charge/1000d)+" mAh")
                +"\n"+context.getString(R.string.read_sign);
            lastBattery=raw;batteryLabel=text;return text;
        }catch(RuntimeException e){batteryValid=false;return context.getString(R.string.read_bad);}
    }
    private static String current(long ua){
        return ua< -100000000||ua>100000000?"—":PulseBoard.value(12,ua/1000d);
    }
    private static int healthLabel(int health){
        switch(health){
            case BatteryManager.BATTERY_HEALTH_GOOD:return R.string.read_ok;
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:return R.string.read_overheat;
            case BatteryManager.BATTERY_HEALTH_COLD:return R.string.read_cold;
            case BatteryManager.BATTERY_HEALTH_DEAD:return R.string.read_dead;
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:return R.string.read_overvolt;
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:return R.string.read_fault;
            default:return R.string.read_missing;
        }
    }
    private static String gib(long bytes){
        long n=Math.round(bytes*100d/(1L<<30));
        return n/100+"."+(n%100<10?"0":"")+n%100+" GiB";
    }
    private static String readMemory(Context context,ActivityManager.MemoryInfo info) {
        try {
            context.getSystemService(ActivityManager.class).getMemoryInfo(info);
            if(info.totalMem<=0||info.availMem<0||info.availMem>info.totalMem)return context.getString(R.string.read_err);
            return context.getString(R.string.read_free)+"  "+gib(info.availMem)+" / "+context.getString(R.string.read_total)+" "+gib(info.totalMem)
                +"\n"+context.getString(R.string.read_used)+"  "+gib(info.totalMem-info.availMem)
                +"\n"+context.getString(R.string.read_pressure)+"  "+context.getString(info.lowMemory?R.string.read_high:R.string.read_ok);
        }catch(RuntimeException e){return context.getString(R.string.read_err);}
    }
}
