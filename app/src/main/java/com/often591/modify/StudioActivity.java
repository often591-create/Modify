package com.often591.modify;

import android.app.*;
import android.os.*;
import android.net.*;
import android.view.*;
import android.content.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import static com.often591.modify.Desk.*;

public final class StudioActivity extends Activity implements PulseBoard.Receiver {
    static final int OPEN=21,WRITE=22,IMPORT=23;
    LinearLayout page,content;
    SharedPreferences prefs;
    int tab;
    boolean resumed,dirty,paused;
    WorkflowView flows;
    private String pendingExport;
    private final List<double[]> history=new ArrayList<>();
    private final List<Long> times=new ArrayList<>();
    private TextView summary;
    private Button overlay;
    void refreshOverlay(){
        if(overlay==null)return;
        String caption=getString(FloatingMonitor.running?R.string.field_stop:R.string.field_overlay);
        if(!caption.contentEquals(overlay.getText()))overlay.setText(caption);
    }
    private int metric;
    private PulseBoard.Trend chart;
    private TextView[] cells;
    private String[] captions;
    private double[] lastValue;
    private double[] lastReference;
    private double[] baseline;
    private long baselineAt;
    private Button clearBaseline;

    // Retain bounded readings across rotation, never the window, views or process handles.
    private static final class Session {
        final List<Long> times;
        final List<double[]> rows;
        final double[] reference;
        final long at;
        final int selected;
        final boolean paused;
        Session(StudioActivity a){
            times=new ArrayList<>(a.times);rows=new ArrayList<>(a.history);
            reference=a.baseline;at=a.baselineAt;selected=a.metric;paused=a.paused;
        }
    }
    @Override public Object onRetainNonConfigurationInstance(){return new Session(this);}
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prefs=PulseBoard.prefs(this);
        page=Ui.page(this);flows=new WorkflowView(this);
        int requested=getIntent().getIntExtra("reportSlot",-1);
        if(state==null&&PlanService.valid(requested)){
            JSONObject plan=PlanService.get(this,requested);
            if(plan.has("rows")&&getIntent().getLongExtra("reportTime",-1L)==plan.optLong("time"))flows.detail=requested;
        }
        if(state!=null){
            tab=state.getInt("tab");dirty=state.getBoolean("dirty");
            flows.restore(state);pendingExport=state.getString("export");
        }
        Object last=getLastNonConfigurationInstance();
        if(last instanceof Session){
            Session snapshot=(Session)last;
            history.addAll(snapshot.rows);times.addAll(snapshot.times);
            baseline=snapshot.reference;baselineAt=snapshot.at;metric=snapshot.selected;paused=snapshot.paused;
        }
        draw();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putInt("tab",tab);out.putBoolean("dirty",dirty);
        flows.store(out);out.putString("export",pendingExport);
    }
    boolean watching(){return tab==1&&!paused;}
    @Override protected void onResume(){
        super.onResume();resumed=true;FloatingMonitor.listen(this);refreshOverlay();Shell.connect();
        if(tab==0&&!flows.editing)flows.observe();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==230)toast(PlanAlerts.enabled(this)?R.string.studio_saved:R.string.field_alerts_off);
    }
    @Override protected void onPause(){resumed=false;FloatingMonitor.unlisten(this);flows.stop();super.onPause();}
    @Override protected void onDestroy(){
        flows.stop();super.onDestroy();
    }
    @Override public void onBackPressed(){back();}
    void back(){
        if(flows.editing){flows.leave(()->draw());return;}
        if(tab==0&&flows.detail>=0){flows.detail=-1;draw();return;}
        if(dirty)setResult(RESULT_OK);
        finishAfterTransition();
    }
    void jump(String key){
        Intent data=new Intent().putExtra("launch",key);
        setResult(RESULT_OK,data);finishAfterTransition();
    }
    void draw(){
        flows.stop();page.removeAllViews();
        LinearLayout top=line(this,true);page.addView(top,lp(-1,-2));
        action(top,R.drawable.desk_back,getString(R.string.desk_home_back),v->back());
        top.addView(label(this,getString(R.string.studio_studio),23,ink(this),true),flex());
        action(top,R.drawable.desk_info,getString(R.string.studio_more),v->guide());
        gap(page,12);
        LinearLayout tabs=line(this,true);page.addView(tabs);surface(tabs,tint(this),16,false);pad(tabs,4,4);
        int[] titles={R.string.studio_flows,R.string.studio_live,R.string.studio_personal};
        for(int i=0;i<3;i++){
            int n=i;
            TextView t=label(this,getString(titles[i]),14,tab==i?blue(this):Ui.muted(this),tab==i);
            t.setTag("studio.tab."+i);t.setSelected(i==tab);
            t.setGravity(Gravity.CENTER);t.setMinHeight(dp(this,44));pad(t,3,9);
            if(tab==i)surface(t,paper(this),13,false);
            t.setOnClickListener(v->{
                if(tab==n)return;
                Runnable next=()->{tab=n;flows.detail=-1;draw();};
                if(flows.editing)flows.leave(next);else next.run();
            });
            tabs.addView(t,flex());
        }
        content=line(this,false);page.addView(content,lp(-1,-2));gap(content,15);
        if(tab==0)flows.draw();else if(tab==1)live();else personal();
        Motion.reveal(content,7,0);
        ((ScrollView)page.getParent()).scrollTo(0,0);
        if(resumed)PulseBoard.resume(this);
    }
    void toast(int id){Toast.makeText(this,id,Toast.LENGTH_LONG).show();}
    Button button(LinearLayout box,int title,Runnable click){
        Button b=Ui.button(box,getString(title),v->click.run());secondary(b);
        b.setTag("studio."+getResources().getResourceEntryName(title).replace("studio_",""));
        return b;
    }
    LinearLayout card(int title){
        LinearLayout p=panel(content);gap(content,12);
        if(title!=0){p.addView(label(this,getString(title),18,ink(this),true));gap(p,6);}
        return p;
    }
    void note(LinearLayout p,int id){
        TextView t=Ui.text(p,getString(id),14);t.setTextColor(Ui.muted(this));t.setLineSpacing(dp(this,2),1);gap(p,6);
    }
    void guide(){
        Module[] tools=Module.ALL;
        String[] names=new String[tools.length];
        for(int i=0;i<names.length;i++)names[i]=getString(tools[i].title)+" · "+getString(tools[i].note);
        SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(R.string.studio_more).setItems(names,(d,n)->{
            Module t=tools[n];
            SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(t.title).setMessage(t.description(this)+"\n\n"+getResources().getStringArray(R.array.path_tips)[t.ordinal()]+"\n\n"+
                getString(t.advanced?R.string.desk_pro_info:R.string.studio_starttip))
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.studio_launch,(x,y)->jump(t.name()))
                .setNeutralButton(R.string.studio_pin,(x,y)->{prefs.edit().putString("pin2",t.name()).apply();dirty=true;toast(R.string.studio_saved);}));
        }).setNegativeButton(android.R.string.cancel,null));
    }
    void check(LinearLayout p,int id,String key,boolean def){
        CheckBox b=new CheckBox(this);b.setText(id);b.setChecked(prefs.getBoolean(key,def));p.addView(b);
        b.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean(key,on).apply();dirty=true;
            if("float2".equals(key))PulseBoard.resume(this);
        });
    }
    void slider(LinearLayout p,int id,String key,int initial,int low,int high){
        String title=getString(id);
        int value=prefs.getInt(key,initial);
        TextView label=Ui.text(p,title+"  "+value+"%",15);
        SeekBar bar=new SeekBar(this);bar.setContentDescription(title);bar.setMax(high-low);bar.setProgress(value-low);
        p.addView(bar,lp(-1,dp(this,44)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar v,int n,boolean fromUser){
                if(!fromUser)return;
                String text=title+"  "+(low+n)+"%";label.setText(text);
                prefs.edit().putInt(key,low+n).apply();dirty=true;
            }
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });
    }
    void personal(){
        LinearLayout p=card(R.string.studio_top);
        check(p,R.string.studio_show,"device2",true);
        check(p,R.string.field_compact,"slim21",true);
        button(p,R.string.studio_pin,this::guide);
        button(p,R.string.studio_auto,()->{prefs.edit().remove("pin2").apply();dirty=true;toast(R.string.studio_saved);});
        note(p,R.string.studio_why);
        LinearLayout zoom=card(R.string.studio_chips);
        if(Build.VERSION.SDK_INT>=34){
            check(zoom,R.string.field_gesture,"follow21",true);
            note(zoom,R.string.field_gesture_help);
        }
        slider(zoom,R.string.studio_dur,"duration2",100,50,160);
        slider(zoom,R.string.studio_corner,"corner2",28,0,45);
        slider(zoom,R.string.studio_depth,"depth2",100,0,150);
        note(zoom,R.string.studio_tip);
        ZoomPicker preview=new ZoomPicker(zoom,null,ZoomMotion.current(this),()->Motion.speed(this));
        preview.enabled(prefs.getBoolean("origin",true));
        button(zoom,R.string.studio_apply,()->{
            if(preview.selection()>=0)prefs.edit().putInt("zoomStyle",preview.selection()).apply();
            dirty=true;preview.play();
        });
        button(zoom,R.string.studio_default,()->{
            prefs.edit().remove("duration2").remove("depth2").remove("corner2").remove("zoomStyle").apply();dirty=true;draw();
        });
        button(zoom,R.string.profile_title,()->ToolProfiles.show(this));
        LinearLayout backup=card(R.string.studio_config);note(backup,R.string.studio_scope);
        button(backup,R.string.studio_backup,()->{
            try{export("Modify-settings.json","application/json",StudioProfile.encode(prefs));}
            catch(Exception bad){toast(R.string.studio_failed);}
        });
        button(backup,R.string.studio_import,()->{
            try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),IMPORT);}
            catch(RuntimeException bad){toast(R.string.studio_failed);}
        });
        if(prefs.contains(StudioProfile.UNDO))button(backup,R.string.studio_rollback,()->confirm(prefs.getString(StudioProfile.UNDO,"")));
    }
    String settingValue(String value){
        if(value.equals("—"))return getString(R.string.field_fallback);
        if(value.equals("true"))return getString(R.string.field_on);
        if(value.equals("false"))return getString(R.string.field_off);
        Module tool=Module.byName(value);
        return tool==null?value:getString(tool.title);
    }
    String settingName(String k){
        String[] keys={"device2","slim21","float2","metrics2","cadence2","pin2","duration2","depth2","corner2","follow21","compact","stars","zoomStyle"};
        int[] names={R.string.studio_show,R.string.field_compact,R.string.studio_hud,R.string.studio_metrics,
            R.string.studio_clock,R.string.studio_pin,R.string.studio_dur,R.string.studio_depth,R.string.studio_corner,
            R.string.field_gesture,R.string.exp_dense,R.string.desk_stars,R.string.profile_title};
        for(int i=0;i<keys.length;i++)if(keys[i].equals(k))return getString(names[i]);
        return k;
    }
    void confirm(String raw){
        try{
            JSONObject data=StudioProfile.check(raw);
            StringBuilder changes=new StringBuilder(getString(R.string.studio_scope)).append("\n\n");
            JSONObject before=new JSONObject(StudioProfile.encode(prefs)).getJSONObject("values");
            Set<String> keys=new TreeSet<>();
            for(JSONObject o:new JSONObject[]{before,data})for(Iterator<String> it=o.keys();it.hasNext();)keys.add(it.next());
            int count=0;
            for(String k:keys){
                String old=before.optString(k,"—"),value=data.optString(k,"—");
                if(!old.equals(value)){count++;changes.append(settingName(k)).append("   ").append(settingValue(old)).append(" → ").append(settingValue(value)).append('\n');}
            }
            if(count==0){toast(R.string.depth_same);return;}
            new AlertDialog.Builder(this).setTitle(R.string.studio_confirm).setMessage(changes)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.studio_apply,(d,n)->{
                    try{
                        if(!StudioProfile.apply(prefs,raw))throw new IOException();
                        dirty=true;toast(R.string.studio_saved);recreate();
                    }catch(Exception bad){toast(R.string.studio_failed);}
                }).show();
        }catch(Exception bad){toast(R.string.studio_failed);}
    }
    void export(String name,String mime,String data){
        try{
            File out=new File(getCacheDir(),"report-"+UUID.randomUUID());
            try(FileOutputStream stream=new FileOutputStream(out)){stream.write(data.getBytes(StandardCharsets.UTF_8));}
            pendingExport=out.getName();
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime).putExtra(Intent.EXTRA_TITLE,name),WRITE);
        }catch(Exception bad){toast(R.string.studio_failed);}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==OPEN){if(result==RESULT_OK&&data!=null)flows.receive(data);return;}
        File cached=pendingExport==null?null:new File(getCacheDir(),pendingExport);pendingExport=null;
        if(result!=RESULT_OK||data==null||data.getData()==null){
            if(cached!=null)cached.delete();return;
        }
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){toast(R.string.studio_failed);return;}
        Shell.background(()->{
            try{
                if(request==IMPORT){
                    ByteArrayOutputStream sink=new ByteArrayOutputStream();
                    try(InputStream input=getContentResolver().openInputStream(uri)){
                        if(input==null)throw new IOException();
                        byte[] b=new byte[4096];int n;
                        while((n=input.read(b))!=-1){if(n==0||sink.size()+n>32768)throw new IOException();sink.write(b,0,n);}
                    }
                    String raw=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(sink.toByteArray())).toString();
                    Shell.ui(()->{if(!isDestroyed()&&!isFinishing())confirm(raw);});
                }else if(request==WRITE&&cached!=null){
                    try(FileInputStream input=new FileInputStream(cached);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        byte[] b=new byte[8192];int n;
                        while((n=input.read(b))>0)out.write(b,0,n);
                    }
                    try(FileInputStream original=new FileInputStream(cached);InputStream saved=getContentResolver().openInputStream(uri)){
                        if(saved==null||!FileIntegrity.read(original,()->false,n->{}).sameContent(FileIntegrity.read(saved,()->false,n->{})))throw new IOException();
                    }
                    Shell.ui(()->toast(R.string.studio_saved));
                }
            }catch(Exception bad){Shell.ui(()->toast(R.string.studio_failed));}
            finally{if(cached!=null)cached.delete();}
        });
    }
    void choosePreset(int mode){
        int bits,interval;
        switch(mode){
            case 0: bits=15;interval=2;break; // CPU, RAM, battery, battery temperature
            case 1: bits=0xf1;interval=0;break; // app CPU and frame timing
            case 2: bits=PulseBoard.DEFAULT;interval=0;break;
            default:return;
        }
        prefs.edit().putInt("metrics2",bits).putInt("cadence2",interval).apply();
        metric=mode==1?4:0;
        draw();
    }
    private void live(){
        int mask=prefs.getInt("metrics2",PulseBoard.DEFAULT);
        int pinned=prefs.getInt("chartPin",-1);
        if(pinned<0||pinned>=PulseBoard.LOCAL||(mask&(1<<pinned))==0)pinned=-1;
        if(pinned>=0)metric=pinned;
        if((mask&(1<<metric))==0)metric=Integer.numberOfTrailingZeros(mask);
        LinearLayout top=card(R.string.studio_chart);
        summary=Ui.text(top,"—",16);
        chart=new PulseBoard.Trend(this);top.addView(chart,lp(-1,dp(this,112)));
        for(double[] d:history)chart.add(d[metric]);
        cells=new TextView[PulseBoard.LABEL.length];
        captions=new String[cells.length];
        lastValue=new double[cells.length];
        Arrays.fill(lastValue,Double.NEGATIVE_INFINITY);
        lastReference=null;
        int pos=0;
        LinearLayout row=null;
        for(int index=0;index<cells.length;index++){
            int i=pinned<0||index>pinned?index:index==0?pinned:index-1;
            if((mask&(1<<i))==0)continue;
            if(pos++%2==0){row=line(this,true);top.addView(row);gap(top,6);}else gap(row,6);
            int n=i;captions[i]=Trust.source(this,i);
            TextView v=label(this,PulseBoard.LABEL[n]+"\n—",14,ink(this),true);
            pad(v,10,10);v.setTag("metric."+i);row.addView(v,flex());cells[n]=v;
            v.setOnClickListener(x->{metric=n;chart.values.clear();for(double[] d:history)chart.add(d[metric]);chart.invalidate();repaint();});
        }
        repaint();
        button(top,R.string.board_pin,()->{prefs.edit().putInt("chartPin",metric).apply();draw();});
        if(pinned>=0)button(top,R.string.board_clear,()->{prefs.edit().remove("chartPin").apply();draw();});
        button(top,paused?R.string.studio_resume:R.string.studio_pause,()->{paused=!paused;draw();});
        button(top,R.string.studio_baseline,()->{
            if(history.isEmpty()){toast(R.string.studio_nodata);return;}
            baseline=history.get(history.size()-1).clone();
            baselineAt=times.get(times.size()-1);
            clearBaseline.setVisibility(View.VISIBLE);
            repaint();
        });
        clearBaseline=button(top,R.string.live_clear_reference,()->{
            baseline=null;baselineAt=0;
            clearBaseline.setVisibility(View.GONE);
            repaint();
        });
        clearBaseline.setVisibility(baseline==null?View.GONE:View.VISIBLE);
        button(top,R.string.live_presets,()->{
            String[] modes=getResources().getStringArray(R.array.live_choices);
            new AlertDialog.Builder(this).setTitle(R.string.live_presets)
                .setItems(modes,(dialog,which)->choosePreset(which))
                .setNegativeButton(android.R.string.cancel,null).show();
        });
        button(top,R.string.studio_metrics,()->{
            boolean[] flags=new boolean[PulseBoard.LOCAL];
            for(int i=0;i<flags.length;i++)flags[i]=(mask&(1<<i))!=0;
            new AlertDialog.Builder(this).setTitle(R.string.studio_metrics)
                .setMultiChoiceItems(Arrays.copyOf(PulseBoard.LABEL,PulseBoard.LOCAL),flags,(d,i,on)->flags[i]=on)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    int next=0;for(int i=0;i<flags.length;i++)if(flags[i])next|=1<<i;
                    if(next==0){toast(R.string.studio_failed);return;}
                    prefs.edit().putInt("metrics2",next).apply();draw();
                }).show();
        });
        button(top,R.string.trace_review,()->TraceReview.show(this,times,history,mask,false));
        note(top,R.string.field_heat);
        button(top,R.string.studio_clock,()->new AlertDialog.Builder(this).setTitle(R.string.studio_clock)
            .setSingleChoiceItems(new String[]{"1 s","2 s","5 s"},prefs.getInt("cadence2",0),(d,n)->{
                d.dismiss();prefs.edit().putInt("cadence2",n).apply();draw();
            }).show());
        check(top,R.string.studio_hud,"float2",false);note(top,R.string.studio_hudnote);
        button(top,R.string.meter_setup,()->MeterSetup.show(this));
        button(top,R.string.hud_edit,()->HudOptions.show(this));
        note(top,R.string.meter_scope);
        note(top,R.string.trust_note);
        overlay=Ui.button(top,getString(R.string.field_overlay),v->{
            if(!FloatingMonitor.running&&getString(R.string.field_stop).contentEquals(((Button)v).getText())){
                refreshOverlay();return;
            }
            FloatingMonitor.offer(this);
        });
        overlay.setTag("monitor.external");refreshOverlay();
        button(top,R.string.trace_overlay,()->{
            TraceReview log=TraceReview.overlay;
            TraceReview.show(this,log.times,log.rows,14|FloatingMonitor.measuredMask|(prefs.getBoolean("pro",false)?256:0),true);
        });
        button(top,R.string.trace_clear,()->new AlertDialog.Builder(this)
            .setTitle(R.string.trace_clear).setMessage(R.string.trace_retention)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(dialog,id)->FloatingMonitor.clearTrace()).show());
        button(top,R.string.studio_devicesample,()->{
            if(history.isEmpty()){toast(R.string.studio_nodata);return;}
            StringBuilder csv=new StringBuilder("unix_ms");
            for(int k=0;k<PulseBoard.LABEL.length;k++)if((mask&(1<<k))!=0)csv.append(',').append(PulseBoard.LABEL[k]);
            csv.append("\r\n");
            for(int i=0;i<history.size();i++){
                csv.append(times.get(i));
                for(int k=0;k<PulseBoard.LABEL.length;k++)if((mask&(1<<k))!=0){
                    double v=history.get(i)[k];csv.append(',').append(Double.isFinite(v)?Double.toString(v):"");
                }
                csv.append("\r\n");
            }
            export("Modify-live.csv","text/csv",csv.toString());
        });
        secondary(Ui.button(top,"HTML · "+getString(R.string.studio_report),v->{
            if(history.isEmpty()){toast(R.string.studio_nodata);return;}
            export("Modify-live.html","text/html",MetricReport.html(times,history,mask,baseline,baselineAt,TraceReview.captions(this,mask)));
        }));
        LinearLayout advanced=card(R.string.studio_detail);
        note(advanced,R.string.studio_devicetip);
        Ui.text(advanced,Shell.connectionMessage(),13);
        button(advanced,R.string.fps_title,()->FrameProfiler.show(this));
        button(advanced,R.string.quick_lab,()->Origin.open(this,advanced,new Intent(this,LabActivity.class)));
        button(advanced,R.string.depth_bits,()->Origin.open(this,advanced,new Intent(this,DeveloperToolsActivity.class)));
        button(advanced,R.string.studio_snap,()->SystemReview.open(this));
        button(advanced,R.string.studio_audit,()->SystemReview.audit(this));
        button(advanced,R.string.studio_restore,()->jump("HISTORY"));
        button(advanced,R.string.studio_devices,()->jump("ADB_HOST"));
    }
    @Override public void sample(double[] data){
        refreshOverlay();
        if(!watching()||chart==null)return;
        if(data.length<PulseBoard.LABEL.length){
            int n=data.length;data=Arrays.copyOf(data,PulseBoard.LABEL.length);
            Arrays.fill(data,n,data.length,Double.NaN);
        }
        if(history.size()>=60){history.remove(0);times.remove(0);}
        history.add(data);times.add(System.currentTimeMillis());chart.add(data[metric]);repaint();
    }
    void repaint(){
        for(int i=0;i<cells.length;i++)if(cells[i]!=null){
            if(cells[i].isSelected()!=(i==metric)||cells[i].getBackground()==null){
                cells[i].setSelected(i==metric);surface(cells[i],i==metric?tint(this):canvas(this),12,i==metric);
                cells[i].setTextColor(i==metric?blue(this):ink(this));
            }
            double v=history.isEmpty()?Double.NaN:history.get(history.size()-1)[i];
            if(lastReference==baseline&&Double.compare(v,lastValue[i])==0)continue;
            lastValue[i]=v;
            String text=PulseBoard.LABEL[i]+"\n"+PulseBoard.value(i,v);
            String readingSource=captions[i];
            if(!readingSource.isEmpty())text+="\n"+readingSource;
            if(baseline!=null)text+="   Δ "+PulseBoard.number(v-baseline[i]);
            if(!text.contentEquals(cells[i].getText()))cells[i].setText(text);
        }
        lastReference=baseline;
        double min=Double.MAX_VALUE,max=-Double.MAX_VALUE,sum=0;int count=0;
        for(double[] d:history)if(Double.isFinite(d[metric])){
            min=Math.min(min,d[metric]);max=Math.max(max,d[metric]);sum+=d[metric];count++;
        }
        String text=PulseBoard.LABEL[metric]+"   ·   n "+count+"\n"+(count==0?getString(R.string.studio_nodata):
            "↓ "+PulseBoard.value(metric,min)+"   "+getString(R.string.studio_avg)+" "+PulseBoard.value(metric,sum/count)+"   ↑ "+PulseBoard.value(metric,max));
        String sourceNote=captions[metric];
        if(!sourceNote.isEmpty())text+="\n"+sourceNote;
        if(baseline!=null){
            double current=history.isEmpty()?Double.NaN:history.get(history.size()-1)[metric];
            text+="\n"+getString(R.string.live_since,android.text.format.DateFormat.getTimeFormat(this).format(new Date(baselineAt)),
                PulseBoard.value(metric,baseline[metric]),PulseBoard.value(metric,current));
        }
        if(!text.contentEquals(summary.getText())){
            summary.setText(text);chart.setContentDescription(text);
        }
    }
}