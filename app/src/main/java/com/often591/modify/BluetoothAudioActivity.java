package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;

public final class BluetoothAudioActivity extends Activity {
    private static final java.util.regex.Pattern UNSAFE_LABEL=java.util.regex.Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final BluetoothReadWorker WORK = new BluetoothReadWorker();
    private final Handler main = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private TextView output;
    private final java.util.ArrayDeque<AudioSnapshot> readings=new java.util.ArrayDeque<>();
    private AudioSnapshot previous,baseline;
    private final AudioTimeline timeline=new AudioTimeline();
    private void timeline(){
        java.util.List<AudioTimeline.Span> data=timeline.spans();
        if(data.isEmpty()){Toast.makeText(this,R.string.depth_none,Toast.LENGTH_SHORT).show();return;}
        java.util.List<String> labels=new java.util.ArrayList<>();
        for(AudioTimeline.Span span:data){
            AudioSnapshot sample=span.first.sample;
            labels.add("× "+span.count+" · "+(span.end-span.first.at)+" ms"+
                (span.count<2?"":" · Δt̄ "+Math.round((span.end-span.first.at)/(double)(span.count-1))+" ms")+"\n"+
                (sample==null?getString(R.string.bt_unavailable):sample.toString()));
        }
        SearchPicker.show(this,R.string.depth_audio,labels,i->{
            AudioSnapshot sample=data.get(i).first.sample;
            android.app.AlertDialog.Builder b=new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.depth_audio).setMessage(getString(R.string.depth_audio_note)+"\n\n"+labels.get(i))
                .setPositiveButton(android.R.string.ok,null);
            if(sample!=null&&baseline!=null)b.setNeutralButton(R.string.bt_compare,(d,w)->compare(baseline,sample));
            b.show();
        });
    }
    private void compare(AudioSnapshot first,AudioSnapshot last){
        String message=getString(R.string.bt_unavailable);
        if(first!=null&&last!=null){
            String old=first.difference(last),now=last.difference(first);
            message=first.same(last)?getString(R.string.bt_equal):
                getString(R.string.bt_before)+" · "+first.time+"\n"+(old.isEmpty()?"—":old)
                +"\n\n"+getString(R.string.bt_after)+" · "+last.time+"\n"+(now.isEmpty()?"—":now);
        }
        final String report=message;
        new android.app.AlertDialog.Builder(this).setTitle(R.string.bt_compare)
            .setNeutralButton(android.R.string.copy,(d,w)->Desk.copyReport(this,getString(R.string.bt_compare),report))
            .setMessage(message).setPositiveButton(android.R.string.ok,null).show();
    }
    private void selectReadings(){
        java.util.List<AudioSnapshot> copy=new java.util.ArrayList<>(readings);
        if(copy.size()<2){Toast.makeText(this,R.string.audio_need_two,Toast.LENGTH_LONG).show();return;}
        java.util.Collections.reverse(copy);
        java.util.List<String> labels=new java.util.ArrayList<>();
        for(AudioSnapshot item:copy)labels.add(item.toString());
        SearchPicker.show(this,R.string.audio_choose_first,labels.subList(0,copy.size()-1),i->
            SearchPicker.show(this,R.string.audio_choose_last,labels.subList(i+1,copy.size()),j->
                compare(copy.get(i),copy.get(i+j+1))));
    }
    private TextView history;
    private TextView summary;
    private int interval,success,changed,unavailable;
    private void counts(){
        summary.setText(getString(R.string.session_bt_count,success,changed,unavailable));
    }
    private final Runnable periodic=new Runnable(){
        @Override public void run(){
            if(!visible||interval<=0)return;
            if(pending==null)schedule();
            main.postDelayed(this,interval*1000L);
        }
    };
    private FutureTask<Void> pending;
    private Runnable timeout;
    private boolean visible;
    private int generation;
    private final Runnable refresh = this::read;
    private final AudioDeviceCallback changes = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) { schedule(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) { schedule(); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        audio = getApplicationContext().getSystemService(AudioManager.class);
        LinearLayout page = Ui.page(this);
        Desk.top(this,page,getString(R.string.bt_title),null);
        Ui.text(page, getString(R.string.bt_note), 14).setTextColor(Ui.muted(this));
        output = Ui.text(page, getString(R.string.bt_loading), 16);
        output.setTextIsSelectable(true);
        Ui.button(page, getString(R.string.bt_refresh), v -> schedule());
        Desk.secondary(Ui.button(page,getString(R.string.audio_ports),v->ports()));
        summary=Ui.text(page,"",14);counts();
        Desk.secondary(Ui.button(page,getString(R.string.session_bt),v->{
            int[] periods={0,10,30,60};
            String[] labels=new String[periods.length];labels[0]=getString(R.string.session_manual);
            for(int i=1;i<labels.length;i++)labels[i]=getString(R.string.session_bt_rate,periods[i]);
            new android.app.AlertDialog.Builder(this).setTitle(R.string.session_bt)
                .setSingleChoiceItems(labels,java.util.Arrays.binarySearch(periods,interval),(d,i)->{
                    d.dismiss();interval=periods[i];main.removeCallbacks(periodic);
                    ((android.widget.Button)v).setText(getString(R.string.session_bt_setting,labels[i]));
                    if(interval>0)periodic.run();
                }).setNegativeButton(android.R.string.cancel,null).show();
        }));
        Ui.button(page, getString(R.string.bt_dev_options), v -> {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
            catch (RuntimeException e) {
                Toast.makeText(this, R.string.bt_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
        Ui.button(page, getString(R.string.bt_settings), v -> {
            try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
            catch (RuntimeException e) {
                Toast.makeText(this, R.string.bt_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
        Ui.section(page,getString(R.string.bt_history));
        Desk.secondary(Ui.button(page,getString(R.string.depth_audio),v->timeline()));
        Ui.text(page,getString(R.string.bt_log_tip),13);
        history=Ui.text(page,getString(R.string.bt_no_change),14);history.setTextIsSelectable(true);
        Desk.secondary(Ui.button(page,getString(R.string.bt_clear_log),v->{
            readings.clear();timeline.clear();previous=baseline=null;history.setText(R.string.bt_no_change);
            success=changed=unavailable=0;counts();
        }));
        Desk.secondary(Ui.button(page,getString(R.string.audio_mark),v->{
            AudioSnapshot value=previous;
            if(value==null){Toast.makeText(this,R.string.bt_unavailable,Toast.LENGTH_SHORT).show();return;}
            new android.app.AlertDialog.Builder(this).setTitle(R.string.audio_mark).setMessage(value.toString())
                .setPositiveButton(android.R.string.ok,(d,w)->{if(readings.contains(value))baseline=value;})
                .setNegativeButton(android.R.string.cancel,null).show();
        }));
        Desk.secondary(Ui.button(page,getString(R.string.bt_compare),v->compare(baseline,previous)));
        Desk.secondary(Ui.button(page,getString(R.string.audio_compare_any),v->selectReadings()));
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if(interval>0)main.postDelayed(periodic,interval*1000L);
        if (audio != null) {
            try { audio.registerAudioDeviceCallback(changes, main); }
            catch (RuntimeException ignored) { /* Manual refresh remains available. */ }
        }
        schedule();
    }

    @Override protected void onStop() {
        timeline.pause();
        visible = false;
        generation++;
        if (audio != null) {
            try { audio.unregisterAudioDeviceCallback(changes); }
            catch (RuntimeException ignored) { }
        }
        main.removeCallbacksAndMessages(null);
        cancelRead();
        super.onStop();
    }

    private void schedule() {
        if (!visible) return;
        if(android.os.Build.VERSION.SDK_INT>=29&&main.hasCallbacks(refresh))return;
        main.removeCallbacks(refresh);
        main.postDelayed(refresh, 150);
    }

    private void cancelRead() {
        if (timeout != null) main.removeCallbacks(timeout);
        timeout = null;
        WORK.cancel(pending);
        pending = null;
    }

    private void read() {
        if (!visible) return;
        final int id = ++generation;
        cancelRead();
        if(!getString(R.string.bt_loading).contentEquals(output.getText()))output.setText(R.string.bt_loading);
        try {
            pending = WORK.submit(() -> {
                String result;
                try { result = describe(); }
                catch (RuntimeException e) { result = getString(R.string.bt_unavailable); }
                String message = result;
                main.post(() -> {
                    // Never clear a newer request's timeout or publish a stale result.
                    if (!visible || generation != id) return;
                    if (timeout != null) main.removeCallbacks(timeout);
                    timeout = null;
                    pending = null;
                    output.setText(message);
                    if(message.equals(getString(R.string.bt_unavailable)))unavailable++;else success++;
                    AudioSnapshot reading=new AudioSnapshot(java.text.DateFormat.getTimeInstance().format(new java.util.Date()),message);
                    timeline.add(android.os.SystemClock.elapsedRealtime(),message.equals(getString(R.string.bt_unavailable))?null:reading);
                    if(!message.equals(getString(R.string.bt_unavailable))&&!reading.same(previous)){
                        if(previous!=null)changed++;
                        readings.addFirst(reading);
                        if(readings.size()>10)readings.removeLast();
                        if(previous!=null)history.setText(android.text.TextUtils.join("\n\n",readings));
                        if(baseline==null)baseline=reading;
                        previous=reading;
                    }
                    counts();
                });
            });
        } catch (RejectedExecutionException busy) {
            // Another Activity may own the only queued slot. Manual refresh is available.
            timeline.add(android.os.SystemClock.elapsedRealtime(),null);unavailable++;counts();
            output.setText(R.string.bt_timeout);
            return;
        }
        timeout = () -> {
            if (!visible || generation != id) return;
            generation++;
            cancelRead();
            timeline.add(android.os.SystemClock.elapsedRealtime(),null);unavailable++;counts();
            output.setText(R.string.bt_timeout);
        };
        main.postDelayed(timeout, 5000);
    }

    private void ports(){
        StringBuilder info=new StringBuilder(getString(R.string.audio_note));
        String unknown=getString(R.string.bt_unknown);
        try{
            AudioDeviceInfo[] output=audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            if(output.length==0)info.append("\n\n").append(unknown);
            for(AudioDeviceInfo device:output){
                String profile=BluetoothAudioPolicy.profile(device.getType());
                info.append("\n\n").append(device.getProductName()).append(" · ").append(profile==null?"type "+device.getType():profile)
                    .append("\n").append(getString(R.string.bt_rates,BluetoothAudioPolicy.values(device.getSampleRates(),unknown," Hz")))
                    .append("\n").append(getString(R.string.bt_channels,BluetoothAudioPolicy.values(device.getChannelCounts(),unknown,"")))
                    .append("\n").append(getString(R.string.audio_formats)).append("  ").append(BluetoothAudioPolicy.values(device.getEncodings(),unknown,""))
                    .append("\n").append(getString(R.string.audio_mask)).append("  ").append(BluetoothAudioPolicy.values(device.getChannelMasks(),unknown,""));
            }
        }catch(RuntimeException e){info.append("\n\n").append(getString(R.string.bt_unavailable));}
        new android.app.AlertDialog.Builder(this).setTitle(R.string.audio_ports).setMessage(info)
            .setPositiveButton(android.R.string.ok,null).show();
    }
    private String describe() {
        if (audio == null) return getString(R.string.bt_unavailable);
        StringBuilder out = new StringBuilder();
        String unknown = getString(R.string.bt_unknown);
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d == null) continue;
            String profile = BluetoothAudioPolicy.profile(d.getType());
            if (profile == null) continue;
            if ("ASHA".equals(profile)) profile = getString(R.string.bt_hearing);
            CharSequence name = d.getProductName();
            if (out.length() > 0) out.append("\n\n");
            out.append(profile);
            if (name != null && name.length() > 0) out.append(" · ").append(UNSAFE_LABEL.matcher(name.toString()).replaceAll(" "));
            out.append('\n').append(getString(R.string.bt_rates,
                    BluetoothAudioPolicy.values(d.getSampleRates(), unknown, " Hz")));
            out.append('\n').append(getString(R.string.bt_channels,
                    BluetoothAudioPolicy.values(d.getChannelCounts(), unknown, "")));
        }
        if (out.length() == 0) return getString(R.string.bt_empty);
        out.append("\n\n").append(getString(R.string.bt_codec_head)).append('\n').append(codecText());
        out.append("\n\n").append(getString(R.string.bt_codec_switch_note));
        return out.toString();
    }

    /** Runs on the read worker thread; read-only dumpsys through Shizuku. */
    private String codecText() {
        if (!Shell.ready()) return getString(R.string.bt_codec_need);
        Object session=Shell.connectionIdentity();
        Shell.Result dump = Shell.runNow("dumpsys", "bluetooth_manager");
        if(session==null||session!=Shell.connectionIdentity())return getString(R.string.bt_codec_need);
        if (!dump.ok) return getString(R.string.bt_codec_fail,getString(R.string.bt_unavailable));
        java.util.List<BluetoothCodecInfo> found = BluetoothCodecInfo.parse(dump.output);
        if (found.isEmpty()) return getString(R.string.bt_codec_none);
        String unknown = getString(R.string.bt_codec_unknown);
        StringBuilder sb = new StringBuilder();
        for (BluetoothCodecInfo c : found) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(getString(R.string.bt_codec_item, c.codec,
                    c.sampleRate > 0 ? getString(R.string.bt_rate_fmt, c.sampleRate) : unknown,
                    c.bits > 0 ? getString(R.string.bt_bits_fmt, c.bits) : unknown,
                    c.channels == 1 ? getString(R.string.bt_ch_mono) : c.channels == 2 ? getString(R.string.bt_ch_stereo) : unknown));
        }
        return sb.toString();
    }
    public void measurePage(com.often591.modify.PageStats p){
        int gaps=0,count=0;long max=0,total=0;
        for(AudioTimeline.Span span:timeline.spans()){
            if(span.first.sample==null){gaps+=span.count;continue;}
            count++;long t=span.end-span.first.at;total+=t;max=Math.max(max,t);
        }
        if(gaps+count==0)return;
        p.add(R.string.field_span,count);p.add(R.string.field_breaks,gaps);p.add(R.string.field_stable,max," ms");
        if(total>0)p.add("Σ",total," ms");
    }
}
