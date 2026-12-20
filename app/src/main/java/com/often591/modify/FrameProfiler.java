package com.often591.modify;

import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;
import static com.often591.modify.FrameSeries.*;

final class FrameProfiler {
    private static final Map<Activity,Window.OnFrameMetricsAvailableListener> listeners=new WeakHashMap<>();
    private static HandlerThread worker;
    private static FrameSeries series=new FrameSeries();
    private static boolean skip;
    private static List<Frame> baseline;
    static boolean running(){return worker!=null;}
    static void attach(Activity a){
        if(!running()||listeners.containsKey(a)||a.isFinishing()||a.isDestroyed())return;
        Window w=a.getWindow();
        String page=a.getClass().getName().replace(BuildConfig.APPLICATION_ID+".","");
        FrameSeries buffer=series;
        try{
            float hz=a.getWindowManager().getDefaultDisplay().getRefreshRate();
            long fallback=hz>0?Math.round(1e9/hz):0;
            Window.OnFrameMetricsAvailableListener listener=(window,m,lost)->{
                long deadline=Build.VERSION.SDK_INT>=31?m.getMetric(FrameMetrics.DEADLINE):-1;
                buffer.add(new Frame(page,m.getMetric(FrameMetrics.TOTAL_DURATION),deadline>0?deadline:fallback,
                    m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),m.getMetric(FrameMetrics.DRAW_DURATION),
                    lost,m.getMetric(FrameMetrics.FIRST_DRAW_FRAME)==1,deadline>0));
            };
            w.addOnFrameMetricsAvailableListener(listener,new Handler(worker.getLooper()));
            listeners.put(a,listener);
        }catch(RuntimeException unavailable){Toast.makeText(a,R.string.fps_failed,Toast.LENGTH_SHORT).show();}
    }
    static void detach(Activity a){
        Window.OnFrameMetricsAvailableListener listener=listeners.remove(a);
        if(listener!=null)try{a.getWindow().removeOnFrameMetricsAvailableListener(listener);}catch(RuntimeException ignored){}
    }
    static void stop(){
        for(Activity a:new ArrayList<>(listeners.keySet()))if(a!=null)detach(a);
        if(worker!=null)worker.quitSafely();
        worker=null;
    }
    static void start(Activity a){
        stop();series=new FrameSeries();
        worker=new HandlerThread("modify-frame-time");worker.start();attach(a);
        if(!listeners.containsKey(a))stop();
    }
    static void button(Activity a,LinearLayout parent){
        Button b=Ui.button(parent,a.getString(R.string.fps_title),v->show(a));
        secondary(b);b.setTag("lab.frames");
        b.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View view){update(a);}
            public void onViewDetachedFromWindow(View view){}
        });
    }
    static void update(Activity a){
        Button b=a.getWindow().getDecorView().findViewWithTag("lab.frames");
        if(b!=null){
            b.setText(running()?R.string.fps_on:R.string.fps_title);
            b.setVisibility(a instanceof MainActivity&&!running()?View.GONE:View.VISIBLE);
        }
    }
    private static String ms(long nanos){return nanos<0?"—":LabRun.fmt(nanos/1e6);}
    private static String summary(Activity a,Stats s){
        return Trust.source(a,4)+"\n"+a.getString(R.string.fps_stats,s.count,s.slow,s.initial,s.estimated,s.lost)+
            "\nP50 "+ms(s.p50)+" · P95 "+ms(s.p95)+" · P99 "+ms(s.p99)+" ms\nMAX "+ms(s.max)+" ms";
    }
    private static void details(Activity a,List<Frame> frames){
        List<Frame> ordered=new ArrayList<>(frames);
        ordered.sort((x,y)->Long.compare(y.total,x.total));
        List<String> labels=new ArrayList<>();
        for(int i=0;i<Math.min(100,ordered.size());i++){
            Frame f=ordered.get(i);
            labels.add(f.page+"\n"+ms(f.total)+" / "+(f.actual?"":"≈")+ms(f.budget)+" ms\n"+
                a.getString(R.string.fps_detail,ms(f.layout),ms(f.draw)));
        }
        SearchPicker.show(a,R.string.fps_peak,labels,i->{
            Frame f=ordered.get(i);
            new AlertDialog.Builder(a).setTitle(R.string.fps_peak).setMessage(labels.get(i)+"\n\n"+
                a.getString(R.string.fps_stats,1,f.total>f.budget?1:0,f.initial?1:0,f.actual?0:1,f.lost))
                .setPositiveButton(android.R.string.ok,null).show();
        });
    }
    private static void diff(Activity a,List<Frame> snapshot){
        Map<String,List<Frame>> before=FrameSeries.byPage(baseline,skip),after=FrameSeries.byPage(snapshot,skip);
        Set<String> pages=new TreeSet<>(before.keySet());pages.addAll(after.keySet());
        StringBuilder out=new StringBuilder();
        for(String page:pages){
            Stats x=new Stats(before.getOrDefault(page,Collections.emptyList()));
            Stats y=new Stats(after.getOrDefault(page,Collections.emptyList()));
            out.append(page).append("\nn  ").append(x.count).append(" → ").append(y.count);
            if(x.count>0&&y.count>0){
                out.append("\nP95  ").append(ms(x.p95)).append(" → ").append(ms(y.p95)).append(" ms  Δ ")
                    .append(LabRun.fmt((y.p95-x.p95)/1e6)).append(" ms")
                    .append('\n').append(a.getString(R.string.fps_rate)).append("  ").append(LabRun.fmt(x.ratio()))
                    .append("% → ").append(LabRun.fmt(y.ratio())).append("%")
                    .append('\n').append(a.getString(R.string.fps_streak)).append("  ").append(x.longest).append(" → ").append(y.longest);
            }
            out.append("\n\n");
        }
        String report=out.length()==0?a.getString(R.string.lab_empty):out.toString();
        new AlertDialog.Builder(a).setTitle(R.string.fps_diff).setMessage(report)
            .setNeutralButton(android.R.string.copy,(d,w)->copyReport(a,a.getString(R.string.fps_diff),report))
            .setPositiveButton(android.R.string.ok,null).show();
    }
    static void show(Activity a){
        LinearLayout panel=line(a,false);pad(panel,16,6);
        ScrollView scroll=new ScrollView(a);scroll.addView(panel);
        List<Frame> snapshot=series.snapshot();
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(running()?R.string.fps_on:R.string.fps_title)
            .setView(scroll).setNegativeButton(android.R.string.cancel,null).create();
        Ui.text(panel,a.getString(R.string.fps_note),13);
        Ui.button(panel,a.getString(running()?R.string.lab_stop:R.string.fps_start),v->{
            boolean active=running();
            Runnable change=()->{
                dialog.dismiss();
                if(active){stop();show(a);}else start(a);
                update(a);
            };
            if(!active&&!snapshot.isEmpty())new AlertDialog.Builder(a).setMessage(R.string.lab_replace)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->change.run()).show();
            else change.run();
        }).setTag("frames.toggle");
        if(!snapshot.isEmpty()){
            Ui.text(panel,a.getString(R.string.fps_frozen,series.evicted),13);
            CheckBox box=new CheckBox(a);box.setText(R.string.fps_skip);box.setChecked(skip);panel.addView(box);
            LinearLayout results=line(a,false);panel.addView(results);
            Runnable render=()->{
                results.removeAllViews();
                Map<String,List<Frame>> pages=FrameSeries.byPage(snapshot,skip);
                List<Frame> all=new ArrayList<>();
                for(List<Frame> list:pages.values())all.addAll(list);
                if(all.isEmpty()){Ui.text(results,a.getString(R.string.lab_empty),14);return;}
                Ui.text(results,summary(a,new Stats(all)),15);
                Ui.button(results,a.getString(R.string.fps_peak),v->details(a,all));
                List<String> sorted=new ArrayList<>(pages.keySet());
                Map<String,Stats> stats=new HashMap<>();
                for(String name:sorted)stats.put(name,new Stats(pages.get(name)));
                sorted.sort((x,y)->Long.compare(stats.get(y).p95,stats.get(x).p95));
                for(String name:sorted){
                    Stats stat=stats.get(name);
                    Ui.card(results,name,summary(a,stat)+"\n"+a.getString(R.string.fps_rate)+" "+LabRun.fmt(stat.ratio())+
                        "% · "+a.getString(R.string.fps_streak)+" "+stat.longest,v->details(a,pages.get(name)));
                }
                Motion.rows(results);
            };
            box.setOnCheckedChangeListener((v,on)->{skip=on;render.run();});render.run();
            Ui.text(panel,a.getString(R.string.fps_base_help),13);
            if(baseline!=null)Ui.button(panel,a.getString(R.string.fps_diff),v->diff(a,snapshot));
            secondary(Ui.button(panel,a.getString(R.string.fps_base),v->{
                baseline=snapshot;dialog.dismiss();show(a);
            }));
            if(!running())secondary(Ui.button(panel,a.getString(R.string.fps_clear),v->{
                series=new FrameSeries();dialog.dismiss();
            }));
        }
        if(baseline!=null)secondary(Ui.button(panel,a.getString(R.string.fps_forget)+" · "+baseline.size(),v->{
            baseline=null;dialog.dismiss();show(a);
        }));
        dialog.show();Motion.rows(panel);
    }
}
