package com.often591.modify;

import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
import android.view.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static com.often591.modify.Desk.*;
import static com.often591.modify.LabRun.fmt;

public final class LabActivity extends Activity {
    @Override protected void attachBaseContext(Context c){super.attachBaseContext(Appearance.wrap(c));}
    private static final int SAVE=84;
    private static final int REPLAY=85,COMPARE=86;
    private Button replay,compare;
    private boolean imported,reading;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable tick=this::capture;
    private final int[] intervals={1000,2000,5000,10000};
    private final double[] levels={80,80,40,4200,500,2000,1024,1024,3};
    private LabRun run;
    private LabProbe probe;
    private long origin=-1;
    private SeekBar cursor;
    private LabRun inspected;
    private TextView point;
    private Spinner metric,rate;
    private TextView latest,summary,threshold,status;
    private LabChart chart;
    private Button toggle,split,review,save;
    private CheckBox high;
    private String[] names;
    private int column=1;
    private String pending;
    private boolean writing;
    private static final class Retained {
        LabRun data;int column;double[] levels;String pending;boolean imported;long origin;
    }
    @Override public Object onRetainNonConfigurationInstance(){
        Retained r=new Retained();r.data=run;r.column=column;r.levels=levels.clone();r.pending=pending;r.imported=imported;r.origin=origin;return r;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);requestWindowFeature(Window.FEATURE_NO_TITLE);
        if(getLastNonConfigurationInstance() instanceof Retained){
            Retained r=(Retained)getLastNonConfigurationInstance();
            imported=r.imported;
            origin=r.origin;
            run=r.data;column=r.column;System.arraycopy(r.levels,0,levels,0,levels.length);pending=r.pending;
        }
        names=getResources().getStringArray(R.array.lab_names);
        LinearLayout page=Ui.page(this);
        top(this,page,getString(R.string.lab_title),v->new AlertDialog.Builder(this)
            .setTitle(R.string.lab_title).setMessage(R.string.lab_help).setPositiveButton(android.R.string.ok,null).show());
        LinearLayout card=panel(page);
        Desk.secondary(Ui.button(card,getString(R.string.sensor_title),v->startActivity(new Intent(this,SensorScopeActivity.class))));
        Ui.text(card,getString(R.string.lab_note),13);
        LinearLayout row=line(this,true);card.addView(row);
        row.addView(label(this,getString(R.string.lab_every),14,ink(this),true),flex());
        rate=new Spinner(this);row.addView(rate);
        rate.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"1 s","2 s","5 s","10 s"}));
        rate.setSelection(getPreferences(0).getInt("cadence",0));
        LinearLayout actions=line(this,true);card.addView(actions);
        toggle=Ui.button(actions,getString(R.string.lab_start),v->{
            if(probe!=null)stop();
            else if(run==null||run.rows.isEmpty())start();
            else new AlertDialog.Builder(this).setMessage(R.string.lab_replace)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->start()).show();
        });
        toggle.setLayoutParams(flex());toggle.setTag("lab.start");gap(actions,8);
        split=Ui.button(actions,getString(R.string.lab_b),v->{
            if(canSplit()){
                stop();run.phase=1;probe=new LabProbe(this,origin);
                for(int i=0;i<intervals.length;i++)if(intervals[i]==run.interval)rate.setSelection(i);
                main.postDelayed(tick,run.interval);render();Motion.reveal(chart,5,0);
            }else render();
        });
        split.setLayoutParams(flex());secondary(split);split.setTag("lab.split");
        status=Ui.text(card,"",13);status.setTag("lab.status");
        gap(page,12);LinearLayout graph=panel(page);
        metric=new Spinner(this);graph.addView(metric,lp(-1,-2));
        String[] options=names.clone();
        for(int i=0;i<options.length;i++)options[i]+="  ·  "+LabRun.UNITS[i];
        metric.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));
        metric.setSelection(column);metric.setTag("lab.metric");
        latest=Ui.text(graph,"",20);latest.setTextColor(blue(this));
        chart=new LabChart(this);graph.addView(chart,lp(-1,dp(this,162)));
        cursor=new SeekBar(this);cursor.setTag("lab.cursor");cursor.setContentDescription(getString(R.string.lab_cursor));
        graph.addView(cursor,lp(-1,dp(this,44)));point=Ui.text(graph,"",14);
        cursor.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int n,boolean user){if(user)showPoint(n);}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        threshold=Ui.button(graph,"",v->threshold());secondary((Button)threshold);
        summary=Ui.text(graph,"",14);summary.setTextIsSelectable(true);
        high=new CheckBox(this);high.setText(R.string.lab_above);graph.addView(high);
        review=Ui.button(graph,getString(R.string.lab_review),v->inspect());secondary(review);
        save=Ui.button(graph,getString(R.string.lab_export),v->export());save.setTag("lab.csv");
        Ui.text(graph,getString(R.string.lab_pause_hint),13);
        replay=Ui.button(graph,getString(R.string.lab_import),v->openCsv(REPLAY));secondary(replay);
        compare=Ui.button(graph,getString(R.string.lab_compare),v->openCsv(COMPARE));secondary(compare);
        Ui.text(page,getString(R.string.lab_help),13);
        FrameProfiler.button(this,page);
        metric.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int i,long id){column=i;render();Motion.reveal(chart,6,0);}
        });
        render();Motion.rows(page);
    }
    private void threshold(){
        EditText input=new EditText(this);input.setSingleLine();
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        String value=Double.toString(levels[column]);input.setText(value);input.selectAll();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(names[column]+" · "+LabRun.UNITS[column])
            .setView(input).setPositiveButton(android.R.string.ok,null).setNegativeButton(android.R.string.cancel,null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                double val=Double.parseDouble(input.getText().toString().replace(',','.'));
                if(!Double.isFinite(val)||Math.abs(val)>1e10)throw new NumberFormatException();
                levels[column]=val;dialog.dismiss();render();
            }catch(NumberFormatException invalid){input.setError(getString(R.string.lab_limit));}
        });
    }
    private void start(){
        if(probe!=null||isFinishing()||isDestroyed()||reading)return;
        imported=false;
        int i=Math.max(0,rate.getSelectedItemPosition());getPreferences(0).edit().putInt("cadence",i).apply();
        origin=SystemClock.elapsedRealtime();
        run=new LabRun(System.currentTimeMillis(),intervals[i]);probe=new LabProbe(this,origin);render();capture();
    }
    private void stop(){
        main.removeCallbacks(tick);
        if(probe!=null)probe.cancelled.set(true);
        probe=null;render();
    }
    @Override protected void onPause(){stop();super.onPause();}
    private void capture(){
        LabProbe job=probe;
        if(job==null)return;
        int phase=run.phase;
        long start=SystemClock.elapsedRealtime();
        Shell.background(()->{
            LabRun.Row value=null;
            try{value=job.read(phase);}catch(RuntimeException ignored){}
            LabRun.Row data=value;
            main.post(()->{
                if(probe!=job||isDestroyed()||isFinishing())return;
                if(data==null){stop();notice(R.string.lab_failed);return;}
                if(phase==run.phase)run.append(data);
                if(run.rows.size()>=LabRun.LIMIT){stop();return;}
                render();
                main.postDelayed(tick,Math.max(100,run.interval-(SystemClock.elapsedRealtime()-start)));
            });
        });
    }
    private boolean canSplit(){
        return !reading&&!imported&&origin>=0&&run!=null&&run.phase==0&&!run.rows.isEmpty()
            &&run.rows.size()<LabRun.LIMIT&&SystemClock.elapsedRealtime()-origin<=86400000L;
    }
    private void showPoint(int n){
        if(run==null||n<0||n>=run.rows.size())return;
        LabRun.Row row=run.rows.get(n);
        String text=(row.phase==0?"A":"B")+" · #"+(n+1)+" · "+fmt(row.ms/1000d)+" s · "+fmt(row.values[column])+" "+LabRun.UNITS[column];
        point.setText(text);chart.cursor(n);
    }
    private void render(){
        boolean running=probe!=null,has=run!=null&&!run.rows.isEmpty();
        boolean inspect=has&&!running;
        cursor.setVisibility(inspect?View.VISIBLE:View.GONE);point.setVisibility(cursor.getVisibility());
        if(inspect){
            int end=run.rows.size()-1;
            if(cursor.getMax()!=end||inspected!=run){
                cursor.setMax(end);cursor.setProgress(end);inspected=run;
            }
            showPoint(cursor.getProgress());
        }else{inspected=null;chart.cursor(-1);}
        toggle.setText(running?R.string.lab_stop:R.string.lab_start);rate.setEnabled(!running);
        split.setEnabled(canSplit());review.setEnabled(has);
        save.setEnabled(has&&!running&&pending==null&&!writing);
        toggle.setEnabled(!reading);replay.setEnabled(!running&&!reading);
        compare.setEnabled(has&&!running&&!reading);
        String boundary=getString(R.string.lab_limit)+" ≥ "+fmt(levels[column])+" "+LabRun.UNITS[column];
        threshold.setText(boundary);
        chart.display(run,column,levels[column]);
        if(!has){latest.setText("—");summary.setText("");status.setText(running?"A · …":"0 / "+LabRun.LIMIT);return;}
        LabRun.Row row=run.rows.get(run.rows.size()-1);
        String clock=(run.phase==0?"A":"B")+"  ·  "+run.rows.size()+" / "+LabRun.LIMIT+"  ·  "+fmt(row.ms/1000d)+" s";
        if(imported)clock=getString(R.string.lab_source)+"  ·  "+describe(run)+"\n"+clock;
        status.setText(clock);
        String reading=getString(R.string.lab_latest)+"  "+fmt(row.values[column])+" "+LabRun.UNITS[column];
        latest.setText(reading);
        StringBuilder out=new StringBuilder();
        double baseline=Double.NaN;
        for(int p=0;p<=run.phase;p++){
            LabRun.Stats s=new LabRun.Stats(run.rows,column,p,levels[column]);
            out.append(p==0?"A   ":"\n\nB   ").append(getString(R.string.lab_stats,s.count,s.missing,s.above,
                fmt(s.mean),fmt(s.median),fmt(s.p95),fmt(s.min),fmt(s.max)));
            if(p==0)baseline=s.mean;
            else out.append("\n\n").append(getString(R.string.lab_delta)).append("   ").append(fmt(s.mean-baseline)).append(' ').append(LabRun.UNITS[column]);
        }
        if(column==0){
            int sources=0;for(LabRun.Row r:run.rows)sources|=r.source;
            if(sources!=0)out.append("\n").append(sources==3?getString(R.string.lab_cpu):sources==1?"proc":"cpuinfo");
        }
        summary.setText(out);chart.setContentDescription(names[column]+" "+reading+" "+out);
    }
    private void inspect(){
        List<String> labels=new ArrayList<>(),details=new ArrayList<>();
        for(int i=run.rows.size()-1;i>=0;i--){
            LabRun.Row row=run.rows.get(i);
            if(high.isChecked()&&!(row.values[column]>=levels[column]))continue;
            String name=(row.phase==0?"A":"B")+" · #"+(i+1)+" · "+fmt(row.ms/1000d)+" s";
            labels.add(name+"\n"+names[column]+"  "+fmt(row.values[column])+" "+LabRun.UNITS[column]);
            StringBuilder text=new StringBuilder(name);
            for(int k=0;k<names.length;k++)text.append('\n').append(names[k]).append("  ").append(fmt(row.values[k])).append(' ').append(LabRun.UNITS[k]);
            if(row.source!=0)text.append("\nCPU · ").append(row.source==1?"proc":"cpuinfo");
            details.add(text.toString());
        }
        if(labels.isEmpty()){notice(R.string.lab_empty);return;}
        SearchPicker.show(this,R.string.lab_review,labels,i->new AlertDialog.Builder(this).setTitle(R.string.lab_review)
            .setMessage(details.get(i)).setPositiveButton(android.R.string.ok,null).show());
    }
    private void notice(int id){Toast.makeText(this,id,Toast.LENGTH_LONG).show();}
    private void openCsv(int request){
        try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*"),request);}catch(RuntimeException error){notice(R.string.lab_bad);}
    }
    private String describe(LabRun data){
        return java.text.DateFormat.getDateTimeInstance().format(new Date(data.started))+"  ·  "+data.interval+" ms";
    }
    private void compareTo(LabRun other){
        if(run==null){notice(R.string.lab_bad);return;}
        LinearLayout panel=line(this,false);pad(panel,16,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        Ui.text(panel,getString(R.string.lab_compare_note),14);
        Ui.text(panel,describe(run)+"\n→ "+describe(other),15);
        for(int i=0;i<names.length;i++){
            LabRun.Stats a=new LabRun.Stats(run.rows,i,-1,levels[i]),b=new LabRun.Stats(other.rows,i,-1,levels[i]);
            String text=names[i]+"  ·  "+LabRun.UNITS[i]+"\n"+getString(R.string.lab_average)+"  "+fmt(a.mean)+" → "+fmt(b.mean)+
                "  (Δ "+fmt(b.mean-a.mean)+")\nP95  "+fmt(a.p95)+" → "+fmt(b.p95)+"\nn  "+a.count+" → "+b.count;
            Ui.text(panel,text,15).setTextIsSelectable(true);
        }
        new AlertDialog.Builder(this).setTitle(R.string.lab_compare).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
        Motion.rows(panel);
    }
    private void loadCsv(android.net.Uri uri,int request){
        if(uri==null||!"content".equals(uri.getScheme())){notice(R.string.lab_bad);return;}
        reading=true;render();
        Shell.background(()->{
            LabRun data=null;
            try(InputStream stream=getContentResolver().openInputStream(uri)){data=LabCsv.read(stream);}
            catch(Exception invalid){data=null;}
            LabRun result=data;
            main.post(()->{
                if(isDestroyed()||isFinishing())return;
                reading=false;render();
                if(result==null){notice(R.string.lab_bad);return;}
                if(request==COMPARE){compareTo(result);return;}
                Runnable accept=()->{run=result;imported=true;render();Motion.reveal(chart,6,0);};
                if(run==null||run.rows.isEmpty())accept.run();
                else new AlertDialog.Builder(this).setTitle(R.string.lab_use).setMessage(describe(result))
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.lab_choice,(d,w)->accept.run()).show();
            });
        });
    }
    private void export(){
        pending=run.csv();
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/csv").putExtra(Intent.EXTRA_TITLE,"Modify-Lab-"+run.started+".csv"),SAVE);}
        catch(RuntimeException e){pending=null;notice(R.string.lab_failed);render();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==REPLAY||request==COMPARE){
            if(result==RESULT_OK)loadCsv(data==null?null:data.getData(),request);
            return;
        }
        if(request!=SAVE)return;
        String csv=pending;pending=null;render();
        if(result!=RESULT_OK)return;
        if(csv==null||data==null||data.getData()==null||!"content".equals(data.getData().getScheme())){notice(R.string.lab_failed);return;}
        writing=true;render();
        Shell.background(()->{
            boolean ok=false;
            try{
                try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(out==null)throw new IOException();
                    out.write(csv.getBytes(StandardCharsets.UTF_8));
                }
                ok=true;
            }catch(Exception ignored){}
            int message=ok?R.string.lab_saved:R.string.lab_failed;
            main.post(()->{if(!isDestroyed()&&!isFinishing()){writing=false;render();notice(message);}});
        });
    }
}
