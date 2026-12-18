package com.often591.modify;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class ReportOverviewActivity extends Activity {
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    private LinearLayout box,rows;
    private TextView range;
    private Button previous,next,scope;
    private EditText search;
    private ReportBundle bundle;
    private Thread reader;
    private Thread lookup;
    private IncidentIndex incidents;
    private CaseNotes notes;
    @Override public Object onRetainNonConfigurationInstance(){return notes;}
    private Button eventButton;
    private android.app.AlertDialog incidentDialog;
    private android.app.AlertDialog progress;
    private android.app.AlertDialog matchDialog,contextDialog,queryDialog;
    private int filter,page,event=-1;
    private String[] kinds,states,modes;
    private final List<ReportBundle.Source> found=new ArrayList<>();
    private final long[] hits=new long[ReportEvidence.KINDS];
    private final Map<ReportBundle.Source,String> keys=new IdentityHashMap<>();
    private static final int PAGE=16;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        box=Ui.page(this);
        Desk.top(this,box,getString(R.string.rep_title),null);
        TextView loading=Ui.text(box,getString(R.string.bug_working),15);
        File dir=new File(getCacheDir(),"report-current");
        reader=new Thread(()->{
            try{
                ReportBundle data=ReportBundle.load(dir,p->runOnUiThread(()->{
                    if(!isDestroyed())loading.setText(getString(R.string.report_verifying,p));
                }));
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    box.removeView(loading);
                    bundle=data;
                    Object old=getLastNonConfigurationInstance();
                    notes=old instanceof CaseNotes&&((CaseNotes)old).sample.equals(data.sampleId())?
                        (CaseNotes)old:new CaseNotes(data.sampleId());
                    bind(saved);
                    if(getIntent().hasExtra(ReportShortcut.EXTRA)){
                        ReportShortcut command=ReportShortcut.parse(getIntent().getStringExtra(ReportShortcut.EXTRA));
                        getIntent().removeExtra(ReportShortcut.EXTRA);
                        if(!data.verified)Toast.makeText(this,R.string.case_absent,Toast.LENGTH_LONG).show();
                        else if(command!=null&&command.valid()){
                            if(command.kind==ReportShortcut.Kind.TEXT)runLookup(command.value,false,null,0);
                            else if(command.line<=data.lineMap.lines())showHit(null,command.line-1,false,null);
                            else{
                                Toast.makeText(this,getString(R.string.quick_line_range,data.lineMap.lines()),Toast.LENGTH_LONG).show();
                                jumpToLine();
                            }
                        }
                    }else if(getIntent().hasExtra("case.pkg")){
                        if(data.verified)explore(false);
                        else Toast.makeText(this,R.string.case_absent,Toast.LENGTH_LONG).show();
                    }
                });
            }catch(IOException error){
                runOnUiThread(()->{if(!isDestroyed()){
                    loading.setText(R.string.cache_mismatch);
                    Ui.button(box,getString(R.string.bug_title),v->{
                        startActivity(new Intent(this,BugReportActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish();
                    });
                }});
            }
        },"report-index");
        reader.start();
    }
    @Override protected void onDestroy(){
        reader.interrupt();if(lookup!=null)lookup.interrupt();
        if(incidentDialog!=null)incidentDialog.dismiss();
        if(contextDialog!=null)contextDialog.dismiss();
        if(matchDialog!=null)matchDialog.dismiss();
        if(queryDialog!=null)queryDialog.dismiss();
        if(progress!=null)progress.dismiss();super.onDestroy();
    }
    private void findText(){findText(null);}
    private EditText lookupField(int hint){
        EditText term=new EditText(this);term.setSingleLine();term.setHint(hint);
        term.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        term.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        term.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        term.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        return term;
    }
    private void findText(LogLookup previousQuery){
        EditText term=lookupField(R.string.lookup_tip);
        EditText required=lookupField(R.string.scan_include),excluded=lookupField(R.string.scan_exclude);
        ScrollView form=new ScrollView(this);
        LinearLayout fields=Desk.line(this,false);Desk.pad(fields,16,4);fields.addView(term);
        form.addView(fields);
        fields.addView(required);fields.addView(excluded);
        CheckBox exact=new CheckBox(this);exact.setText(R.string.scan_case);fields.addView(exact);
        if(previousQuery!=null){
            term.setText(previousQuery.term());term.selectAll();exact.setChecked(previousQuery.matchCase());
            required.setText(previousQuery.filter().required);excluded.setText(previousQuery.filter().excluded);
        }
        String[] markers={"FATAL EXCEPTION","ANR in ","am_crash","am_anr","Fatal signal","Watchdog","OutOfMemoryError","lowmemorykiller","thermal","BatteryService","tombstone","reboot"};
        Desk.secondary(Ui.button(fields,getString(R.string.scan_shortcuts),v->
                new android.app.AlertDialog.Builder(this).setTitle(R.string.scan_shortcuts)
                    .setItems(markers,(d,index)->{term.setText(markers[index]);term.setSelection(term.length());}).show()));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.lookup_title)
                .setMessage(R.string.rep_private).setView(form).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,null).create();
        queryDialog=dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String q=term.getText().toString().trim();
            if(q.length()<2){term.setError(getString(R.string.lookup_tip));return;}
            LogLookup.Filter filter=new LogLookup.Filter(q,exact.isChecked(),required.getText().toString(),excluded.getText().toString());
            if(filter.contradictory()){excluded.setError(getString(R.string.scan_conflict));return;}
            dialog.dismiss();runLookup(filter,null,0);
        });
    }
    private void runLookup(String q,boolean exact,LogLookup index,long first){
        if(index==null&&(q==null||q.trim().length()<2||q.trim().length()>128)){
            Toast.makeText(this,R.string.scan_length,Toast.LENGTH_LONG).show();return;
        }
        runLookup(index==null?new LogLookup.Filter(q,exact,"",""):index.filter(),index,first);
    }
    private void runLookup(LogLookup.Filter filter,LogLookup index,long first){
        if(lookup!=null)return;
        if(index!=null&&first==0){showMatches(index,index,0,false);return;}
        progress=new android.app.AlertDialog.Builder(this).setMessage(R.string.bug_working)
                .setNegativeButton(android.R.string.cancel,(d,w)->stopLookup())
                .setOnCancelListener(d->stopLookup()).show();
        lookup=new Thread(()->{
            Thread task=Thread.currentThread();
            File file=new File(bundle.dir,"report.txt");
            try(FileInputStream in=new FileInputStream(file)){
                long length=bundle.sources.get(0).bytes;
                if(!bundle.current()||file.length()!=length)throw new IOException();
                InputStream measured=new FilterInputStream(in){
                    int percent=-1;
                    @Override public int read(byte[] b,int off,int len)throws IOException{
                        int n=super.read(b,off,len);
                        int now=(int)(inPosition()*100/Math.max(1L,length));
                        if(now!=percent){
                            percent=now;
                            runOnUiThread(()->{if(lookup==task&&!isDestroyed())progress.setMessage(getString(R.string.scan_meter,now));});
                        }
                        return n;
                    }
                    private long inPosition()throws IOException{return ((FileInputStream)this.in).getChannel().position();}
                };
                LogLookup result=index==null?LogLookup.verifiedScan(measured,filter,bundle.openedDigest):index.page(in,first);
                if(file.length()!=length)throw new IOException();
                runOnUiThread(()->finishLookup(task,result,index,first));
            }catch(IOException error){runOnUiThread(()->finishLookup(task,null,index,first));}
        },"report-text-search");
        lookup.start();
    }
    private void stopLookup(){if(lookup!=null)lookup.interrupt();lookup=null;}
    private void finishLookup(Thread task,LogLookup result,LogLookup index,long first){
        if(isFinishing()||isDestroyed()||lookup!=task)return;
        lookup=null;progress.dismiss();
        if(result==null||!bundle.current()){Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();return;}
        showMatches(index==null?result:index,result,first,false);
    }
    private void explainMain(){
        if(!bundle.current()){Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();return;}
        ReportBundle.Source source=bundle.sources.get(0);
        ReportEvidence e=source.evidence;
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout body=Desk.line(this,false);
        Desk.pad(body,18,10);scroll.addView(body);
        Ui.text(body,source.name,15);
        Ui.text(body,getString(bundle.verified?R.string.structure_info:R.string.structure_partial),14);
        if(e.facts.containsKey("ro.product.model")||e.facts.containsKey("ro.build.version.release"))
            Ui.text(body,getString(R.string.structure_device,e.facts.getOrDefault("ro.product.model","—"),
                    e.facts.getOrDefault("ro.build.version.release","—")),14);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.structure_title).setView(scroll).setPositiveButton(android.R.string.ok,null).create();
        if(bundle.structureAvailable){
            Ui.text(body,getString(R.string.structure_detail,e.structureCount(),e.extraFields(),e.lines),14);
            String[] headings=getResources().getStringArray(R.array.structure_labels);
            for(int i=0;i<e.structure.length;i++){
                long line=e.structure[i];
                if(line==0)continue;
                Button link=Ui.button(body,getString(R.string.structure_link,line,headings[i]),v->{
                    dialog.dismiss();
                    if(bundle.current())showHit(null,line-1,false,null);
                    else Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();
                });
                link.setTag("reports.structure."+i);Desk.secondary(link);
            }
        }else Ui.text(body,getString(R.string.structure_old),14);
        if(source.sha!=null){
            Ui.text(body,getString(R.string.structure_hash),13);
            Ui.text(body,FileIntegrity.hex(source.sha),14).setTextIsSelectable(true);
        }
        queryDialog=dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private void jumpToLine(){
        long max=bundle.lineMap.lines();
        EditText input=new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(18)});
        input.setHint("1 – "+max);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.scan_line_jump)
                .setView(input).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create();
        queryDialog=dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            long line=0;
            try{line=Long.parseLong(input.getText().toString());}catch(NumberFormatException ignored){}
            if(line<1||line>max){input.setError(input.getHint());return;}
            dialog.dismiss();showHit(null,line-1,false,null);
        });
    }
    private void jump(LogLookup index,android.app.AlertDialog list){
        EditText input=new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 – "+index.count);
        android.app.AlertDialog jump=new android.app.AlertDialog.Builder(this).setTitle(R.string.scan_jump)
            .setView(input).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).show();
        jump.getButton(-1).setOnClickListener(v->{
            long rank=0;
            try{rank=Long.parseLong(input.getText().toString());}catch(NumberFormatException ignored){}
            if(rank<1||rank>index.count){input.setError(input.getHint());return;}
            jump.dismiss();list.dismiss();runLookup(null,false,index,rank-1);
        });
    }
    private void showMatches(LogLookup index,LogLookup result,long first,boolean tail){
        String[] labels=new String[result.lines.size()];
        for(int i=0;i<labels.length;i++)labels[i]=getString(R.string.rep_line,result.number(i,tail))+"\n"+result.snippet(i,tail);
        LinearLayout header=Desk.line(this,false);Desk.pad(header,14,6);
        Ui.text(header,index.term()+" · "+getString(index.matchCase()?R.string.scan_case:R.string.scan_folded),14);
        if(!index.filter().required.isEmpty())Ui.text(header,getString(R.string.scan_required,index.filter().required),13);
        if(!index.filter().excluded.isEmpty())Ui.text(header,getString(R.string.scan_excluded,index.filter().excluded),13);
        if(first==0)Ui.text(header,getString(tail?R.string.lookup_tail_stats:R.string.lookup_stats,index.count,index.lines.size(),index.continued),13);
        ListView rows=new ListView(this);
        rows.addHeaderView(header,null,false);
        android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this)
                .setView(rows).setNeutralButton(R.string.lookup_title,(d,i)->findText(index))
                .setNegativeButton(android.R.string.cancel,null);
        if(labels.length==0)Ui.text(header,getString(R.string.scan_empty),15);
        rows.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,labels){
            @Override public View getView(int pos,View recycled,ViewGroup parent){
                TextView row=(TextView)super.getView(pos,recycled,parent);
                row.setSingleLine(false);row.setMaxLines(4);row.setTextSize(14);
                return row;
            }
        });
        if(index.count>LogLookup.LIMIT)dialog.setPositiveButton(tail?R.string.lookup_head:R.string.lookup_tail,
                (d,i)->showMatches(index,index,0,!tail));
        android.app.AlertDialog list=dialog.create();
        if(index.count>LogLookup.LIMIT){
            long begin=tail?index.count-LogLookup.LIMIT:first;
            Desk.secondary(Ui.button(header,getString(R.string.scan_position,begin+1,begin+labels.length,index.count),v->jump(index,list)));
            LinearLayout nav=Desk.line(this,true);header.addView(nav);
            Button prev=Ui.button(nav,getString(R.string.scan_previous),v->{
                list.dismiss();runLookup(null,false,index,Math.max(0,begin-LogLookup.LIMIT));
            });
            prev.setEnabled(begin>0);prev.setLayoutParams(Desk.flex());Desk.gap(nav,6);
            Button next=Ui.button(nav,getString(R.string.scan_next),v->{
                list.dismiss();runLookup(null,false,index,begin+LogLookup.LIMIT);
            });
            next.setEnabled(begin+labels.length<index.count);next.setLayoutParams(Desk.flex());
        }
        matchDialog=list;
        list.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);list.show();
        rows.setOnItemClickListener((parent,v,pos,id)->{
            int i=pos-rows.getHeaderViewsCount();
            if(i>=0&&i<labels.length)showHit(result,i,tail,rows);
        });
        if(index.count>LogLookup.LIMIT){
            Button more=new Button(this);
            more.setText(tail||first+labels.length>=index.count?R.string.lookup_head:R.string.scan_next);
            more.setOnClickListener(v->{
                list.dismiss();runLookup(null,false,index,tail||first+labels.length>=index.count?0:first+labels.length);
            });
            rows.addFooterView(more,null,false);
        }
        Motion.rows(header);
    }
    private void showHit(LogLookup result,long selected,boolean tail,ListView list){
        boolean byLine=result==null;
        long total=byLine?bundle.lineMap.lines():result.lines.size();
        LinearLayout panel=Desk.line(this,false);Desk.pad(panel,14,6);
        TextView title=Ui.text(panel,"",14);
        Spinner radius=new Spinner(this);
        radius.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
                getResources().getStringArray(R.array.scan_context_size)));
        panel.addView(radius);
        LinearLayout nav=Desk.line(this,true);panel.addView(nav);
        long[] row={selected};
        int[] radii={2,10,30};
        Button back=Ui.button(nav,getString(byLine?R.string.scan_line_back:R.string.scan_earlier),null);
        back.setLayoutParams(Desk.flex());Desk.gap(nav,6);
        Button forward=Ui.button(nav,getString(byLine?R.string.scan_line_next:R.string.scan_later),null);
        forward.setLayoutParams(Desk.flex());
        ScrollView scroll=new ScrollView(this);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView text=new TextView(this);text.setTextSize(14);Desk.pad(text,6,10);scroll.addView(text);
        text.setTypeface(android.graphics.Typeface.MONOSPACE);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setView(panel)
                .setPositiveButton(android.R.string.ok,null).create();
        contextDialog=dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        long[] requested={-1,-1,0};
        Runnable render=()->{
            if(!dialog.isShowing())return;
            long i=row[0];
            int window=radii[Math.max(0,radius.getSelectedItemPosition())];
            if(requested[0]==i&&requested[1]==window)return;
            requested[0]=i;requested[1]=window;
            long generation=++requested[2];
            back.setEnabled(false);forward.setEnabled(false);
            title.setText(R.string.bug_working);text.setText("");
            Shell.background(()->{
                final LogExcerpt context;
                try(RandomAccessFile file=new RandomAccessFile(new File(bundle.dir,"report.txt"),"r")){
                    if(!bundle.current()||file.length()!=bundle.sources.get(0).bytes)throw new IOException();
                    context=byLine?new LogExcerpt(file,i+1,bundle.lineMap.offset(file,i+1),window)
                            :new LogExcerpt(file,result,(int)i,tail,window);
                    if(!bundle.current())throw new IOException();
                }catch(IOException error){
                    runOnUiThread(()->{
                        if(isDestroyed()||!dialog.isShowing()||requested[2]!=generation)return;
                        dialog.dismiss();Toast.makeText(this,R.string.cache_mismatch,Toast.LENGTH_LONG).show();
                    });
                    return;
                }
                SpannableString value=new SpannableString(context.text);
                value.setSpan(new android.text.style.BackgroundColorSpan(0xffffd661),context.from,context.to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                value.setSpan(new android.text.style.ForegroundColorSpan(0xff161616),context.from,context.to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()||!dialog.isShowing()||requested[2]!=generation)return;
                    title.setText(byLine?getString(R.string.scan_line_location,i+1,total,context.byteOffset):
                            getString(R.string.scan_location,result.number((int)i,tail),context.byteOffset,i+1,total));
                    back.setEnabled(i>0);forward.setEnabled(i+1<total);
                    if(!byLine)list.setSelection((int)i+list.getHeaderViewsCount());
                    text.setText(value);Motion.reveal(text,4,0);
                    text.post(()->{
                        if(!dialog.isShowing()||requested[2]!=generation)return;
                        Layout layout=text.getLayout();if(layout==null)return;
                        int y=layout.getLineTop(layout.getLineForOffset(context.from));
                        scroll.scrollTo(0,Math.max(0,y-scroll.getHeight()/3));
                    });
                });
            });
        };
        back.setOnClickListener(v->{if(row[0]>0){Motion.tap(v);row[0]--;render.run();}});
        forward.setOnClickListener(v->{if(row[0]+1<total){Motion.tap(v);row[0]++;render.run();}});
        radius.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> parent){}
            public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){render.run();}
        });
        dialog.show();
        dialog.getWindow().setLayout(-1,(int)(getResources().getDisplayMetrics().heightPixels*.85f));
        render.run();
    }
    private void explore(boolean sections){
        if(lookup!=null)return;
        File file=new File(bundle.dir,"report.txt");
        long length=bundle.sources.get(0).bytes;
        if(!bundle.current()||!bundle.verified||!file.isFile()||file.length()!=length){
            Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();return;
        }
        if(incidents!=null){if(sections)showSections();else showIncidents();return;}
        progress=new android.app.AlertDialog.Builder(this).setMessage(R.string.bug_working)
            .setNegativeButton(android.R.string.cancel,(d,w)->stopLookup()).setOnCancelListener(d->stopLookup()).show();
        lookup=new Thread(()->{
            Thread task=Thread.currentThread();
            IncidentIndex loaded=null;
            try(InputStream in=new FileInputStream(file)){
                loaded=IncidentIndex.scan(in,length,p->runOnUiThread(()->{
                    if(task==lookup&&!isDestroyed())progress.setMessage(getString(R.string.scan_meter,p));
                }));
            }catch(IOException invalid){loaded=null;}
            final IncidentIndex result=loaded;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||task!=lookup)return;
                lookup=null;progress.dismiss();
                if(result==null||!bundle.current()||!Arrays.equals(result.totals,bundle.sources.get(0).evidence.counts)){
                    Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_LONG).show();return;
                }
                incidents=result;
                eventButton.setText(getString(R.string.session_world,getString(R.string.inc_button),String.valueOf(result.count)));
                if(sections)showSections();else showIncidents();
            });
        },"main-event-index");
        lookup.start();
    }
    private String eventLabel(IncidentIndex.Event e){
        return kinds[e.kind]+" · "+getString(R.string.window_line,e.line)+"  "+e.stamp
            +(e.owner.isEmpty()?"":"\n"+e.owner)+(e.exception.isEmpty()?"":"\n"+e.exception);
    }
    private void showSections(){
        if(incidents.sections.isEmpty()){Toast.makeText(this,R.string.trace_sections_empty,Toast.LENGTH_LONG).show();return;}
        if(incidents.omitted>0)Toast.makeText(this,getString(R.string.trace_missing,incidents.omitted),Toast.LENGTH_LONG).show();
        List<String> titles=new ArrayList<>();
        for(IncidentIndex.Section s:incidents.sections)
            titles.add(s.title+"\n"+getString(R.string.rep_line,s.line)+"  ·  "+getString(R.string.trace_hits,s.markers));
        SearchPicker.show(this,R.string.trace_sections,titles,i->{
            IncidentIndex.Section s=incidents.sections.get(i);
            excerpt(s.title,s.offset,s.line);
        });
    }
    private void showGroups(List<IncidentIndex.Event> filtered){
        List<List<IncidentIndex.Event>> groups=IncidentIndex.groups(filtered);
        List<String> names=new ArrayList<>();
        for(List<IncidentIndex.Event> group:groups){
            IncidentIndex.Event e=group.get(0);
            names.add("× "+group.size()+"  ·  "+kinds[e.kind]+"  "+e.owner+
                    (e.exception.isEmpty()?"":"\n"+e.exception)+(e.frame.isEmpty()?"":"\n"+e.frame));
        }
        SearchPicker.show(this,R.string.trace_group,names,i->{
            List<IncidentIndex.Event> group=groups.get(i);
            List<String> rows=new ArrayList<>();
            for(IncidentIndex.Event e:group)rows.add(eventLabel(e)+(e.section==null?"":"\n"+e.section.title));
            SearchPicker.show(this,R.string.trace_group,rows,j->{
                IncidentIndex.Event e=group.get(j);
                excerpt(kinds[e.kind],e.offset,e.line,names.get(i)+"\n\n",e.owner.split(":",2)[0]);
            });
        });
    }
    private void windows(List<IncidentIndex.Event> results){
        List<IncidentIndex.Event> input=new ArrayList<>(results);
        ListView list=new ListView(this);
        LinearLayout header=Desk.line(this,false);Desk.pad(header,14,6);
        Ui.text(header,getString(R.string.window_note),13);
        Spinner interval=new Spinner(this);header.addView(interval);
        interval.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            getResources().getStringArray(R.array.window_size)));
        interval.setSelection(1);
        CheckBox separate=new CheckBox(this);separate.setText(R.string.window_package);header.addView(separate);
        TextView total=Ui.text(header,"",14);
        list.addHeaderView(header,null,false);
        List<IncidentWindows.Bucket> buckets=new ArrayList<>();
        Ui.text(header,getString(R.string.depth_co_note),13);
        Desk.secondary(Ui.button(header,getString(R.string.depth_co),v->{
            List<IncidentWindows.Pair> pairs=IncidentWindows.recurring(buckets);
            if(pairs.isEmpty()){android.widget.Toast.makeText(this,R.string.depth_none,android.widget.Toast.LENGTH_SHORT).show();return;}
            List<String> rows=new ArrayList<>();
            for(IncidentWindows.Pair p:pairs){
                int firstCount=0,secondCount=0;
                for(IncidentWindows.Bucket hit:p.hits){
                    firstCount+=hit.counts[p.a];secondCount+=hit.counts[p.b];
                }
                rows.add(kinds[p.a]+" + "+kinds[p.b]+"  × "+p.hits.size()+"\n"+
                        kinds[p.a]+" × "+firstCount+" · "+kinds[p.b]+" × "+secondCount);
            }
            SearchPicker.show(this,R.string.depth_co,rows,i->{
                IncidentWindows.Pair pair=pairs.get(i);
                List<String> times=new ArrayList<>();
                for(IncidentWindows.Bucket b:pair.hits)times.add(b.range()+"  #"+b.events.get(0).line+
                    "\n"+kinds[pair.a]+" × "+b.counts[pair.a]+" · "+kinds[pair.b]+" × "+b.counts[pair.b]+
                    "\n"+android.text.TextUtils.join(", ",b.packages));
                SearchPicker.show(this,R.string.depth_co,times,k->{
                    List<String> events=new ArrayList<>();
                    List<IncidentIndex.Event> refs=new ArrayList<>();
                    for(IncidentIndex.Event e:pair.hits.get(k).events)if(e.kind==pair.a||e.kind==pair.b){
                        events.add(eventLabel(e));refs.add(e);
                    }
                    SearchPicker.show(this,R.string.depth_co,events,n->{
                        IncidentIndex.Event e=refs.get(n);
                        excerpt(kinds[e.kind],e.offset,e.line,times.get(k)+"\n\n",e.owner.split(":",2)[0]);
                    });
                });
            });
        }));
        ArrayAdapter<String> labels=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(labels);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.window_title)
            .setView(list).setNegativeButton(android.R.string.cancel,null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        int[] revision={0};
        Runnable refresh=()->{
            int generation=++revision[0],seconds=new int[]{10,60,300}[Math.max(0,interval.getSelectedItemPosition())];
            boolean split=separate.isChecked();
            buckets.clear();labels.clear();total.setText(R.string.bug_working);
            Shell.background(()->{
                IncidentWindows model=new IncidentWindows(input,seconds,split);
                List<String> rows=new ArrayList<>();
                for(IncidentWindows.Bucket b:model.buckets){
                    StringBuilder label=new StringBuilder(b.range()).append('\n')
                        .append(getString(R.string.window_hits,b.lines.size(),b.events.size(),b.packages.size()));
                    if(split)label.append('\n').append(b.packages.iterator().next());
                    if(b.section!=null)label.append('\n').append(b.section.title);
                    for(int i=0;i<b.counts.length;i++)if(b.counts[i]>0)
                        label.append('\n').append(kinds[i]).append(" × ").append(b.counts[i]);
                    rows.add(label.toString());
                }
                Shell.ui(()->{
                    if(isDestroyed()||isFinishing()||!dialog.isShowing()||revision[0]!=generation)return;
                    buckets.addAll(model.buckets);labels.addAll(rows);
                    total.setText(getString(R.string.window_totals,buckets.size(),model.missing));
                    list.setSelection(0);Motion.reveal(total,5,0);
                });
            });
        };
        list.setOnItemClickListener((p,v,pos,id)->{
            int idx=pos-list.getHeaderViewsCount();
            if(idx<0||idx>=buckets.size())return;
            IncidentWindows.Bucket b=buckets.get(idx);
            List<String> events=new ArrayList<>();
            for(IncidentIndex.Event e:b.events)events.add(eventLabel(e));
            SearchPicker.show(this,R.string.window_title,events,i->{
                IncidentIndex.Event e=b.events.get(i);
                excerpt(kinds[e.kind],e.offset,e.line,b.range()+"\n"+eventLabel(e)+"\n\n",e.owner.split(":",2)[0]);
            });
        });
        separate.setOnCheckedChangeListener((v,on)->refresh.run());
        interval.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){refresh.run();}
            public void onNothingSelected(AdapterView<?> p){}
        });
        refresh.run();Motion.rows(header);
    }
    private void showIncidents(){
        LinearLayout head=Desk.line(this,false);Desk.pad(head,14,6);
        ListView table=new ListView(this);table.addHeaderView(head,null,false);
        Ui.text(head,getString(R.string.inc_help),13);
        String pkg=getIntent().getStringExtra("case.pkg");
        CheckBox strict=new CheckBox(this);
        if(pkg!=null&&Guard.validPackage(pkg)){
            strict.setText(getString(R.string.two_rows,getString(R.string.case_strict),pkg));strict.setChecked(true);head.addView(strict);
            Desk.secondary(Ui.button(head,getString(R.string.lookup_title)+" · "+pkg,v->runLookup(pkg,false,null,0)));
        }
        String[] tags=getResources().getStringArray(R.array.case_labels);
        Ui.text(head,getString(R.string.case_tip),13);
        CheckBox marked=new CheckBox(this);head.addView(marked);
        Button report=Ui.button(head,getString(R.string.case_marks),v->{
            String text=notes.summary(incidents.events,tags,kinds);
            new android.app.AlertDialog.Builder(this).setTitle(R.string.case_marks)
                .setMessage(getString(R.string.case_plain)+"\n\n"+text)
                .setPositiveButton(R.string.case_copy,(d,w)->Desk.copyReport(this,getString(R.string.case_marks),text))
                .setNegativeButton(android.R.string.cancel,null).show();
        });
        Desk.secondary(report);
        EditText keyword=new EditText(this);keyword.setSingleLine();keyword.setHint(R.string.inc_hint);
        keyword.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyword.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});head.addView(keyword);
        List<String> typeNames=new ArrayList<>();List<Integer> ids=new ArrayList<>();
        typeNames.add(getString(R.string.inc_all));ids.add(-1);
        String[] groups=getResources().getStringArray(R.array.inc_groups);
        for(int g=0;g<groups.length;g++){
            long sum=0;
            for(int t=0;t<kinds.length;t++)if(IncidentIndex.includes(-2-g,t))sum+=incidents.totals[t];
            if(sum>0){typeNames.add(groups[g]+" · "+sum);ids.add(-2-g);}
        }
        for(int i=0;i<kinds.length;i++)if(incidents.totals[i]>0){
            typeNames.add(kinds[i]+" · "+incidents.totals[i]);ids.add(i);
        }
        Spinner pick=new Spinner(this);head.addView(pick);
        pick.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,typeNames));
        CheckBox reverse=new CheckBox(this);reverse.setText(R.string.inc_order);reverse.setChecked(true);head.addView(reverse);
        List<IncidentIndex.Event> filtered=new ArrayList<>();
        Button groupsButton=Ui.button(head,getString(R.string.trace_group),v->showGroups(filtered));
        Button byTime=Ui.button(head,getString(R.string.window_title),v->windows(filtered));
        byTime.setTag("reports.windows");Desk.secondary(byTime);
        Ui.text(head,getString(R.string.trace_method),13);
        Button owners=Ui.button(head,getString(R.string.inc_group),v->{
            Map<String,Integer> counts=new TreeMap<>();
            for(IncidentIndex.Event e:filtered)if(!e.owner.isEmpty())counts.put(e.owner,counts.getOrDefault(e.owner,0)+1);
            List<String> keys=new ArrayList<>(counts.keySet());
            keys.sort((a,b)->Integer.compare(counts.get(b),counts.get(a)));
            String[] choices=new String[keys.size()];
            for(int i=0;i<keys.size();i++)choices[i]=keys.get(i)+" × "+counts.get(keys.get(i));
            android.app.AlertDialog group=new android.app.AlertDialog.Builder(this).setTitle(R.string.inc_group)
                .setItems(choices,(d,i)->keyword.setText(keys.get(i))).setNegativeButton(android.R.string.cancel,null).create();
            group.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);group.show();
        });
        Desk.secondary(owners);
        Spinner hours=new Spinner(this);head.addView(hours);
        TreeMap<String,Integer> buckets=new TreeMap<>();
        for(IncidentIndex.Event e:incidents.events){
            String key=IncidentIndex.hour(e);
            buckets.put(key,buckets.getOrDefault(key,0)+1);
        }
        List<String> keys=new ArrayList<>(buckets.keySet());
        if(keys.remove(""))keys.add("");
        List<String> options=new ArrayList<>();options.add(getString(R.string.inc_hours));
        for(String key:keys)options.add((key.isEmpty()?getString(R.string.inc_unknown):key)+" × "+buckets.get(key));
        hours.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));
        TextView info=Ui.text(head,"",14);
        ArrayAdapter<IncidentIndex.Event> adapter=new ArrayAdapter<IncidentIndex.Event>(this,android.R.layout.simple_list_item_1,filtered){
            @Override public View getView(int pos,View recycled,ViewGroup parent){
                TextView row=recycled instanceof TextView?(TextView)recycled:new TextView(ReportOverviewActivity.this);
                int mark=notes.mark(getItem(pos));
                String label=eventLabel(getItem(pos));
                row.setText(mark>0?getString(R.string.mark_label,tags[mark],label):label);
                row.setTextColor(Desk.ink(getContext()));Desk.pad(row,14,12);
                row.setMinHeight(Ui.dp(getContext(),48));return row;
            }
        };
        table.setAdapter(adapter);
        Runnable update=()->{
            filtered.clear();
            filtered.addAll(incidents.filter(ids.get(Math.max(0,pick.getSelectedItemPosition())),keyword.getText().toString(),reverse.isChecked()));
            int hour=hours.getSelectedItemPosition()-1;
            if(hour>=0)filtered.removeIf(e->!keys.get(hour).equals(IncidentIndex.hour(e)));
            if(strict.isChecked())filtered.removeIf(e->!CaseNotes.owns(e,pkg));
            if(marked.isChecked())filtered.removeIf(e->notes.mark(e)==0);
            report.setEnabled(notes.size()>0);
            marked.setText(getString(R.string.row_count,getString(R.string.case_only),notes.size()));
            groupsButton.setEnabled(!filtered.isEmpty());
            byTime.setEnabled(!filtered.isEmpty());
            boolean named=false;
            for(IncidentIndex.Event e:filtered)if(!e.owner.isEmpty()){named=true;break;}
            owners.setEnabled(named);info.setText(getString(R.string.inc_head,filtered.size(),incidents.count,incidents.skipped));
            adapter.notifyDataSetChanged();table.setSelection(0);
        };
        keyword.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int after){}
            public void onTextChanged(CharSequence s,int i,int before,int n){}
            public void afterTextChanged(Editable text){update.run();}
        });
        reverse.setOnCheckedChangeListener((v,on)->update.run());
        strict.setOnCheckedChangeListener((v,on)->update.run());
        marked.setOnCheckedChangeListener((v,on)->update.run());
        table.setOnItemLongClickListener((p,v,pos,id)->{
            Object object=table.getItemAtPosition(pos);
            if(!(object instanceof IncidentIndex.Event))return false;
            IncidentIndex.Event item=(IncidentIndex.Event)object;
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.case_marks)
                .setSingleChoiceItems(tags,notes.mark(item),(d,i)->{
                    int first=table.getFirstVisiblePosition(),top=table.getChildAt(0)==null?0:table.getChildAt(0).getTop();
                    notes.set(item,i);d.dismiss();update.run();
                    table.setSelectionFromTop(Math.min(first,filtered.size()),top);
                }).setNegativeButton(android.R.string.cancel,null).create();
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();return true;
        });
        pick.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){update.run();}
            public void onNothingSelected(AdapterView<?> p){}
        });
        hours.setOnItemSelectedListener(pick.getOnItemSelectedListener());
        table.setOnItemClickListener((p,v,pos,id)->{
            Object selected=table.getItemAtPosition(pos);
            if(!(selected instanceof IncidentIndex.Event))return;
            IncidentIndex.Event event=(IncidentIndex.Event)selected;
            StringBuilder note=new StringBuilder(getResources().getStringArray(R.array.rep_guidance)[event.kind]);
            if(!event.frame.isEmpty())note.append("\n\n").append(event.frame);
            if(event.section!=null)note.append("\n").append(event.section.title);
            int n=0;
            for(IncidentIndex.Event other:incidents.events)if(other!=event&&Math.abs(event.line-other.line)<=40){
                if(n++==0)note.append("\n\n").append(getString(R.string.inc_near));
                if(n>8){note.append("\n…");break;}
                note.append('\n').append(eventLabel(other));
            }
            excerpt(kinds[event.kind],event.offset,event.line,eventLabel(event)+"\n\n"+note+"\n\n",event.owner.split(":",2)[0]);
        });
        update.run();
        incidentDialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.inc_button).setView(table)
            .setNegativeButton(android.R.string.cancel,null).create();
        incidentDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);incidentDialog.show();Motion.rows(head);
    }
    private void compareCounts(){
        SharedPreferences p=getSharedPreferences("marker_counts",0);
        ReferenceSlots.choose(this,R.string.marker_title,i->p.getLong(ReferenceSlots.prefix(i)+"date",0),
            i->compareCounts(p,i,0),null);
    }
    private void compareCounts(SharedPreferences p,int slot,int scopeIndex){
        String key=ReferenceSlots.prefix(slot);
        long time=p.getLong(key+"date",0);
        String[] scopes=getResources().getStringArray(R.array.ref_scope);
        long[] primary=bundle.sources.get(0).evidence.counts;
        long[] now=scopeIndex==0?primary:hits;
        StringBuilder msg=new StringBuilder(scopes[scopeIndex]).append("\n").append(getString(R.string.marker_hint));
        boolean comparable=time>0&&(scopeIndex==1||p.contains(key+"p0"));
        if(time>0&&!comparable)msg.append("\n").append(getString(R.string.ref_legacy));
        for(int i=0;i<hits.length;i++){
            long old=p.getLong(key+(scopeIndex==0?"p":"m")+i,0);
            if(now[i]==0&&old==0)continue;
            msg.append("\n\n").append(kinds[i]).append("  ");
            if(comparable)msg.append(old).append(" → ");
            msg.append(now[i]);
            if(comparable)msg.append(" (").append(now[i]>old?"+":"").append(now[i]-old).append(')');
        }
        LinearLayout panel=Desk.line(this,false);Desk.pad(panel,18,8);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        android.app.AlertDialog d=new android.app.AlertDialog.Builder(this).setTitle(ReferenceSlots.label(this,slot,time))
            .setView(scroll).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.power_mark,(dialog,i)->ReferenceSlots.save(this,time>0,()->{
                if(!bundle.current())return;
                SharedPreferences.Editor ed=p.edit().putLong(key+"date",System.currentTimeMillis());
                for(int k=0;k<hits.length;k++)ed.putLong(key+"m"+k,hits[k]).putLong(key+"p"+k,primary[k]);
                ed.apply();compareCounts();
            })).create();
        Ui.button(panel,scopes[1-scopeIndex],v->{d.dismiss();compareCounts(p,slot,1-scopeIndex);});
        Ui.text(panel,msg.toString(),15);
        if(time>0)Ui.button(panel,getString(R.string.power_mark_clear),v->{
            new android.app.AlertDialog.Builder(this).setTitle(R.string.power_mark_clear)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(c,w)->{
                    SharedPreferences.Editor ed=p.edit().remove(key+"date");
                    for(int k=0;k<hits.length;k++)ed.remove(key+"m"+k).remove(key+"p"+k);
                    ed.apply();d.dismiss();compareCounts();
                }).show();
        });
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();Motion.rows(panel);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putInt("scope",filter);out.putInt("page",page);out.putInt("event",event);
        if(search!=null)out.putString("search",search.getText().toString());
    }
    private void bind(Bundle saved){
        kinds=getResources().getStringArray(R.array.rep_event_types);
        states=getResources().getStringArray(R.array.rep_states);
        modes=getResources().getStringArray(R.array.rep_show);
        String[] types=getResources().getStringArray(R.array.rep_types);
        String[] help=getResources().getStringArray(R.array.rep_guidance);
        long bytes=0,lines=0,skipped=0;
        Map<String,Long> apps=new TreeMap<>();
        int files=0;
        for(ReportBundle.Source s:bundle.sources){
            if(s.evidence==null)continue;
            ReportEvidence e=s.evidence;
            files++;lines+=e.lines;bytes+=s.bytes;skipped+=e.skipped;
            for(Map.Entry<String,Integer> app:e.affected.entrySet())
                apps.put(app.getKey(),apps.getOrDefault(app.getKey(),0L)+app.getValue());
            for(int i=0;i<hits.length;i++)hits[i]+=e.counts[i];
        }
        String label=types["FOLDER".equals(bundle.kind)?2:"ZIP".equals(bundle.kind)?1:0];
        String coverage=getString(R.string.rep_coverage,files,lines,BugReportActivity.sizeText(bytes),
                bundle.sources.size()-files+bundle.omitted,skipped);
        ReportBundle.Source main=bundle.sources.get(0);
        LinearLayout hero=Desk.panel(box);
        Ui.text(hero,label,18);
        Ui.text(hero,coverage,15).setTag("reports.coverage");
        if(main.name.contains("!/"))Ui.text(hero,getString(R.string.rep_inner_ready),15);
        if(bundle.distinctMains>0){
            Ui.text(hero,getString(bundle.distinctMains>1?R.string.rep_manual_selection:R.string.rep_auto_duplicate,
                    bundle.distinctMains,bundle.duplicateMains,bundle.excludedSources),15).setTag("reports.selection");
        }
        Ui.text(hero,getString(bundle.verified?R.string.rep_validated:R.string.rep_fragment),15);
        if(main.sha==null)Ui.text(hero,getString(R.string.cache_legacy),13);
        else Desk.secondary(Ui.button(hero,getString(R.string.cache_digest),v->new android.app.AlertDialog.Builder(this)
            .setTitle(R.string.cache_digest).setMessage(getString(R.string.cache_note)+"\n\n"+FileIntegrity.hex(main.sha))
            .setNeutralButton(android.R.string.copy,(d,w)->Desk.copyReport(this,"SHA-256",FileIntegrity.hex(main.sha)))
            .setPositiveButton(android.R.string.ok,null).show()));
        Ui.text(hero,getString(bundle.verified?R.string.rep_main:R.string.rep_piece)+" · "+main.name,13);
        Button structure=Ui.button(hero,getString(R.string.structure_title),v->explainMain());
        structure.setTag("reports.structure");Desk.secondary(structure);
        if(main.evidence.padding>0||main.evidence.damaged>0||main.evidence.skipped>0)
            Ui.text(hero,getString(R.string.rep_cleaned,main.evidence.padding,main.evidence.damaged,main.evidence.skipped),13);
        Button full=Ui.button(hero,getString(R.string.rep_more),v->{
            File input=new File(bundle.dir,"report.txt");
            if(!bundle.verified||!input.isFile()||input.length()!=main.bytes||!bundle.current()){
                Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();return;
            }
            startActivity(new Intent(this,LogReportActivity.class).putExtra("path",input.getPath()));
        });
        full.setTag("reports.deep");
        full.setEnabled(bundle.verified);
        if(bundle.verified){
            long total=0;int classes=0;
            for(long value:main.evidence.counts){total+=value;if(value>0)classes++;}
            Ui.text(hero,getString(R.string.inc_summary,total,classes),14);
            Button chapters=Ui.button(hero,getString(R.string.trace_sections),v->explore(true));
            chapters.setTag("reports.sections");Desk.secondary(chapters);
            eventButton=Ui.button(hero,getString(R.string.inc_button),v->explore(false));
            eventButton.setTag("reports.explore");eventButton.setEnabled(total>0);
        }
        Desk.secondary(Ui.button(hero,getString(R.string.lookup_title),v->findText()));
        Desk.secondary(Ui.button(hero,getString(R.string.scan_line_jump),v->jumpToLine()));
        if(bundle.verified)Desk.secondary(Ui.button(hero,getString(R.string.marker_title),v->compareCounts()));
        if(bundle.verified)Ui.text(hero,getString(R.string.rep_deep_hint),13);
        Desk.secondary(Ui.button(hero,getString(R.string.rep_jump),v->
                ((ScrollView)box.getParent()).smoothScrollTo(0,scope.getTop())));
        if(!main.evidence.facts.isEmpty()){
            Ui.section(box,getString(R.string.rep_facts));
            LinearLayout facts=Desk.panel(box);
            Ui.text(facts,facts(main.evidence),14).setTextIsSelectable(true);
            Ui.text(facts,getString(R.string.rep_first),12);
        }
        Ui.section(box,getString(R.string.rep_events));
        StringBuilder report=new StringBuilder(label).append('\n')
                .append(getString(bundle.verified?R.string.rep_validated:R.string.rep_fragment)).append('\n').append(coverage);
        List<Integer> order=new ArrayList<>();
        for(int i=0;i<hits.length;i++)if(hits[i]>0)order.add(i);
        order.sort((a,b)->Long.compare(hits[b],hits[a]));
        for(int i:order){
            String title=kinds[i]+"  ·  "+hits[i];
            report.append('\n').append(title);
            Ui.card(box,title,help[i],v->{
                filter=0;event=i;search.setText("");refresh();
                box.post(()->((ScrollView)box.getParent()).smoothScrollTo(0,scope.getTop()));
            });
        }
        if(order.isEmpty())Ui.text(box,getString(R.string.rep_clean),14);
        if(!apps.isEmpty()){
            Ui.section(box,getString(R.string.rep_process));
            List<String> ranked=new ArrayList<>(apps.keySet());
            ranked.sort((x,y)->Long.compare(apps.get(y),apps.get(x)));
            for(int i=0;i<Math.min(10,ranked.size());i++){
                String pkg=ranked.get(i);
                Desk.secondary(Ui.button(box,pkg+"   × "+apps.get(pkg),v->{
                    filter=0;event=-1;search.setText(pkg);
                    box.post(()->((ScrollView)box.getParent()).smoothScrollTo(0,scope.getTop()));
                }));
            }
        }
        Desk.secondary(Ui.button(box,getString(R.string.rep_copy),
                v->Desk.copyReport(this,getString(R.string.rep_title),report.toString())));
        Ui.section(box,getString(R.string.rep_sources));
        if(bundle.omitted>0)Ui.text(box,getString(R.string.rep_omitted,bundle.omitted),14);
        scope=Ui.button(box,modes[0],v->{
            if(event>=0){event=-1;refresh();return;}
            new android.app.AlertDialog.Builder(this)
                    .setItems(modes,(dialog,i)->{filter=i;event=-1;refresh();}).show();
        });
        Desk.secondary(scope);
        search=new EditText(this);search.setHint(R.string.rep_find);
        search.setSingleLine(true);search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(180)});
        LinearLayout field=Desk.searchBox(box,search);
        Desk.action(field,R.drawable.desk_clear,getString(R.string.desk_clear),v->{event=-1;filter=0;search.setText("");});
        range=Ui.text(box,"",14);
        LinearLayout nav=Desk.line(this,true);box.addView(nav);
        previous=Ui.button(nav,getString(R.string.appdiag_previous),v->{page--;render();});
        previous.setLayoutParams(Desk.flex());Desk.gap(nav,8);
        next=Ui.button(nav,getString(R.string.appdiag_next),v->{page++;render();});
        next.setLayoutParams(Desk.flex());
        rows=Desk.line(this,false);box.addView(rows);
        if(saved!=null){
            filter=saved.getInt("scope");event=saved.getInt("event",-1);
            search.setText(saved.getString("search",""));
        }
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){refresh();}
        });
        refresh();
        if(saved!=null){page=Math.min(saved.getInt("page"),Math.max(0,(found.size()-1)/PAGE));render();}
        box.setFocusableInTouchMode(true);box.requestFocus();
        Motion.rows(box);
    }
    private static final String[] FACT_KEYS={"captured","ro.product.manufacturer","ro.product.brand",
            "ro.product.model","ro.product.device","ro.build.version.release","ro.build.version.sdk",
            "ro.build.version.security_patch","ro.board.platform","ro.hardware","ro.product.cpu.abi",
            "kernel","ro.boot.bootreason","MemTotal","MemAvailable","SwapTotal","SwapFree","battery.level",
            "battery.scale","battery.temperature","battery.voltage","battery.charge counter","battery.health","battery.status"};
    private String facts(ReportEvidence e){
        StringBuilder out=new StringBuilder();
        String[] names=getResources().getStringArray(R.array.rep_fact_names);
        for(int i=0;i<FACT_KEYS.length;i++){
            String key=FACT_KEYS[i],value=e.facts.get(key);
            if(value==null)continue;
            if("battery.temperature".equals(key))value=String.format(Locale.getDefault(),"%.1f °C",Long.parseLong(value)/10d);
            else if("battery.voltage".equals(key))value+=" mV";
            else if("battery.charge counter".equals(key))value+=" µAh";
            else if("battery.level".equals(key)&&e.facts.containsKey("battery.scale")){
                long scale=Long.parseLong(e.facts.get("battery.scale"));
                if(scale>0)value=Math.round(Long.parseLong(value)*100d/scale)+"%";
            }else if(value.endsWith(" kB")&&(key.startsWith("Mem")||key.startsWith("Swap")))
                value=String.format(Locale.getDefault(),"%.1f MiB",Long.parseLong(value.substring(0,value.length()-3))/1024d);
            out.append(names[i]).append("  ·  ").append(value).append('\n');
        }
        return out.toString().trim();
    }
    private String key(ReportBundle.Source s){
        String value=keys.get(s);
        if(value!=null)return value;
        StringBuilder b=new StringBuilder(s.name);
        if(s.evidence!=null)b.append(' ').append(facts(s.evidence));
        if(s.evidence!=null)for(String pkg:s.evidence.affected.keySet())b.append(' ').append(pkg);
        if(s.evidence!=null)for(int i=0;i<kinds.length;i++)if(s.evidence.counts[i]!=0)
            b.append(' ').append(kinds[i]).append(' ').append(s.evidence.owners[i]);
        value=b.toString().toLowerCase(Locale.ROOT);keys.put(s,value);return value;
    }
    private void refresh(){
        page=0;found.clear();
        scope.setText(event<0?modes[filter]:kinds[event]+"  ×");
        String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for(ReportBundle.Source s:bundle.sources){
            if(event>=0&&(s.evidence==null||s.evidence.counts[event]==0))continue;
            if(filter==2&&s.evidence==null||filter==3&&s.evidence!=null)continue;
            if(filter==1){
                boolean any=false;
                if(s.evidence!=null)for(long hit:s.evidence.counts)if(hit>0){any=true;break;}
                if(!any)continue;
            }
            if(q.isEmpty()||key(s).contains(q))found.add(s);
        }
        render();
    }
    private void render(){
        int start=page*PAGE,end=Math.min(found.size(),start+PAGE);
        range.setText(getString(R.string.appdiag_page,end==start?0:start+1,end,found.size()));
        previous.setEnabled(page>0);next.setEnabled(end<found.size());rows.removeAllViews();
        if(found.isEmpty())Ui.text(rows,getString(R.string.audit_empty),14);
        for(int i=start;i<end;i++){
            ReportBundle.Source s=found.get(i);
            LinearLayout card=Desk.panel(rows);
            String title=s.primary?getString(bundle.verified?R.string.rep_main:R.string.rep_piece)+" · "+s.name:s.name;
            Ui.text(card,title,16).setTextIsSelectable(true);
            StringBuilder text=new StringBuilder(states[s.state]);
            if(s.bytes>0)text.append(" · ").append(BugReportActivity.sizeText(s.bytes));
            ReportEvidence e=s.evidence;
            if(e!=null){
                text.append('\n').append(getString(R.string.rep_rows,e.lines,e.skipped));
                for(int k=0;k<kinds.length;k++)if(e.counts[k]>0){
                    text.append("\n\n").append(kinds[k]).append(" × ").append(e.counts[k])
                            .append('\n').append(getString(R.string.rep_line,e.firstLine[k]));
                    if(!e.stamps[k].isEmpty())text.append(" · ").append(e.stamps[k]);
                    if(!e.owners[k].isEmpty())text.append('\n').append(e.owners[k]);
                    if(e.lastLine[k]!=e.firstLine[k]){
                        text.append('\n').append(getString(R.string.rep_end,e.lastLine[k]));
                        if(!e.lastStamp[k].isEmpty())text.append(" · ").append(e.lastStamp[k]);
                    }
                }
                if(!s.primary&&!e.facts.isEmpty())text.append("\n\n").append(facts(e));
            }
            Ui.text(card,text.toString(),14).setTextIsSelectable(true);
            if(s.primary){
                ArrayList<String> titles=new ArrayList<>();
                ArrayList<Long> offsets=new ArrayList<>(),numbers=new ArrayList<>();
                for(int k=0;k<kinds.length;k++)if(e.counts[k]>0&&(event<0||event==k)){
                    titles.add(kinds[k]+" · "+getString(R.string.rep_line,e.firstLine[k]));
                    offsets.add(e.firstOffset[k]);numbers.add(e.firstLine[k]);
                    if(e.lastLine[k]!=e.firstLine[k]){
                        titles.add(kinds[k]+" · "+getString(R.string.rep_end,e.lastLine[k]));
                        offsets.add(e.lastOffset[k]);numbers.add(e.lastLine[k]);
                    }
                }
                if(!titles.isEmpty())Desk.secondary(Ui.button(card,getString(R.string.rep_context),v->
                        new android.app.AlertDialog.Builder(this).setTitle(R.string.rep_private)
                                .setItems(titles.toArray(new String[0]),(d,n)->excerpt(titles.get(n),offsets.get(n),numbers.get(n)))
                                .setNegativeButton(android.R.string.cancel,null).show()));
            }
            Desk.gap(rows,10);
        }
    }
    private void excerpt(String title,long offset,long number){
        excerpt(title,offset,number,"");
    }
    private void excerpt(String title,long offset,long number,String match){
        excerpt(title,offset,number,match,"");
    }
    private void trace(String pkg){
        String[] routes=getResources().getStringArray(R.array.inc_routes);
        boolean pro=getSharedPreferences("home",0).getBoolean("pro",false);
        android.app.AlertDialog prompt=new android.app.AlertDialog.Builder(this).setTitle(pkg)
            .setItems(Arrays.copyOf(routes,pro?3:1),(d,i)->{
                if(i==0){runLookup(pkg,false,null,0);return;}
                new android.app.AlertDialog.Builder(this).setTitle(routes[i]).setMessage(R.string.inc_local)
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(c,w)->{
                        try{
                            if(i==2)getPackageManager().getApplicationInfo(pkg,0);
                            startActivity(new Intent(this,i==1?ModuleActivity.class:AppDiagnosticsActivity.class)
                                .putExtra("package",pkg));
                        }catch(Exception unavailable){Toast.makeText(this,R.string.inc_missing,Toast.LENGTH_SHORT).show();}
                    }).show();
            }).setNegativeButton(android.R.string.cancel,null).create();
        prompt.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);prompt.show();
    }
    private void excerpt(String title,long offset,long number,String match,String pkg){
        try{
            ScrollView scroll=new ScrollView(this);
            TextView content=new TextView(this);
            int p=Ui.dp(this,18);content.setPadding(p,p,p,p);
            content.setTypeface(android.graphics.Typeface.MONOSPACE);
            content.setText(match+bundle.context(offset,number));scroll.addView(content);
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                    .setTitle(title).setView(scroll).setPositiveButton(android.R.string.ok,null).create();
            if(pkg.length()<=128&&Guard.validPackage(pkg))dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL,
                getString(R.string.inc_trace),(d,i)->trace(pkg));
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.show();
        }catch(IOException missing){Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();}
    }
}
