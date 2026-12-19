package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Uses this phone as an ADB host over USB. Every action is user-initiated; commands are never retried. */
public final class AdbHostActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final String ACTION_PERMISSION = "com.often591.modify.USB_PERMISSION";
    private static final String KEY_FILE = "adb_key.pk8";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private UsbManager usb;
    private LinearLayout deviceList;
    private TextView status, output, keyText;
    private String[] held;
    private final java.util.ArrayDeque<String> recent=new java.util.ArrayDeque<>();
    private int outputRevision;
    private boolean calculating;
    private void ordered(){
        if(calculating)return;
        java.util.List<String> values=new java.util.ArrayList<>(recent);
        if(values.size()<2){android.widget.Toast.makeText(this,R.string.depth_diff_limit,android.widget.Toast.LENGTH_LONG).show();return;}
        java.util.Collections.reverse(values);
        int token=outputRevision;
        java.util.List<String> labels=new java.util.ArrayList<>();
        for(String value:values)labels.add("#"+(labels.size()+1)+" · "+value.substring(0,value.indexOf('\n')));
        SearchPicker.show(this,R.string.depth_ordered,labels.subList(0,values.size()-1),a->{
            if(token!=outputRevision)return;
            SearchPicker.show(this,R.string.depth_ordered,labels.subList(a+1,values.size()),offset->{
                if(token!=outputRevision||calculating)return;
                int b=a+1+offset;
                calculating=true;
                Shell.background(()->{
                    String x=values.get(a),y=values.get(b);
                    String[] left=LineChanges.split(x.substring(x.indexOf('\n')+1));
                    String[] right=LineChanges.split(y.substring(y.indexOf('\n')+1));
                    OrderedDiff result=left==null||right==null?null:new OrderedDiff(left,right);
                    Shell.ui(()->{
                        calculating=false;
                        if(isFinishing()||isDestroyed()||token!=outputRevision)return;
                        String text="A "+labels.get(a)+"\nB "+labels.get(b)+"\n\n"+(result==null?getString(R.string.depth_diff_limit):
                            getString(R.string.console_diff,result.added,result.removed)+
                            "\nA "+left.length+" · B "+right.length+" · = "+(left.length-result.removed));
                        android.app.AlertDialog.Builder menu=new android.app.AlertDialog.Builder(this)
                            .setTitle(R.string.depth_ordered).setMessage(text).setNegativeButton(android.R.string.cancel,null);
                        if(result!=null&&!result.edits.isEmpty())menu.setPositiveButton(R.string.depth_changes,(d,w)->{
                            if(token!=outputRevision)return;
                            SearchPicker.show(this,R.string.depth_ordered,result.edits,i->{
                                if(token!=outputRevision)return;
                                android.app.AlertDialog detail=new android.app.AlertDialog.Builder(this)
                                    .setMessage(result.edits.get(i)).setPositiveButton(android.R.string.ok,null).create();
                                detail.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);detail.show();
                            });
                        });
                        menu.show();
                    });
                });
            });
        });
    }
    private void browseOutput(){
        java.util.List<String> copy=new java.util.ArrayList<>(recent);
        java.util.List<String> labels=new java.util.ArrayList<>();
        for(String value:copy)labels.add("#"+(labels.size()+1)+"  "+value.substring(0,value.indexOf('\n')));
        final int session=generation;
        SearchPicker.show(this,R.string.console_recent,labels,i->{
            if(session!=generation)return;
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.console_recent).setMessage(copy.get(i))
                .setPositiveButton(android.R.string.ok,null).create();
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            dialog.show();
        });
    }
    private void compareOutput(){
        String[] current=LineChanges.split(output.getText().toString());
        String message=getString(R.string.console_limit);
        if(current!=null){
            LineChanges delta=new LineChanges(held==null?current:held,current);
            message=getString(R.string.console_diff,delta.added,delta.removed)+"\n\n"+
                (held==null?getString(R.string.power_mark):String.join("\n",delta.preview));
        }
        android.app.AlertDialog.Builder menu=new android.app.AlertDialog.Builder(this).setTitle(R.string.console_hold)
                .setMessage(message).setNegativeButton(android.R.string.cancel,null);
        if(current!=null)menu.setPositiveButton(R.string.power_mark,(d,w)->held=current);
        if(held!=null)menu.setNeutralButton(R.string.power_mark_clear,(d,w)->held=null);
        android.app.AlertDialog dialog=menu.create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private EditText command, hostInput, portInput;
    private Button tcpip,park,sessions,endAll,summary,compare;
    private TextView target;
    private String endpoint="";
    private final java.util.Map<String,AdbClient> standby=new java.util.LinkedHashMap<>();
    private final java.util.Map<String,String> reports=new java.util.LinkedHashMap<>();
    private String address(){
        return hostInput.getText().toString().trim()+":"+AdbHostPolicy.port(portInput.getText().toString());
    }
    private boolean matchesTarget(){
        return client!=null&&(viaUsb?hostInput.length()==0&&portInput.length()==0:endpoint.equals(address()));
    }
    private void closeAll(){
        closeClient();
        for(AdbClient c:standby.values())io.execute(c::close);
        standby.clear();reports.clear();
    }
    private void parkCurrent(){
        if(client==null||viaUsb||busy||standby.size()>=2)return;
        standby.put(endpoint,client);client=null;closeClient();
        status.setText(R.string.field_standby);refresh();
    }
    private void activate(String key){
        if(busy||!standby.containsKey(key))return;
        AdbClient next=standby.remove(key);
        if(client!=null&&!viaUsb){standby.put(endpoint,client);client=null;}
        closeClient();
        int split=key.lastIndexOf(':');
        hostInput.setText(key.substring(0,split));portInput.setText(key.substring(split+1));
        client=next;endpoint=key;status.setText(getString(R.string.ad_connected,next.banner()));refresh();
    }
    private void chooseSession(){
        java.util.List<String> keys=new java.util.ArrayList<>(standby.keySet());
        SearchPicker.show(this,R.string.field_sessions,keys,i->{
            String k=keys.get(i);
            new AlertDialog.Builder(this).setTitle(k).setMessage(R.string.field_park_help)
                .setPositiveButton(R.string.field_available,(d,w)->activate(k))
                .setNeutralButton(R.string.ad_disconnect,(d,w)->{
                    AdbClient removed=standby.remove(k);if(removed!=null)io.execute(removed::close);refresh();
                }).setNegativeButton(android.R.string.cancel,null).show();
        });
    }
    private Button fleet;
    private void snapshots(boolean all){
        if(busy||client!=null&&!matchesTarget())return;
        java.util.Map<String,AdbClient> chosen=new java.util.LinkedHashMap<>();
        if(client!=null)chosen.put(endpoint,client);
        if(all)chosen.putAll(standby);
        if(chosen.isEmpty())return;
        final int token=generation;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(all?R.string.meter_fleet:R.string.field_capture)
            .setMessage(getString(R.string.meter_read)+"\n\n"+String.join("\n",chosen.keySet()))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->{
                if(token!=generation||busy||client!=null&&!matchesTarget())return;
                for(String key:chosen.keySet())
                    if(chosen.get(key)!=(endpoint.equals(key)?client:standby.get(key)))return;
                busy=true;status.setText(R.string.ad_running);refresh();
                io.execute(()->{
                    java.util.Map<String,String> done=new java.util.LinkedHashMap<>();
                    for(java.util.Map.Entry<String,AdbClient> item:chosen.entrySet()){
                        if(generation!=token)return;
                        String name=item.getKey();
                        String result;
                        try{
                            result=FleetReading.collect((command,limit,timeout)->{
                                if(token!=generation)throw new IOException("Cancelled");
                                return item.getValue().shell(command,limit,timeout);
                            });
                        }catch(IOException|RuntimeException failure){result=null;}
                        done.put(name,result);
                    }
                    runOnUiThread(()->{
                        if(isDestroyed()||isFinishing()||generation!=token)return;
                        busy=false;
                        java.util.List<String> visible=new java.util.ArrayList<>();
                        java.util.List<AdbClient> failed=new java.util.ArrayList<>();
                        String time=java.text.DateFormat.getDateTimeInstance().format(new java.util.Date());
                        for(String name:done.keySet()){
                            String result=done.get(name);
                            reports.remove(name);
                            if(result==null){
                                failed.add(chosen.get(name));
                                visible.add(name+" · "+getString(R.string.studio_failed));continue;
                            }
                            if(reports.size()>=12)reports.remove(reports.keySet().iterator().next());
                            String summary=name+" · "+time+"\n"+result;
                            reports.put(name,summary);visible.add(summary);
                        }
                        for(AdbClient lost:failed){
                            if(lost==client)closeClient();
                            else if(standby.values().remove(lost))io.execute(lost::close);
                        }
                        status.setText(getString(R.string.meter_done,done.size()-failed.size(),done.size()));
                        output.setText(String.join("\n\n",visible));refresh();
                    });
                });
            }).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void setupDevices(LinearLayout page){
        target=Ui.text(page,"",16);
        Ui.text(page,getString(R.string.field_park_help),13);
        park=Ui.button(page,getString(R.string.field_park),v->parkCurrent());
        sessions=Ui.button(page,getString(R.string.field_sessions),v->chooseSession());
        endAll=Ui.button(page,getString(R.string.field_endall),v->{closeAll();status.setText(R.string.ad_disconnected);refresh();});
        summary=Ui.button(page,getString(R.string.field_capture),v->snapshots(false));
        fleet=Ui.button(page,getString(R.string.meter_fleet),v->snapshots(true));
        Desk.secondary(fleet);
        compare=Ui.button(page,getString(R.string.field_compare),v->{
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.field_compare)
                .setMessage(String.join("\n\n",reports.values())).setPositiveButton(android.R.string.ok,null).create();
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        });
        for(Button b:new Button[]{park,sessions,endAll,summary,compare})Desk.secondary(b);
        android.text.TextWatcher watch=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int count){}
            public void onTextChanged(CharSequence s,int i,int n,int count){}
            public void afterTextChanged(android.text.Editable s){refresh();}
        };
        hostInput.addTextChangedListener(watch);portInput.addTextChangedListener(watch);
    }

    private Button run, disconnect;
    private volatile AdbClient client;
    private volatile boolean busy;
    private volatile boolean viaUsb;
    private volatile int generation;
    private UsbDevice activeDevice;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (ACTION_PERMISSION.equals(action)) {
                if (device == null) return;
                if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connect(device);
                else status.setText(R.string.ad_permission_denied);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (activeDevice!=null&&activeDevice.equals(device)) { closeClient(); status.setText(R.string.ad_detached); refresh(); }
                scan();
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) scan();
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        usb = (UsbManager) getSystemService(Context.USB_SERVICE);
        LinearLayout page = Ui.page(this);
        ToolFinder.bar(this,page,R.string.ad_title);
        Ui.text(page, getString(R.string.ad_note), 14).setTextColor(Ui.muted(this));
        keyText = Ui.text(page, "", 13);
        Ui.button(page, getString(R.string.ad_reset_key), v -> askResetKey());
        Ui.section(page, getString(R.string.ad_wifi_section));
        Ui.text(page, getString(R.string.ad_wifi_note), 13).setTextColor(Ui.muted(this));
        hostInput = new EditText(this); hostInput.setHint(R.string.ad_host_hint); hostInput.setSingleLine();
        hostInput.setInputType(android.text.InputType.TYPE_CLASS_PHONE); page.addView(hostInput);
        portInput = new EditText(this); portInput.setHint(R.string.ad_port_hint); portInput.setSingleLine();
        portInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); page.addView(portInput);
        AdbTargets.attach(this,page,hostInput,portInput);
        Ui.button(page, getString(R.string.ad_wifi_connect), v -> connectWifi());
        Ui.section(page, getString(R.string.ad_usb_section));
        deviceList = new LinearLayout(this); deviceList.setOrientation(LinearLayout.VERTICAL); page.addView(deviceList);
        Ui.button(page, getString(R.string.ad_scan), v -> scan());
        status = Ui.text(page, "", 14); status.setTextIsSelectable(true);
        command = new EditText(this); command.setHint(R.string.ad_cmd_hint); command.setSingleLine();
        command.setImeOptions(EditorInfo.IME_ACTION_DONE); page.addView(command);
        run = Ui.button(page, getString(R.string.ad_run), v -> execute(command.getText().toString().trim()));
        Ui.button(page, getString(R.string.ad_preset_model), v -> execute("getprop ro.product.model"));
        Ui.button(page, getString(R.string.ad_preset_android), v -> execute("getprop ro.build.version.release"));
        Ui.button(page, getString(R.string.ad_preset_battery), v -> execute("dumpsys battery"));
        tcpip = Ui.button(page, getString(R.string.ad_tcpip), v -> enableTcpip());
        disconnect = Ui.button(page, getString(R.string.ad_disconnect), v -> { closeClient(); status.setText(R.string.ad_disconnected); refresh(); });
        output = Ui.text(page, "", 13); output.setTextIsSelectable(true);
        Desk.secondary(Ui.button(page,getString(R.string.pick_console),v->{
            String[] lines=output.getText().toString().split("\n");
            java.util.List<String> numbered=new java.util.ArrayList<>();
            for(int i=0;i<lines.length;i++)if(!lines[i].isEmpty())numbered.add((i+1)+" · "+lines[i]);
            SearchPicker.show(this,R.string.pick_console,numbered,i->
                new android.app.AlertDialog.Builder(this).setTitle(R.string.pick_console)
                    .setMessage(numbered.get(i)).setPositiveButton(android.R.string.ok,null).show());
        }));
        Desk.secondary(Ui.button(page,getString(R.string.depth_ordered),v->ordered()));
        Desk.secondary(Ui.button(page,getString(R.string.console_recent),v->browseOutput()));
        Desk.secondary(Ui.button(page,getString(R.string.console_hold),v->compareOutput()));
        Desk.secondary(Ui.button(page,getString(R.string.console_clear),v->{
            if(busy)return;
            held=null;recent.clear();outputRevision++;
            command.setText("");output.setText("");hostInput.setText("");portInput.setText("");
            status.setText(R.string.console_cleared);
        }));
        setupDevices(page);
        // Browsing saved targets does not require a local ADB identity.
        if(new File(getFilesDir(),KEY_FILE).isFile())showKey();
        else{
            keyText.setText(R.string.ad_prepare_key);
            keyText.setMinHeight(Ui.dp(this,48));
            keyText.setGravity(android.view.Gravity.CENTER_VERTICAL);
            keyText.setOnClickListener(v->{v.setEnabled(false);showKey();});
        }
        refresh();
    }

    // Pre-33 registerReceiver has no export flag; the broadcast is addressed to this package only (setPackage).
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(ACTION_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, f);
        deviceList.post(initialScan);
    }
    private final Runnable initialScan=this::scan;

    @Override protected void onStop() {
        deviceList.removeCallbacks(initialScan);
        try { unregisterReceiver(receiver); } catch (RuntimeException ignored) { }
        super.onStop();
    }

    @Override protected void onDestroy() { closeAll(); io.shutdown(); super.onDestroy(); }

    private void closeClient() {
        AdbClient c = client; client = null; generation++;
        activeDevice=null;endpoint="";viaUsb=false;busy=false;if(output!=null)output.setText("");if(command!=null)command.setText("");recent.clear();held=null;outputRevision++;
        if (c != null) io.execute(c::close);
    }

    private String displayedTarget;
    private int displayedCount=-1;
    private boolean displayedMismatch;

    private void refresh() {
        boolean on = client != null;
        boolean match=matchesTarget();
        if(target!=null){
            String label=on?endpoint:"—";
            boolean mismatch=on&&!match;
            if(!label.equals(displayedTarget)||displayedMismatch!=mismatch){
                target.setText(getString(R.string.field_target,label,mismatch?"\n"+getString(R.string.field_switch):""));
                displayedTarget=label;
                displayedMismatch=mismatch;
            }
            if(displayedCount!=standby.size()){
                displayedCount=standby.size();
                sessions.setText(getString(R.string.field_count,getString(R.string.field_standby),displayedCount));
            }
            sessions.setEnabled(!busy&&!standby.isEmpty()&&!viaUsb);
            park.setEnabled(on&&!busy&&!viaUsb&&standby.size()<2);
            endAll.setEnabled(on||!standby.isEmpty()||!reports.isEmpty()||busy);
            fleet.setEnabled(!busy&&(!on||match)&&(on||!standby.isEmpty()));
            summary.setEnabled(match&&!busy);compare.setEnabled(!reports.isEmpty());
        }
        run.setEnabled(match && !busy); disconnect.setEnabled(on); tcpip.setEnabled(match && !busy && viaUsb);
    }

    private void scan() {
        deviceList.removeCallbacks(initialScan);
        deviceList.removeAllViews();
        if (usb == null || !getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_USB_HOST)) {
            Ui.text(deviceList, getString(R.string.ad_no_host), 14); return;
        }
        int count = 0;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (AdbUsbTransport.findAdb(d) == null) continue;
            count++;
            String name = d.getProductName() != null ? d.getProductName() : d.getDeviceName();
            String ids = String.format("%04x:%04x", d.getVendorId(), d.getProductId());
            Ui.button(deviceList, getString(R.string.ad_dev_item, name, ids), v -> choose(d));
        }
        if (count == 0) Ui.text(deviceList, getString(R.string.ad_no_usb), 14);
    }

    private void choose(UsbDevice device) {
        if(busy)return;
        if (usb.hasPermission(device)) { connect(device); return; }
        status.setText(R.string.ad_permission);
        Intent intent = new Intent(ACTION_PERMISSION).setPackage(getPackageName());
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0; // the system adds extras
        usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, flags));
    }

    private AdbKey key() throws Exception {
        File file = new File(getFilesDir(), KEY_FILE);
        if (file.isFile() && file.length() > 0 && file.length() < 8192) {
            byte[] bytes = new byte[(int) file.length()];
            try (FileInputStream in = new FileInputStream(file)) {
                int got = 0; while (got < bytes.length) { int n = in.read(bytes, got, bytes.length - got); if (n < 0) break; got += n; }
                if (got == bytes.length) { try { return AdbKey.fromPkcs8(bytes); } catch (java.security.GeneralSecurityException bad) { /* regenerate below */ } }
            }
        }
        AdbKey fresh = AdbKey.generate();
        File temp = new File(getFilesDir(), KEY_FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) { out.write(fresh.pkcs8()); out.getFD().sync(); }
        if (!temp.renameTo(file)) throw new IOException("cannot save key");
        return fresh;
    }

    private void displayFingerprint(String fp){
        String text=getString(R.string.ad_key,fp);
        runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            keyText.setEnabled(true);
            if(!"?".equals(fp)){
                keyText.setOnClickListener(null);
                keyText.setClickable(false);
            }
            if(!text.contentEquals(keyText.getText()))keyText.setText(text);
        });
    }

    private void showKey() {
        io.execute(() -> {
            String fp;
            try { fp = key().fingerprint(); } catch (Exception e) { fp = "?"; }
            displayFingerprint(fp);
        });
    }

    private void askResetKey() {
        new AlertDialog.Builder(this).setMessage(R.string.ad_reset_msg)
                .setPositiveButton(R.string.ad_reset_yes, (d, w) -> {
                    closeAll();refresh();
                    io.execute(() -> {
                        new File(getFilesDir(), KEY_FILE).delete();
                        runOnUiThread(() -> { if(isDestroyed())return;status.setText(R.string.ad_reset_done); refresh(); showKey(); });
                    });
                }).setNegativeButton(R.string.ad_cancel, null).show();
    }

    private void connect(UsbDevice device) {
        connectTarget(device,null,0);
    }

    private void connectWifi() {
        if(busy)return;
        String host = hostInput.getText().toString().trim();
        if (!AdbHostPolicy.isPrivate(host)) { status.setText(R.string.ad_bad_host); return; }
        int port = AdbHostPolicy.port(portInput.getText().toString());
        if (port < 0) { status.setText(R.string.ad_bad_port); return; }
        if(standby.containsKey(address())){
            if(viaUsb){status.setText(R.string.ad_disconnect);return;}
            activate(address());return;
        }
        connectTarget(null,host,port);
    }

    private void connectTarget(UsbDevice device,String host,int port){
        if(busy)return;
        closeClient();
        activeDevice=device;
        final int id=generation;
        busy=true;refresh();status.setText(R.string.ad_connecting);output.setText("");
        io.execute(()->{
            AdbClient made=null;
            boolean keyReady=false;
            String message;
            try {
                AdbKey identity=key();
                keyReady=true;
                displayFingerprint(identity.fingerprint());
                AdbTransport transport=device!=null?new AdbUsbTransport(usb,device):new AdbSocketTransport(host,port,5000);
                made=new AdbClient(transport,identity,"modify@"+Build.MODEL);
                made.connect(45_000);
                message=getString(R.string.ad_connected,made.banner());
            } catch(Exception failure){
                if(made!=null)made.close();
                made=null;
                AdbFailure reason=AdbFailure.classify(failure,device!=null,keyReady);
                String detail=failure.getMessage();
                message=(reason==AdbFailure.AUTH?getString(R.string.ad_not_authorized):
                        getString(R.string.ad_connect_fail,detail==null?failure.getClass().getSimpleName():detail))
                        +"\n"+getResources().getStringArray(R.array.ad_failure_steps)[reason.ordinal()];
            }
            final AdbClient result=made;
            final String text=message;
            runOnUiThread(()->{
                if(isDestroyed()||id!=generation){
                    if(result!=null)Shell.background(result::close);
                    return;
                }
                busy=false;
                if(result!=null){
                    endpoint=device==null?host+":"+port:"USB "+device.getDeviceName();
                    if(device!=null){hostInput.setText("");portInput.setText("");}
                }
                client=result;
                if(result==null)activeDevice=null;
                viaUsb=activeDevice!=null;
                status.setText(text);refresh();
            });
        });
    }

    private void enableTcpip() {
        AdbClient c = client;
        if (c == null || !viaUsb || busy || !matchesTarget()) return;
        busy = true; refresh(); status.setText(R.string.ad_running);
        final int id = generation;
        io.execute(() -> {
            String text;
            try { text = getString(R.string.ad_tcpip_done, c.service("tcpip:5555", 4096, 10_000).trim()); }
            catch (IOException e) { text = getString(R.string.ad_cmd_fail, String.valueOf(e.getMessage())); }
            final String shown = text;
            runOnUiThread(() -> {
                if (isDestroyed() || id != generation) return;
                busy = false;
                closeClient(); status.setText(shown); refresh();
            });
        });
    }

    private void execute(String cmd) {
        AdbClient c = client;
        if (c == null) { status.setText(R.string.ad_not_connected); return; }
        if(!matchesTarget()){status.setText(R.string.field_switch);return;}
        if (cmd.isEmpty() || busy) return;
        final long start=android.os.SystemClock.elapsedRealtime();
        busy = true; refresh(); status.setText(R.string.ad_running);
        final int id = generation;
        io.execute(() -> {
            String text; boolean failed = false;
            try { text = c.shell(cmd, 256 * 1024, 30_000); if (text.isEmpty()) text = getString(R.string.ad_output_empty); }
            catch (IOException e) { text = getString(R.string.ad_cmd_fail, String.valueOf(e.getMessage())); failed = true; }
            final String shown = text; final boolean lost = failed;
            runOnUiThread(() -> {
                if (isDestroyed() || id != generation) return;
                busy = false;
                if (lost) { closeClient(); status.setText(shown); output.setText(""); }
                else {
                    String info=java.text.DateFormat.getTimeInstance().format(new java.util.Date())+" · "+
                        (android.os.SystemClock.elapsedRealtime()-start)+" ms · "+shown.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+" B";
                    status.setText(info);output.setText(shown);
                    recent.addFirst(info+"\n"+shown);
                    if(recent.size()>5)recent.removeLast();
                }
                refresh();
            });
        });
    }
    public void measurePage(com.often591.modify.PageStats p){
        p.add(R.string.studio_devices,getSharedPreferences("adbTargets",0).getAll().size());
        p.add(R.string.field_standby,standby.size());p.add(R.string.field_active,client==null?0:1);
        p.add(R.string.field_report,reports.size());
    }
}
