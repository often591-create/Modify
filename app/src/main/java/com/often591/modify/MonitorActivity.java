package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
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
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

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
    private long attemptedAt=Long.MIN_VALUE;
    private String attemptStamp;
    private String offlineReason,offlineText;
    private String attempt(long sampledAt){
        if(attemptedAt!=sampledAt){
            attemptStamp=S.get(R.string.mon_34)+time.format(new Date(sampledAt))+S.get(R.string.mon_36);
            attemptedAt=sampledAt;
        }
        return attemptStamp;
    }
    private final SimpleDateFormat time=new SimpleDateFormat("HH:mm:ss.SSS",Locale.ROOT);
    private final Runnable connection=this::connectionChanged;
    private MonitorLoop loop;
    private LiveTrend trend;
    private boolean resumedBefore;
    private AlertDialog guide;
    private TextView status,memory,detailBody,detailStatus;
    private ScrollView detailScroll;
    private AlertDialog detailDialog;
    private MonitorLoop.Topic detailTopic;
    private MonitorData.Cpu previous;
    private long previousCpuTime;
    private NetworkTraffic.Snapshot networkPrevious;
    private final NetworkTraffic.Window networkWindow = new NetworkTraffic.Window();
    private boolean active;
    private boolean paused;
    private int multiplier=1;
    private android.widget.Button pauseButton,sampleButton;
    private final EnumMap<MonitorLoop.Topic,TextView> headings=new EnumMap<>(MonitorLoop.Topic.class);
    private Object lastIdentity;
    private String pendingExport;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setTitle(getString(R.string.mon_0));
        LinearLayout box=Ui.page(this);
        Desk.top(this,box,getString(R.string.mon_0),v->{
            if(guide!=null)guide.dismiss();
            guide=new AlertDialog.Builder(this).setTitle(R.string.mon_1).setMessage(R.string.mon_2)
                    .setPositiveButton(android.R.string.ok,null).show();
        });
        if(getSharedPreferences("home",0).getBoolean("pro",false))
            Ui.button(box,getString(R.string.lab_title),v->Origin.open(this,v,new Intent(this,LabActivity.class)));
        multiplier=getSharedPreferences("monitor",MODE_PRIVATE).getInt("sampleRate",1);
        if(multiplier!=2&&multiplier!=5)multiplier=1;
        trend=LiveTrend.attachTo(box,multiplier);
        android.widget.CheckBox sourceColumn=new android.widget.CheckBox(this);
        sourceColumn.setTag("monitor.csv.source");
        sourceColumn.setText(R.string.trend_export_source);box.addView(sourceColumn);
        Ui.secondary(box,getString(R.string.sample_csv),v->{
            String csv=trend.csv(sourceColumn.isChecked());
            if(csv.isEmpty()){showMessage(getString(R.string.sample_csv),getString(R.string.power_wait));return;}
            export("CPU-RAM",csv,true);
        });
        Ui.text(box,getString(R.string.sample_description),13);
        status=Ui.text(box,S.get(R.string.mon_3),13);
        LinearLayout actions=Desk.line(this,true);box.addView(actions);
        android.widget.Button sample=Ui.button(actions,S.get(R.string.mon_4),v -> { if (loop != null) loop.refresh(); });
        sampleButton=sample;
        sample.setLayoutParams(Desk.flex());Desk.gap(actions,9);
        android.widget.Button save=Ui.secondary(actions,S.get(R.string.mon_5),v -> export(S.get(R.string.mon_0),snapshotAll()));
        save.setLayoutParams(Desk.flex());Desk.gap(box,12);
        LinearLayout controls=Desk.line(this,true);box.addView(controls);
        pauseButton=Ui.secondary(controls,getString(R.string.mon_pause),v->{
            paused=!paused;
            loop.stop();
            if(!paused){clearSamples();loop.start();}
            updateConnection();
        });
        pauseButton.setTag("monitor.pause");pauseButton.setLayoutParams(Desk.flex());
        Desk.gap(controls,9);
        android.widget.Button cadence=Ui.secondary(controls,getString(R.string.mon_speed),v->cadence());
        cadence.setLayoutParams(Desk.flex());Desk.gap(box,10);
        addCard(box,MonitorLoop.Topic.DEVICE,S.get(R.string.mon_6),1,S.get(R.string.mon_7));
        LinearLayout ram=Desk.staticPanel(box);
        Ui.text(ram,S.get(R.string.mon_8),18); memory=Ui.text(ram,S.get(R.string.mon_9),15);Desk.gap(box,12);
        memory.setTag("monitor.DEVICE.secondary");
        addCard(box,MonitorLoop.Topic.NETWORK,S.get(R.string.mon_network_title),1,S.get(R.string.mon_network_desc));
        addCard(box,MonitorLoop.Topic.CPU,S.get(R.string.mon_10),1,S.get(R.string.mon_11));
        addCard(box,MonitorLoop.Topic.FREQUENCY,S.get(R.string.mon_12),1,S.get(R.string.mon_13));
        addCard(box,MonitorLoop.Topic.THERMAL,S.get(R.string.mon_14),2,S.get(R.string.mon_15));
        addCard(box,MonitorLoop.Topic.PROCESSES,S.get(R.string.mon_16),2,S.get(R.string.mon_17));
        addCard(box,MonitorLoop.Topic.TOP,S.get(R.string.mon_18),2,S.get(R.string.mon_19));
        addCard(box,MonitorLoop.Topic.LOGS,S.get(R.string.mon_20),1,S.get(R.string.mon_21));
        addCard(box,MonitorLoop.Topic.POWER,S.get(R.string.mon_22),5,S.get(R.string.mon_23));
        loop=new MonitorLoop(DISPATCH,CLOCK,WORKERS,new MonitorReader(getApplicationContext()),this::sampled);
        loop.setMultiplier(multiplier);
    }
    private void cadence(){
        int[] choices={1,2,5};
        new AlertDialog.Builder(this).setTitle(R.string.mon_speed)
                .setSingleChoiceItems(getResources().getStringArray(R.array.mon_speeds),multiplier==1?0:multiplier==2?1:2,(d,i)->{
                    d.dismiss();
                    if(multiplier==choices[i])return;
                    multiplier=choices[i];getSharedPreferences("monitor",MODE_PRIVATE).edit().putInt("sampleRate",multiplier).apply();
                    loop.stop();loop.setMultiplier(multiplier);
                    for(MonitorLoop.Topic topic:MonitorLoop.Topic.values())
                        headings.get(topic).setText(S.get(R.string.mon_24,title(topic),topic.intervalMillis*multiplier/1000));
                    if(active&&!paused){clearSamples();loop.start();}
                }).setNegativeButton(android.R.string.cancel,null).show();
    }

    private void addCard(LinearLayout box,MonitorLoop.Topic topic,String title,int seconds,String explanation) {
        LinearLayout parent=box;box=Desk.staticPanel(parent);Desk.gap(parent,12);
        headings.put(topic,Ui.text(box,S.get(R.string.mon_24, title, seconds*multiplier),18)); Ui.text(box,explanation,13);
        TextView stamp=Ui.text(box,S.get(R.string.mon_25),12); stamp.setTag("monitor."+topic+".status");
        TextView text=Ui.text(box,S.get(R.string.mon_9),topic==MonitorLoop.Topic.DEVICE ? 15 : 13);
        text.setTag("monitor."+topic+".body");
        if (topic!=MonitorLoop.Topic.DEVICE) {
            text.setTypeface(Typeface.MONOSPACE);
            // Stable preview height prevents log/process updates moving the page underneath a finger.
            text.setMinLines(7); text.setMaxLines(7);
        }
        bodies.put(topic,text); statuses.put(topic,stamp);
        if (topic!=MonitorLoop.Topic.DEVICE) Ui.secondary(box,S.get(R.string.mon_26),v -> openDetail(topic));
    }

    @Override protected void onResume() {
        super.onResume(); active=true;
        Object identity=Shell.connectionIdentity();
        if(resumedBefore&&(!paused||lastIdentity!=identity))clearSamples();
        resumedBefore=true;
        lastIdentity=identity;
        Shell.listen(connection);
        updateConnection();
        if(!paused){
            if(status.isLaidOut())loop.start();
            else status.post(()->{if(active&&!paused&&!isFinishing()&&!isDestroyed())loop.start();});
        }
    }

    @Override protected void onPause() {
        active=false; loop.stop(); previous=null;networkPrevious=null; networkWindow.reset(); Shell.unlisten(connection); super.onPause();
    }

    @Override protected void onDestroy() {
        loop.stop(); Shell.unlisten(connection);
        if (detailDialog != null) detailDialog.dismiss();
        if(guide!=null)guide.dismiss();
        if(trend!=null)trend.closeInspection();
        super.onDestroy();
    }

    private void connectionChanged() {
        if (!active || isDestroyed() || isFinishing()) return;
        Object identity=Shell.connectionIdentity();
        if (identity!=lastIdentity) {
            // A connection change invalidates every old in-flight result and the CPU baseline.
            lastIdentity=identity; loop.stop(); clearSamples(); if(!paused)loop.start();
        }
        updateConnection();
    }

    private void updateConnection() {
        pauseButton.setText(paused?R.string.mon_resume:R.string.mon_pause);
        sampleButton.setEnabled(!paused);
        if(paused){status.setText(R.string.mon_hold);return;}
        status.setText(S.get(R.string.mon_27, Shell.connectionMessage(), (Shell.ready() ? "" : S.get(R.string.mon_28))));
    }

    private void clearSamples() {
        previous=null;previousCpuTime=0;networkPrevious=null; networkWindow.reset(); latest.clear(); offlineReason=null;
        trend.reset(MonitorLoop.Topic.CPU.intervalMillis*multiplier);
        String stamp=S.get(R.string.mon_25),placeholder=S.get(R.string.mon_9);
        for (MonitorLoop.Topic topic : MonitorLoop.Topic.values()) {
            TextView status=statuses.get(topic),body=bodies.get(topic);
            if(!stamp.contentEquals(status.getText()))status.setText(stamp);
            if(!placeholder.contentEquals(body.getText()))body.setText(placeholder);
        }
        if(!placeholder.contentEquals(memory.getText()))memory.setText(placeholder);
        updateDetail();
    }

    private void sampled(MonitorLoop.Topic topic,MonitorLoop.Sample sample,long sampledAt) {
        if (!active || isDestroyed() || isFinishing()) return;
        if (lastIdentity!=Shell.connectionIdentity()) { connectionChanged(); return; }
        boolean offline=topic!=MonitorLoop.Topic.DEVICE && topic!=MonitorLoop.Topic.NETWORK && lastIdentity==null;
        if(offline){
            // Every completed availability check gets an attempt time, never a measurement time.
            String reason=Shell.connectionMessage();
            if(!reason.equals(offlineReason)){
                offlineReason=reason;
                offlineText=S.get(R.string.mon_29,reason);
            }
            String check=sampledAt<=0?S.get(R.string.mon_32):attempt(sampledAt);
            setTextIfChanged(statuses.get(topic),check);
            setTextIfChanged(bodies.get(topic),offlineText);
            latest.put(topic,check+"\n\n"+offlineText);
            if(topic==detailTopic)updateDetail();
            return;
        }
        String text=sample.text;
        if(topic==MonitorLoop.Topic.NETWORK){
            networkWindow.add(sample.ok ? sample.network : null);
            if(sample.ok&&sample.network!=null) {
                StringBuilder report = new StringBuilder(NetworkTraffic.report(networkPrevious,sample.network));
                for (String name : sample.network.rows.keySet()) {
                    double[] a = networkWindow.metrics(name);
                    if (a != null) report.append("\n").append(name).append(" · ")
                            .append(getString(R.string.mon_window, (int)a[0], a[1], a[2]/1024, a[3]/1024,
                                    a[4]/1024, a[5]/1024)).append("\n");
                }
                text=report.toString();
            }
            networkPrevious=sample.ok?sample.network:null;
        }
        if(topic==MonitorLoop.Topic.DEVICE)trend.addRam(sample.ok?sample.memoryPercent:null,sampledAt);
        if (topic==MonitorLoop.Topic.CPU) {
            Double point=sample.ok?sample.systemCpuPercent:null;
            if (sample.ok && sample.cpu != null) {
                boolean adjacent=ReadingWindow.connects(previousCpuTime,sampledAt,topic.intervalMillis*multiplier);
                Double usage=MonitorData.usage(adjacent?previous:null,sample.cpu);point=usage;
                text=usage==null ? S.get(R.string.mon_30)
                        : String.format(Locale.ROOT,S.get(R.string.mon_31),usage);
            }
            int source=sample.ok&&sample.cpu!=null?1:point!=null?2:0;
            trend.addCpu(point,sampledAt,source);previous=sample.ok ? sample.cpu : null;
            previousCpuTime=sampledAt;
        }
        String stamp=sampledAt<=0 ? S.get(R.string.mon_32)
                : (sample.ok ? S.get(R.string.mon_33) : S.get(R.string.mon_34))+time.format(new Date(sampledAt))
                +(sample.ok ? S.get(R.string.mon_35) : S.get(R.string.mon_36));
        TextView badge=statuses.get(topic);if(!stamp.contentEquals(badge.getText()))badge.setText(stamp);
        String full=stamp+"\n\n"+text;
        if (topic==MonitorLoop.Topic.DEVICE) {
            setTextIfChanged(bodies.get(topic),text);
            setTextIfChanged(memory,sample.secondary==null ? S.get(R.string.mon_37) : sample.secondary);
            full+=S.get(R.string.mon_38, memory.getText());
        } else {
            String friendly=sample.ok ? MonitorSummary.of(topic,text) : null;
            TextView body=bodies.get(topic);
            if (friendly != null) {
                if(body.getMaxLines()!=12){body.setTypeface(Typeface.DEFAULT); body.setMinLines(1); body.setMaxLines(12);}
                setTextIfChanged(body,friendly);
            } else {
                if(body.getMaxLines()!=7){body.setTypeface(Typeface.MONOSPACE); body.setMinLines(7); body.setMaxLines(7);}
                setTextIfChanged(body,MonitorData.preview(text,6,topic==MonitorLoop.Topic.LOGS));
            }
        }
        latest.put(topic,full);
        if (topic==detailTopic) updateDetail();
    }

    private static void setTextIfChanged(TextView view,String value) {
        if (!android.text.TextUtils.equals(view.getText(),value)) view.setText(value);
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
        final AlertDialog dialog=new AlertDialog.Builder(this).setTitle(S.get(R.string.mon_39, title(topic)))
                .setView(content).setPositiveButton(S.get(R.string.mon_40),null)
                .setNeutralButton(S.get(R.string.mon_41),null).setNegativeButton(S.get(R.string.mon_42),null).create();
        detailDialog=dialog;
        dialog.setOnDismissListener(d -> {
            if (detailDialog!=dialog) return;
            detailDialog=null; detailTopic=null; detailBody=null; detailStatus=null; detailScroll=null;
        });
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                String text=latest.get(topic);
                if(text!=null)Desk.copyReport(this,title(topic),text);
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
        String value=separator<0 ? S.get(R.string.mon_25) : text.substring(separator+2);
        if (!detailBody.getText().toString().equals(value)) {
            int y=detailScroll.getScrollY(); ScrollView scroll=detailScroll;
            detailBody.setText(value); scroll.post(() -> scroll.scrollTo(0,y));
        }
    }

    private static String title(MonitorLoop.Topic topic) {
        switch (topic) {
            case DEVICE: return S.get(R.string.mon_44);
            case NETWORK: return S.get(R.string.mon_network_title);
            case CPU: return S.get(R.string.mon_10);
            case FREQUENCY: return S.get(R.string.mon_12);
            case THERMAL: return S.get(R.string.mon_14);
            case PROCESSES: return S.get(R.string.mon_16);
            case TOP: return S.get(R.string.mon_18);
            case LOGS: return S.get(R.string.mon_45);
            default: return S.get(R.string.mon_22);
        }
    }

    private String snapshotAll() {
        StringBuilder out=new StringBuilder(S.get(R.string.mon_46))
                .append(time.format(new Date())).append(S.get(R.string.mon_47));
        if(paused)out.append('\n').append(getString(R.string.mon_hold));
        out.append('\n').append(trend.summary()).append('\n');
        for (MonitorLoop.Topic topic : MonitorLoop.Topic.values())
            out.append("\n=== ").append(title(topic)).append(" ===\n")
                    .append(latest.containsKey(topic) ? latest.get(topic) : S.get(R.string.mon_48)).append('\n');
        return out.toString();
    }

    private void export(String title,String text) {
        export(title,text,false);
    }
    private void export(String title,String text,boolean csv) {
        pendingExport=text;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(csv?"text/csv":"text/plain")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Modify-"+title+(csv?".csv":".txt"));
        try { startActivityForResult(intent,EXPORT); }
        catch (RuntimeException e) { pendingExport=null; showMessage(S.get(R.string.mon_49),S.get(R.string.mon_50, e.getMessage())); }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=EXPORT) return;
        final String content=pendingExport; pendingExport=null;
        if (result!=RESULT_OK || data==null || data.getData()==null) return;
        if (content==null) { showMessage(S.get(R.string.mon_51),S.get(R.string.mon_52)); return; }
        final android.net.Uri destination=data.getData(); final Context context=getApplicationContext();
        Shell.background(() -> {
            String failure=null;
            try (OutputStream out=context.getContentResolver().openOutputStream(destination,"wt")) {
                if (out==null) throw new java.io.IOException(S.get(R.string.mon_53));
                out.write(content.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { failure=e.toString(); }
            final String error=failure;
            Shell.ui(() -> showMessage(error==null ? S.get(R.string.mon_54) : S.get(R.string.mon_55),error==null ? S.get(R.string.mon_56) : error));
        });
    }

    private void showMessage(String title,String message) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton(S.get(R.string.mon_57),null).show();
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(trend!=null)trend.measurePage(p);
    }
}
