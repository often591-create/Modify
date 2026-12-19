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
    private Button replay,compare,library,store,signals;
    private Button ranges;
    private AlertDialog rangeDialog,comparisonDialog;
    private LabRanges selection;
    private boolean imported,reading,full;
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
        LabRanges selection;
        LabRun data;int column;double[] levels;String pending;boolean imported;long origin;
    }
    @Override public Object onRetainNonConfigurationInstance(){
        Retained r=new Retained();r.selection=selection;r.data=run;r.column=column;r.levels=levels.clone();r.pending=pending;r.imported=imported;r.origin=origin;return r;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);requestWindowFeature(Window.FEATURE_NO_TITLE);
        if(getLastNonConfigurationInstance() instanceof Retained){
            Retained r=(Retained)getLastNonConfigurationInstance();
            imported=r.imported;
            selection=r.selection;
            origin=r.origin;
            run=r.data;column=r.column;System.arraycopy(r.levels,0,levels,0,levels.length);pending=r.pending;
        }
        names=getResources().getStringArray(R.array.lab_names);
        LinearLayout page=Ui.page(this);
        top(this,page,getString(R.string.lab_title),v->new AlertDialog.Builder(this)
            .setTitle(R.string.lab_title).setMessage(R.string.lab_help).setPositiveButton(android.R.string.ok,null).show());
        LinearLayout card=panel(page);
        Desk.secondary(Ui.button(card,getString(R.string.sensor_title),v->Origin.open(this,v,new Intent(this,SensorScopeActivity.class))));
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
        chart.seek=n->{cursor.setProgress(n);showPoint(n);};
        cursor=new SeekBar(this);cursor.setTag("lab.cursor");cursor.setContentDescription(getString(R.string.lab_cursor));
        graph.addView(cursor,lp(-1,dp(this,44)));point=Ui.text(graph,"",14);
        cursor.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int n,boolean user){if(user)showPoint(n);}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        threshold=Ui.button(graph,"",v->threshold());secondary((Button)threshold);
        summary=Ui.text(graph,"",14);summary.setTextIsSelectable(true);
        signals=Ui.button(graph,getString(R.string.signal_title),v->signals());
        signals.setTag("lab.signals");
        fit=Ui.button(graph,getString(R.string.depth_fit),v->trends());
        fit.setTag("lab.fit");secondary(fit);
        ranges=Ui.button(graph,getString(R.string.lab_ranges),v->selectRanges());
        ranges.setTag("lab.ranges");secondary(ranges);
        library=Ui.button(graph,getString(R.string.book_title),v->book(null));
        library.setTag("lab.library");secondary(library);
        store=Ui.button(graph,getString(R.string.book_save),v->nameRun());
        store.setTag("lab.store");secondary(store);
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
        if(selection!=null&&!selection.appliesTo(run))selection=null;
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
        store.setEnabled(inspect&&!reading&&!full);signals.setEnabled(inspect&&!reading);
        fit.setEnabled(inspect&&!reading&&run.rows.size()>=3);
        ranges.setEnabled(inspect&&!reading&&run.rows.size()>=2);
        library.setEnabled(!running&&!reading);
        String boundary=getString(R.string.lab_limit)+" ≥ "+fmt(levels[column])+" "+LabRun.UNITS[column];
        if(!boundary.contentEquals(threshold.getText()))threshold.setText(boundary);
        chart.display(run,column,levels[column]);
        if(!has){latest.setText("—");summary.setText("");status.setText(running?"A · …":"0 / "+LabRun.LIMIT);return;}
        LabRun.Row row=run.rows.get(run.rows.size()-1);
        String clock=(run.phase==0?"A":"B")+"  ·  "+run.rows.size()+" / "+LabRun.LIMIT+"  ·  "+fmt(row.ms/1000d)+" s";
        if(imported)clock=getString(R.string.lab_source)+"  ·  "+describe(run)+"\n"+clock;
        status.setText(clock);
        String reading=getString(R.string.lab_latest)+"  "+fmt(row.values[column])+" "+LabRun.UNITS[column];
        if(!reading.contentEquals(latest.getText()))latest.setText(reading);
        StringBuilder out=new StringBuilder();
        LabRun.Stats baseline=null;
        for(int p=0;p<=run.phase;p++){
            LabRun.Stats s=new LabRun.Stats(run.rows,column,p,levels[column]);
            out.append(p==0?"A   ":"\n\nB   ").append(getString(R.string.lab_stats,s.count,s.missing,s.above,
                fmt(s.mean),fmt(s.median),fmt(s.p95),fmt(s.min),fmt(s.max)));
            if(p==0)baseline=s;
            else if(column==0&&baseline.count>0&&s.count>0&&!baseline.comparableCpu(s))
                out.append("\n\n").append(getString(R.string.lab_incompatible));
            else out.append("\n\n").append(getString(R.string.lab_delta)).append("   ").append(fmt(s.mean-baseline.mean)).append(' ').append(LabRun.UNITS[column]);
        }
        if(column==0){
            int sources=0;for(LabRun.Row r:run.rows)sources|=r.source;
            if(sources!=0)out.append("\n").append(sources==3?getString(R.string.lab_cpu):sources==1?"proc":"cpuinfo");
        }
        summary.setText(out);chart.setContentDescription(names[column]+" "+reading+" "+out);
    }
    private void inspect(){
        List<String> labels=new ArrayList<>();
        List<LabRun.Row> matches=new ArrayList<>();
        for(int i=run.rows.size()-1;i>=0;i--){
            LabRun.Row row=run.rows.get(i);
            if(high.isChecked()&&!(row.values[column]>=levels[column]))continue;
            String name=(row.phase==0?"A":"B")+" · #"+(i+1)+" · "+fmt(row.ms/1000d)+" s";
            labels.add(name+"\n"+names[column]+"  "+fmt(row.values[column])+" "+LabRun.UNITS[column]);
            matches.add(row);
        }
        if(labels.isEmpty()){notice(R.string.lab_empty);return;}
        SearchPicker.show(this,R.string.lab_review,labels,i->{
            LabRun.Row row=matches.get(i);
            String label=labels.get(i);
            StringBuilder text=new StringBuilder(label.substring(0,label.indexOf('\n')));
            for(int k=0;k<names.length;k++)text.append('\n').append(names[k]).append("  ").append(fmt(row.values[k])).append(' ').append(LabRun.UNITS[k]);
            if(row.source!=0)text.append("\nCPU · ").append(row.source==1?"proc":"cpuinfo");
            new AlertDialog.Builder(this).setTitle(R.string.lab_review)
                .setMessage(text).setPositiveButton(android.R.string.ok,null).show();
        });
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
        compareRuns(run,other,getString(R.string.lab_scope_live),"CSV");
    }
    @Override protected void onDestroy(){
        if(comparisonDialog!=null)comparisonDialog.dismiss();
        if(rangeDialog!=null)rangeDialog.dismiss();
        super.onDestroy();
    }
    private void selectRanges(){
        LabRun data=run;
        if(data==null||data.rows.size()<2||probe!=null)return;
        if(selection==null||!selection.appliesTo(data))selection=new LabRanges(data);
        LabRanges bounds=selection;
        ScrollView scroll=new ScrollView(this);
        LinearLayout body=line(this,false);pad(body,16,8);scroll.addView(body);
        Ui.text(body,getString(R.string.lab_range_hint),13);
        LabChart preview=new LabChart(this);
        preview.display(data,column,levels[column]);preview.highlight(bounds);
        body.addView(preview,lp(-1,dp(this,138)));
        Ui.text(body,names[column]+" · "+LabRun.UNITS[column]+(preview.hasValues()?"":"  —"),14);
        TextView selected=Ui.text(body,"",14);
        String[] handles=getResources().getStringArray(R.array.lab_range_handles);
        for(int i=0;i<4;i++){
            int handle=i;
            TextView caption=Ui.text(body,"",14);
            LinearLayout controls=line(this,true);body.addView(controls);
            SeekBar slider=new SeekBar(this);slider.setMax(data.rows.size()-1);
            slider.setTag("lab.range."+i);
            Runnable refresh=()->{
                slider.setProgress(bounds.at(handle));
                String value=handles[handle]+" · "+bounds.label(handle);
                caption.setText(value);slider.setContentDescription(value);
                selected.setText(getString(R.string.lab_selected_counts,bounds.size(0),bounds.size(1),bounds.skipped()));
                preview.invalidate();
            };
            Button back=Ui.button(controls,"−",v->{bounds.move(handle,bounds.at(handle)-1);refresh.run();});
            back.setContentDescription(getString(R.string.lab_range_previous,handles[i]));
            back.setLayoutParams(lp(dp(this,52),dp(this,48)));secondary(back);
            controls.addView(slider,flex());slider.setMinimumHeight(dp(this,48));
            Button next=Ui.button(controls,"+",v->{bounds.move(handle,bounds.at(handle)+1);refresh.run();});
            next.setContentDescription(getString(R.string.lab_range_next,handles[i]));
            next.setLayoutParams(lp(dp(this,52),dp(this,48)));secondary(next);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar bar,int value,boolean user){
                    if(user){bounds.move(handle,value);refresh.run();}
                }
                public void onStartTrackingTouch(SeekBar bar){}
                public void onStopTrackingTouch(SeekBar bar){}
            });
            refresh.run();
        }
        rangeDialog=new AlertDialog.Builder(this).setTitle(R.string.lab_ranges).setView(scroll)
                .setNeutralButton(R.string.lab_reset_ranges,null)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.lab_range_compare,null).show();
        rangeDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            rangeDialog.dismiss();selection=null;selectRanges();
        });
        rangeDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->compareRuns(
                bounds.selection(0),bounds.selection(1),bounds.label(0)+" – "+bounds.label(1),
                bounds.label(2)+" – "+bounds.label(3)));
        Motion.rows(body);
    }
    private void compareRuns(LabRun run,LabRun other,String left,String right){
        LinearLayout panel=line(this,false);pad(panel,16,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        Ui.text(panel,getString(R.string.lab_scope_note),14);
        TextView pair=Ui.text(panel,"",15);
        CheckBox swap=new CheckBox(this);swap.setText(R.string.lab_scope_reverse);panel.addView(swap);
        Spinner phase=phaseChoice(panel);
        TextView report=Ui.text(panel,"",15);report.setTextIsSelectable(true);
        Runnable refresh=()->{
            boolean reverse=swap.isChecked();
            LabRun first=reverse?other:run,second=reverse?run:other;
            String title=(reverse?right:left)+" · "+describe(first)+"\n→ "+(reverse?left:right)+" · "+describe(second);
            pair.setText(title);
            report.setText(comparison(first,second,Math.max(0,phase.getSelectedItemPosition())-1));
            Motion.reveal(report,4,0);
        };
        swap.setOnCheckedChangeListener((v,on)->refresh.run());
        phase.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){refresh.run();}
        });
        comparisonDialog=new AlertDialog.Builder(this).setTitle(R.string.lab_scope_title).setView(scroll)
            .setNeutralButton(android.R.string.copy,(d,w)->Desk.copyReport(this,getString(R.string.lab_scope_title),
                pair.getText()+"\n"+getResources().getStringArray(R.array.signal_phase)[Math.max(0,phase.getSelectedItemPosition())]+"\n"+report.getText()))
            .setPositiveButton(android.R.string.ok,null).show();
        Motion.rows(panel);
    }
    private String cpuOrigin(int sources){
        return sources==1?"proc":sources==2?"cpuinfo":sources==0?"—":getString(R.string.lab_cpu_mixed);
    }
    private String comparison(LabRun run,LabRun other,int phase){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<names.length;i++){
            LabRun.Stats a=new LabRun.Stats(run.rows,i,phase,levels[i]),b=new LabRun.Stats(other.rows,i,phase,levels[i]);
            boolean mismatch=i==0&&a.count>0&&b.count>0&&!a.comparableCpu(b);
            String title=names[i]+"  ·  "+LabRun.UNITS[i];
            if(i==0)title+="  ·  "+cpuOrigin(a.cpuSources)+" → "+cpuOrigin(b.cpuSources);
            String text=title+"\n"+getString(R.string.lab_average)+"  "+fmt(a.mean)+" → "+fmt(b.mean)+
                (mismatch?"\n"+getString(R.string.lab_incompatible):"  (Δ "+fmt(b.mean-a.mean)+")")+
                "\nP95  "+fmt(a.p95)+" → "+fmt(b.p95)+"\nn  "+a.count+" → "+b.count;
            out.append(text).append('\n').append(getString(R.string.lab_scope_missing)).append("  ").append(a.missing).append(" → ").append(b.missing)
                .append("\n≥ ").append(fmt(levels[i])).append("   ").append(getString(R.string.lab_scope_rate))
                .append("\n").append(a.share()).append(" → ").append(b.share()).append('\n');
            LabSignals x=LabSignals.timingOnly(run,i,phase,levels[i]),y=LabSignals.timingOnly(other,i,phase,levels[i]);
            out.append(getString(R.string.lab_pair_spans,fmt(x.above/1000d),fmt(x.observed/1000d),
                fmt(y.above/1000d),fmt(y.observed/1000d),x.breaks,y.breaks)).append("\n\n");
        }
        return out.toString().trim();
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
    private void nameRun(){
        EditText input=new EditText(this);input.setSingleLine();input.setHint(R.string.book_name);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        input.setText(describe(run));input.selectAll();
        LabRun snapshot=run;
        new AlertDialog.Builder(this).setTitle(R.string.book_save).setView(input)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                String name=input.getText().toString().trim();
                if(name.isEmpty()){notice(R.string.book_name);return;}
                book(dir->LabBook.save(dir,name,snapshot));
            }).show();
    }
    private interface Change {void apply(File dir)throws IOException;}
    private void book(Change change){
        if(reading||probe!=null)return;
        reading=true;render();
        Shell.background(()->{
            File dir=new File(getNoBackupFilesDir(),"lab");
            try{
                if(change!=null)change.apply(dir);
                List<LabBook.Entry> entries=LabBook.load(dir);
                main.post(()->{
                    if(isDestroyed()||isFinishing())return;
                    reading=false;render();showBook(entries);
                });
            }catch(IOException|RuntimeException error){
                main.post(()->{if(!isDestroyed()&&!isFinishing()){reading=false;render();notice(R.string.lab_failed);}});
            }
        });
    }
    private Spinner phaseChoice(LinearLayout box){
        Spinner s=new Spinner(this);box.addView(s);
        s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            getResources().getStringArray(R.array.signal_phase)));
        return s;
    }
    private void showBook(List<LabBook.Entry> entries){
        LinearLayout box=line(this,false);pad(box,16,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        Ui.text(box,getString(R.string.book_help),14);
        full=entries.size()==LabBook.LIMIT;render();
        if(full)Ui.text(box,getString(R.string.book_full),14);
        Ui.text(box,names[column]+" · "+LabRun.UNITS[column]+" · "+getString(R.string.lab_average)+" / P95 / n",15);
        Spinner phase=phaseChoice(box);
        LinearLayout list=line(this,false);box.addView(list);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(getString(R.string.book_title)+" · "+entries.size())
            .setView(scroll).setPositiveButton(android.R.string.ok,null).show();
        phase.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                list.removeAllViews();
                for(LabBook.Entry item:entries){
                    String label=getString(R.string.lab_bad);
                    if(item.data!=null){
                        LabRun.Stats stats=new LabRun.Stats(item.data.rows,column,pos-1,levels[column]);
                        label=fmt(stats.mean)+" / "+fmt(stats.p95)+" / "+stats.count;
                    }
                    Button b=Ui.button(list,item.name+"\n"+label,t->entry(item,entries,dialog));
                    secondary(b);b.setAllCaps(false);b.setSingleLine(false);
                }
                Motion.rows(list);
            }
        });
    }
    private void entry(LabBook.Entry item,List<LabBook.Entry> entries,AlertDialog parent){
        LinearLayout menu=line(this,false);pad(menu,16,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(menu);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(item.name).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).show();
        if(item.data!=null){
            Ui.text(menu,describe(item.data),14);
            Ui.button(menu,getString(R.string.lab_choice),v->{
                Runnable accept=()->{
                    dialog.dismiss();parent.dismiss();run=item.data;imported=true;render();
                    chart.requestRectangleOnScreen(new android.graphics.Rect(0,0,chart.getWidth(),chart.getHeight()));
                    Motion.reveal(chart,6,0);
                };
                if(run==null||run.rows.isEmpty())accept.run();
                else new AlertDialog.Builder(this).setMessage(R.string.lab_replace)
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->accept.run()).show();
            });
            if(run!=null&&!run.rows.isEmpty())secondary(Ui.button(menu,getString(R.string.book_current),
                v->compareRuns(run,item.data,getString(R.string.lab_scope_live),item.name)));
            List<String> labels=new ArrayList<>();List<LabBook.Entry> others=new ArrayList<>();
            for(LabBook.Entry e:entries)if(e!=item&&e.data!=null){labels.add(e.name+"\n"+describe(e.data));others.add(e);}
            if(!others.isEmpty())secondary(Ui.button(menu,getString(R.string.book_pair),v->
                SearchPicker.show(this,R.string.book_pair,labels,i->compareRuns(item.data,others.get(i).data,item.name,others.get(i).name))));
        }
        secondary(Ui.button(menu,getString(R.string.book_remove),v->new AlertDialog.Builder(this)
            .setTitle(R.string.book_remove).setMessage(item.name).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.book_remove,(d,w)->{dialog.dismiss();parent.dismiss();book(dir->LabBook.remove(item));}).show()));
    }
    private Button fit;
    private void trends(){
        List<SegmentFit> data=SegmentFit.split(run,column);
        List<String> labels=new ArrayList<>();
        for(SegmentFit f:data){
            LabRun.Row start=run.rows.get(f.start);
            String source=column==0?" · "+ReadingWindow.cpuLabel(start.source):"";
            labels.add((start.phase==0?"A":"B")+source+" · #"+(f.start+1)+"–"+(f.end+1)+" · "+fmt(f.span/1000d)+" s\n"+
                names[column]+"  "+fmt(f.slope)+" "+LabRun.UNITS[column]+"/min · R² "+fmt(f.r2)+
                "\nn "+(f.end-f.start+1)+" · RMSE "+fmt(f.rmse)+" "+LabRun.UNITS[column]+"\nmax |Δ| "+fmt(f.residual)+" "+LabRun.UNITS[column]+" · #"+(f.worst+1));
        }
        ListView table=new ListView(this);
        TextView note=new TextView(this);Desk.pad(note,16,8);
        note.setText(android.text.TextUtils.concat(getString(R.string.depth_fit_note),labels.isEmpty()?"\n"+getString(R.string.depth_none):""));
        table.addHeaderView(note,null,false);
        table.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
        AlertDialog review=new AlertDialog.Builder(this).setTitle(R.string.depth_fit).setView(table)
            .setNegativeButton(android.R.string.cancel,null).setNeutralButton(android.R.string.copy,(d,w)->{
                if(!labels.isEmpty())copyReport(this,getString(R.string.depth_fit),String.join("\n\n",labels));
            }).show();
        table.setOnItemClickListener((p,v,pos,id)->{
            int i=pos-table.getHeaderViewsCount();if(i<0||i>=data.size())return;
            int index=data.get(i).worst;
            review.dismiss();cursor.setProgress(index);showPoint(index);
            point.requestRectangleOnScreen(new android.graphics.Rect(0,0,point.getWidth(),point.getHeight()),false);
        });
    }
    private void signals(){
        LinearLayout head=line(this,false);pad(head,14,8);
        ListView list=new ListView(this);list.addHeaderView(head,null,false);
        Ui.text(head,names[column]+" ≥ "+fmt(levels[column])+" "+LabRun.UNITS[column],16);
        Ui.text(head,getString(R.string.signal_note),13);
        Spinner phase=phaseChoice(head);
        TextView info=Ui.text(head,"",14);info.setTextIsSelectable(true);
        List<String> labels=new ArrayList<>();List<Integer> peaks=new ArrayList<>();
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels);
        list.setAdapter(adapter);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(R.string.signal_title).setView(list)
            .setPositiveButton(android.R.string.ok,null).show();
        phase.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                LabSignals s=new LabSignals(run,column,pos-1,levels[column]);
                StringBuilder out=new StringBuilder(getString(R.string.signal_time)).append("\n")
                    .append(fmt(s.above/1000d)).append(" / ").append(fmt(s.observed/1000d)).append(" s · ").append(s.breaks);
                if(s.breaks>0)out.append('\n').append(getString(R.string.lab_breaks,s.phaseBreaks,
                        s.delayBreaks,s.missingBreaks,s.sourceBreaks));
                for(int j=0;j<names.length;j++)if(j!=column){
                    out.append('\n').append(names[j]).append("   r ").append(fmt(s.correlation[j])).append("   n ").append(s.count[j]);
                    if(s.mixedCpu(j))out.append(" · CPU ").append(getString(R.string.lab_cpu_mixed));
                }
                info.setText(getString(R.string.signal_count,out,getString(R.string.signal_peak),s.spans.size()));
                labels.clear();peaks.clear();
                for(LabSignals.Span span:s.spans){
                    LabRun.Row peak=run.rows.get(span.peak);peaks.add(span.peak);
                    labels.add((peak.phase==0?"A":"B")+" #"+(span.first+1)+"–"+(span.last+1)+" · "+
                        fmt(LabSignals.duration(run,span)/1000d)+" s   ↑ "+fmt(peak.values[column])+" "+LabRun.UNITS[column]);
                }
                adapter.notifyDataSetChanged();Motion.reveal(info,4,0);
            }
        });
        list.setOnItemClickListener((p,v,i,id)->{
            if(i<=0||i>peaks.size())return;
            dlg.dismiss();int n=peaks.get(i-1);cursor.setProgress(n);showPoint(n);
            chart.requestRectangleOnScreen(new android.graphics.Rect(0,0,chart.getWidth(),chart.getHeight()));
            Motion.reveal(chart,6,0);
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
