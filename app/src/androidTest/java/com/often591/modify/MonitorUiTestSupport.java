package com.often591.modify;

import android.app.Activity;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.junit.Assert.*;

/** Observes the rendered production page; never replaces its backend or privilege service. */
final class MonitorUiTestSupport {
    private static final Pattern COMPLETED=Pattern.compile("(?:最近|Latest )[^0-9]*([0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3})");
    private MonitorUiTestSupport() {}

    static String text(Activity activity,MonitorLoop.Topic topic,String part) {
        String tag="monitor."+topic.name()+"."+part;
        View view=activity.getWindow().getDecorView().findViewWithTag(tag);
        assertNotNull("Missing monitor field "+tag,view);
        assertTrue("Monitor field is not text: "+tag,view instanceof TextView);
        return ((TextView)view).getText().toString();
    }

    static String snapshot(Activity activity) {
        StringBuilder output=new StringBuilder();
        for(MonitorLoop.Topic topic:MonitorLoop.Topic.values())
            output.append(topic).append(':').append(text(activity,topic,"status")).append('\n')
                    .append(text(activity,topic,"body")).append('\n');
        output.append(text(activity,MonitorLoop.Topic.DEVICE,"secondary"));
        return output.toString();
    }

    static void assertOrdinaryMetrics(Activity activity) {
        String battery=text(activity,MonitorLoop.Topic.DEVICE,"body");
        String memory=text(activity,MonitorLoop.Topic.DEVICE,"secondary");
        assertTrue("Battery level was not read: "+battery,battery.contains(activity.getString(R.string.read_cell))&&battery.contains("%"));
        assertTrue("Memory was not read: "+memory,memory.contains(activity.getString(R.string.read_total))&&memory.contains(activity.getString(R.string.read_free))&&memory.contains("GiB"));
        String network=text(activity,MonitorLoop.Topic.NETWORK,"body");
        if(android.net.TrafficStats.getTotalRxBytes()>=0&&android.net.TrafficStats.getTotalTxBytes()>=0)
            assertTrue("Available network counters were not rendered: "+network,network.contains("累计")&&(network.contains("TrafficStats")||network.contains("/proc/net/dev")));
        else assertFalse("Unknown counter must not be blank",network.trim().isEmpty());
    }

    static void awaitAutomaticUpdates(ActivityScenario<MonitorActivity> screen,int minimum,
                                      boolean realPrivilege,int timeoutSeconds)throws Exception {
        EnumMap<MonitorLoop.Topic,Set<String>> times=new EnumMap<>(MonitorLoop.Topic.class);
        for(MonitorLoop.Topic topic:MonitorLoop.Topic.values())times.put(topic,new HashSet<>());
        AtomicBoolean complete=new AtomicBoolean();
        long deadline=SystemClock.uptimeMillis()+timeoutSeconds*1000L;
        while(!complete.get()&&SystemClock.uptimeMillis()<deadline){
            screen.onActivity(activity->{
                boolean all=true;
                for(MonitorLoop.Topic topic:MonitorLoop.Topic.values()){
                    String status=text(activity,topic,"status"),body=text(activity,topic,"body");
                    Matcher match=COMPLETED.matcher(status);
                    // A deadline or busy-slot notice is not a completed read. An unsupported
                    // kernel/service is a real result and remains an explicit visible failure.
                    boolean finished=!body.contains("读取超时")&&!body.contains("线程忙")
                            &&!body.contains("前一次系统读取")&&!body.contains("已停止采样");
                    if(realPrivilege&&topic!=MonitorLoop.Topic.DEVICE)
                        finished=finished&&!body.contains("Shizuku 未")&&!body.contains("授权已")
                                &&!body.contains("恢复连接后")&&!body.contains("connection is back")&&!body.contains("正在检查并连接")
                                &&!body.contains("连接发生变化")&&!body.contains("已丢弃旧连接");
                    if(match.find()&&finished)times.get(topic).add(match.group(1));
                    all&=times.get(topic).size()>=minimum;
                }
                complete.set(all);
            });
            if(!complete.get())Thread.sleep(80);
        }
        if(!complete.get())screen.onActivity(activity->fail("Not every monitor topic updated automatically "+minimum
                +" times within "+timeoutSeconds+" seconds. Observed "+times+"\n"+snapshot(activity)));
        screen.onActivity(MonitorUiTestSupport::assertOrdinaryMetrics);
    }
}

