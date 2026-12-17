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
    private android.app.AlertDialog progress;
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
                ReportBundle data=ReportBundle.load(dir);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    box.removeView(loading);
                    bundle=data;
                    bind(saved);
                });
            }catch(IOException error){
                runOnUiThread(()->{if(!isDestroyed())loading.setText(R.string.rep_failed);});
            }
        },"report-index");
        reader.start();
    }
    @Override protected void onDestroy(){
        reader.interrupt();if(lookup!=null)lookup.interrupt();
        if(progress!=null)progress.dismiss();super.onDestroy();
    }
    private void findText(){
        EditText term=new EditText(this);term.setSingleLine();term.setHint(R.string.lookup_tip);
        term.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        term.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        LinearLayout fields=Desk.line(this,false);Desk.pad(fields,16,4);fields.addView(term);
        CheckBox exact=new CheckBox(this);exact.setText(R.string.scan_case);fields.addView(exact);
        String[] markers={"FATAL EXCEPTION","ANR in ","am_crash","am_anr","Fatal signal","Watchdog","OutOfMemoryError","lowmemorykiller","thermal","BatteryService","tombstone","reboot"};
        Desk.secondary(Ui.button(fields,getString(R.string.scan_shortcuts),v->
                new android.app.AlertDialog.Builder(this).setTitle(R.string.scan_shortcuts)
                    .setItems(markers,(d,index)->{term.setText(markers[index]);term.setSelection(term.length());}).show()));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.lookup_title)
                .setMessage(R.string.rep_private).setView(fields).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String q=term.getText().toString().trim();
            if(q.length()<2){term.setError(getString(R.string.lookup_tip));return;}
            dialog.dismiss();runLookup(q,exact.isChecked(),null,0);
        });
    }
    private void runLookup(String q,boolean exact,LogLookup index,long first){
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
                LogLookup result=index==null?LogLookup.scan(measured,q,exact):index.page(in,first);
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
        if(first==0)Ui.text(header,getString(tail?R.string.lookup_tail_stats:R.string.lookup_stats,index.count,index.lines.size(),index.continued),13);
        ListView rows=new ListView(this);
        rows.addHeaderView(header,null,false);
        android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this)
                .setView(rows).setNeutralButton(R.string.lookup_title,(d,i)->findText())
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
        list.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);list.show();
        rows.setOnItemClickListener((parent,v,pos,id)->{
            int i=pos-rows.getHeaderViewsCount();
            if(i>=0&&i<labels.length)excerpt(getString(R.string.rep_line,result.number(i,tail)),result.offset(i,tail),
                    result.number(i,tail),result.snippet(i,tail)+"\n\n");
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
    private void compareCounts(){
        SharedPreferences p=getSharedPreferences("marker_counts",0);
        long time=p.getLong("date",0);
        StringBuilder msg=new StringBuilder(getString(R.string.marker_hint));
        if(time>0)msg.append("\n").append(java.text.DateFormat.getDateTimeInstance().format(new Date(time)));
        for(int i=0;i<hits.length;i++){
            long old=p.getLong("m"+i,0);
            if(hits[i]==0&&old==0)continue;
            msg.append("\n\n").append(kinds[i]).append("  ");
            if(time>0)msg.append(old).append(" → ");
            msg.append(hits[i]);
            if(time>0)msg.append(" (").append(hits[i]>old?"+":"").append(hits[i]-old).append(')');
        }
        android.app.AlertDialog.Builder d=new android.app.AlertDialog.Builder(this).setTitle(R.string.marker_title)
                .setMessage(msg).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.power_mark,(dialog,i)->{
                    SharedPreferences.Editor ed=p.edit().clear().putLong("date",System.currentTimeMillis());
                    for(int k=0;k<hits.length;k++)ed.putLong("m"+k,hits[k]);ed.apply();compareCounts();
                });
        if(time>0)d.setNeutralButton(R.string.power_mark_clear,(dialog,i)->p.edit().clear().apply());
        d.show();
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
        Ui.text(hero,getString(bundle.verified?R.string.rep_validated:R.string.rep_fragment),15);
        Ui.text(hero,getString(bundle.verified?R.string.rep_main:R.string.rep_piece)+" · "+main.name,13);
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
        Desk.secondary(Ui.button(hero,getString(R.string.lookup_title),v->findText()));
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
        try{
            ScrollView scroll=new ScrollView(this);
            TextView content=new TextView(this);
            int p=Ui.dp(this,18);content.setPadding(p,p,p,p);
            content.setTypeface(android.graphics.Typeface.MONOSPACE);
            content.setText(match+bundle.context(offset,number));scroll.addView(content);
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                    .setTitle(title).setView(scroll).setPositiveButton(android.R.string.ok,null).create();
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.show();
        }catch(IOException missing){Toast.makeText(this,R.string.rep_failed,Toast.LENGTH_SHORT).show();}
    }
}
