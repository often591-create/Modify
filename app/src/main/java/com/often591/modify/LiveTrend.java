package com.often591.modify;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import static com.often591.modify.Desk.*;

/** Two independent 0–100% series. Gaps are unknown readings, never interpolated. */
final class LiveTrend extends View {
    private static final int N=60;
    private final float[][] levels=new float[2][N];
    private final long[][] times=new long[2][N];
    private final int[] cpuSources=new int[N];
    private int referenceSource;
    private final int[] colors;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path stroke=new Path();
    private final TextView[] names=new TextView[2];
    private final String[] captions;
    private TextView stats;
    private float[] reference;
    private android.widget.Button mark;
    private android.app.AlertDialog inspection;
    private final float scale;
    private long intervalMs;
    public LiveTrend(Context c){this(c,true);}
    private LiveTrend(Context c,boolean standalone){
        super(c);scale=c.getResources().getDisplayMetrics().density;
        captions=new String[]{"CPU",c.getString(R.string.desk_ram)};
        colors=new int[]{blue(c),Ui.dark(c)?0xff65e4c4:0xff00846d};
        for(int i=0;i<names.length;i++)names[i]=label(c,"",14,colors[i],true);
        if(standalone)reset(MonitorLoop.Topic.CPU.intervalMillis);
    }
    static LiveTrend attachTo(LinearLayout parent) {return attachTo(parent,1);}
    static LiveTrend attachTo(LinearLayout parent,int multiplier) {
        Context c=parent.getContext();
        LiveTrend chart=new LiveTrend(c,false);
        LinearLayout card=staticPanel(parent);
        LinearLayout head=line(c,true);card.addView(head);
        head.addView(label(c,c.getString(R.string.desk_trends),16,ink(c),true),flex());
        head.addView(label(c,c.getString(R.string.desk_trend_note),11,Ui.muted(c),false));
        gap(card,12);LinearLayout stats=line(c,true);card.addView(stats);
        for(TextView name:chart.names)stats.addView(name,flex());
        gap(card,10);card.addView(chart,lp(-1,dp(c,99)));
        chart.stats=Ui.text(card,"",12);
        chart.mark=Ui.secondary(card,c.getString(R.string.power_mark),v->{
            if(chart.reference==null){
                float cpu=chart.levels[0][N-1],ram=chart.levels[1][N-1];
                if(Float.isNaN(cpu)&&Float.isNaN(ram)){
                    android.widget.Toast.makeText(c,R.string.power_wait,android.widget.Toast.LENGTH_SHORT).show();return;
                }
                chart.reference=new float[]{cpu,ram};
                chart.referenceSource=chart.cpuSources[N-1];
            }else chart.reference=null;
            ((android.widget.Button)v).setText(chart.reference==null?R.string.power_mark:R.string.power_mark_clear);
            chart.stats.setText(chart.summary());Motion.reveal(chart.stats,6,0);
            chart.invalidate();
        });
        Ui.secondary(card,c.getString(R.string.trend_replay),v->chart.inspect());
        chart.reset(MonitorLoop.Topic.CPU.intervalMillis*multiplier);
        return chart;
    }
    private void inspect(){
        Context c=getContext();
        ReadingWindow[] frozen={new ReadingWindow(levels[0],times[0],cpuSources),new ReadingWindow(levels[1],times[1])};
        final long cadence=intervalMs;
        android.widget.ScrollView scroll=new android.widget.ScrollView(c);
        LinearLayout body=line(c,false);pad(body,16,6);scroll.addView(body);
        Ui.text(body,c.getString(R.string.trend_hint),13);
        Ui.text(body,c.getString(R.string.trend_boundaries,2*cadence/1000),13);
        TextView title=Ui.text(body,"",16);
        android.widget.SeekBar limit=new android.widget.SeekBar(c);
        limit.setMax(100);limit.setProgress(80);body.addView(limit);
        android.widget.CheckBox only=new android.widget.CheckBox(c);only.setText(R.string.trend_only);body.addView(only);
        android.widget.CheckBox high=new android.widget.CheckBox(c);high.setText(R.string.trend_high);body.addView(high);
        android.widget.CheckBox segments=new android.widget.CheckBox(c);
        segments.setText(R.string.trend_segments);body.addView(segments);
        TextView joint=Ui.text(body,"",14);
        Ui.text(body,c.getString(R.string.depth_joint_note),13);
        TextView stats=Ui.text(body,"",14),details=Ui.text(body,"",14);details.setTextIsSelectable(true);
        java.text.DateFormat clock=java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM);
        java.util.Map<Long,String> labels=new java.util.HashMap<>();
        boolean mixedCpu=frozen[0].recent.stream().map(p->p.source).distinct().count()>1;
        for(ReadingWindow sample:frozen)for(ReadingWindow.Point p:sample.recent)
            labels.put(p.time,clock.format(new java.util.Date(p.time)));
        Runnable update=()->{
            int cut=limit.getProgress();
            title.setText(c.getString(R.string.trend_amount,cut));limit.setContentDescription(title.getText());
            ReadingWindow.Joint both=new ReadingWindow.Joint(frozen[0].runs(cut,cadence),frozen[1].runs(cut,cadence));
            StringBuilder overlap=new StringBuilder(c.getString(R.string.depth_joint)).append(" · ").append(both.invalidClock?"—":both.total+" ms");
            if(!both.invalidClock&&!both.spans.isEmpty()){
                long longest=0;
                for(long[] span:both.spans)longest=Math.max(longest,span[1]-span[0]);
                overlap.append(" · n ").append(both.spans.size()).append(" · max ").append(longest).append(" ms");
            }
            for(long[] span:both.spans)overlap.append('\n').append(ReadingWindow.cpuLabel((int)span[2])).append("  ")
                .append(labels.get(span[0])).append(" → ").append(labels.get(span[1])).append(" · ").append(span[1]-span[0]).append(" ms");
            joint.setText(overlap);
            StringBuilder totals=new StringBuilder(),rows=new StringBuilder();
            for(int i=0;i<frozen.length;i++){
                ReadingWindow samples=frozen[i];
                totals.append(captions[i]).append(" · ");
                totals.append(c.getString(R.string.sample_missing,samples.missing())).append('\n');
                ReadingWindow.Runs runs=samples.runs(cut,cadence);
                if(runs.sourceBreaks>0)
                    totals.append(c.getString(R.string.trend_source_break,runs.sourceBreaks)).append('\n');
                if(i==0&&mixedCpu)
                    totals.append(c.getString(R.string.lab_cpu)).append('\n');
                if(runs.delays+runs.clockBreaks>0)
                    totals.append(c.getString(R.string.trend_breaks,runs.delays,runs.clockBreaks)).append('\n');
                if(samples.recent.isEmpty()){totals.append("—\n");continue;}
                totals.append(c.getString(R.string.trend_spans,runs.aboveMs/1000.0,runs.observedMs/1000.0)).append('\n');
                if(runs.longest>0)totals.append(c.getString(R.string.sample_streak,runs.count,runs.longest,
                    labels.get(runs.start),labels.get(runs.end))).append('\n');
                totals.append(c.getString(R.string.trend_values,samples.recent.size(),samples.percentile(50),
                    samples.percentile(95),samples.atLeast(cut))).append('\n');
                if(segments.isChecked()){
                    rows.append(captions[i]).append(" · ").append(c.getString(R.string.trend_newest)).append('\n');
                    if(runs.count==0)rows.append(c.getString(R.string.trend_none)).append('\n');
                    for(int n=runs.count-1;n>=0;n--){
                        ReadingWindow.Segment s=runs.segments.get(n);
                        if(i==0)rows.append(ReadingWindow.cpuLabel(s.source)).append(" · ");
                        rows.append(c.getString(R.string.trend_segment,labels.get(s.start),labels.get(s.end),
                                s.samples,(s.end-s.start)/1000.0,s.peak)).append('\n');
                    }
                    rows.append('\n');continue;
                }
                rows.append(captions[i]).append(" · ").append(c.getString(high.isChecked()?R.string.trend_high:R.string.trend_newest)).append('\n');
                if(only.isChecked()&&runs.count==0)rows.append(c.getString(R.string.trend_none)).append('\n');
                for(ReadingWindow.Point point:high.isChecked()?samples.highest:samples.recent){
                    if(only.isChecked()&&point.percent<cut)continue;
                    rows.append(labels.get(point.time)).append("   ");
                    if(i==0)rows.append(ReadingWindow.cpuLabel(point.source)).append("   ");
                    rows.append(Math.round(point.percent*10)/10f).append('%').append(point.percent>=cut?"  ●\n":"\n");
                }
                rows.append('\n');
            }
            stats.setText(totals);details.setText(rows);
        };
        limit.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar bar,int value,boolean user){update.run();}
            public void onStartTrackingTouch(android.widget.SeekBar bar){}
            public void onStopTrackingTouch(android.widget.SeekBar bar){}
        });
        only.setOnCheckedChangeListener((v,on)->update.run());high.setOnCheckedChangeListener((v,on)->update.run());
        segments.setOnCheckedChangeListener((v,on)->{
            only.setEnabled(!on);high.setEnabled(!on);update.run();Motion.reveal(details,6,0);
        });
        update.run();
        inspection=new android.app.AlertDialog.Builder(c).setTitle(R.string.trend_replay).setView(scroll)
            .setOnDismissListener(dialog->{if(inspection==dialog)inspection=null;})
            .setPositiveButton(android.R.string.ok,null).show();
        Motion.rows(body);
    }
    void closeInspection(){
        if(inspection!=null)inspection.dismiss();
        inspection=null;
    }
    @Override protected void onDetachedFromWindow(){
        closeInspection();
        super.onDetachedFromWindow();
    }
    String summary(){
        StringBuilder text=new StringBuilder();
        for(int i=0;i<levels.length;i++){
            double sum=0,min=100,max=0;int count=0;
            for(float v:levels[i])if(!Float.isNaN(v)){sum+=v;min=Math.min(min,v);max=Math.max(max,v);count++;}
            if(count==0)continue;
            if(text.length()>0)text.append('\n');
            text.append(getContext().getString(R.string.mon_stats,captions[i],count,min,sum/count,max));
            if(i==0){
                int sources=0;
                for(int n=0;n<N;n++)if(!Float.isNaN(levels[0][n]))sources|=cpuSources[n];
                if(sources==3)text.append('\n').append(getContext().getString(R.string.lab_cpu));
            }
            if(reference!=null&&!Float.isNaN(reference[i])&&!Float.isNaN(levels[i][N-1])
                    &&(i!=0||referenceSource==cpuSources[N-1]))
                text.append('\n').append(getContext().getString(R.string.power_delta,captions[i],reference[i],
                        levels[i][N-1],levels[i][N-1]-reference[i]));
        }
        return text.toString();
    }
    void reset(long cadence){
        intervalMs=cadence;
        Arrays.fill(cpuSources,0);
        reference=null;
        if(mark!=null&&!getContext().getString(R.string.power_mark).contentEquals(mark.getText()))mark.setText(R.string.power_mark);
        for(int i=0;i<levels.length;i++){
            Arrays.fill(levels[i],Float.NaN);
            Arrays.fill(times[i],0L);
            String label="●  "+captions[i]+"   —";
            if(!label.contentEquals(names[i].getText()))names[i].setText(label);
        }
        if(stats!=null)stats.setText(summary());
        invalidate();
    }
    String csv(boolean includeSource){return ReadingWindow.csv(levels,times,includeSource?cpuSources:null);}
    void addCpu(Number input,long at,int source){
        System.arraycopy(cpuSources,1,cpuSources,0,N-1);cpuSources[N-1]=source;
        add(0,input,at);
    }
    void addRam(Number input,long at){add(1,input,at);}
    private void add(int idx,Number input,long at){
        float v=input==null?Float.NaN:input.floatValue();
        if(!(v>=0&&v<=100))v=Float.NaN;
        float[] a=levels[idx];System.arraycopy(a,1,a,0,N-1);a[N-1]=v;
        long[] t=times[idx];System.arraycopy(t,1,t,0,N-1);t[N-1]=at>0?at:System.currentTimeMillis();
        String s="●  "+captions[idx]+"   "+(Float.isNaN(v)?"—":Math.round(v)+"%");
        if(idx==0&&cpuSources[N-1]!=0)s+=" · "+ReadingWindow.cpuLabel(cpuSources[N-1]);
        if(!s.contentEquals(names[idx].getText()))names[idx].setText(s);
        if(stats!=null)stats.setText(summary());
        invalidate();
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float left=4*scale,top=6*scale,w=getWidth()-8*scale,h=getHeight()-top*2;
        pen.setColor(edge(getContext()));pen.setStrokeWidth(scale);
        for(int n=0;n<=4;n++)c.drawLine(left,top+h*n/4f,left+w,top+h*n/4f,pen);
        for(int j=0;j<2;j++){
            stroke.reset();boolean connect=false;
            pen.setColor(colors[j]);pen.setStrokeWidth(scale*2.3f);pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setStrokeJoin(Paint.Join.ROUND);pen.setStyle(Paint.Style.STROKE);
            if(reference!=null&&!Float.isNaN(reference[j])&&(j!=0||referenceSource==cpuSources[N-1])){
                float y=top+h*(1-reference[j]/100);
                pen.setAlpha(150);pen.setStrokeWidth(scale);
                for(float x=left;x<left+w;x+=8*scale)c.drawLine(x,y,Math.min(x+scale*4,left+w),y,pen);
                pen.setAlpha(255);pen.setStrokeWidth(scale*2.3f);
            }
            for(int n=0;n<N;n++){
                float value=levels[j][n];
                if(Float.isNaN(value)){connect=false;continue;}
                if(connect&&!ReadingWindow.connects(times[j][n-1],times[j][n],intervalMs))connect=false;
                if(connect&&j==0&&cpuSources[n-1]!=cpuSources[n])connect=false;
                float x=left+w*n/(N-1),y=top+h*(1f-value/100);
                if(connect)stroke.lineTo(x,y);else stroke.moveTo(x,y);
                if(!connect||n==N-1)c.drawCircle(x,y,n==N-1?scale*2:scale*.6f,pen);
                connect=true;
            }
            c.drawPath(stroke,pen);
        }
    }
    public void measurePage(com.often591.modify.PageStats p){
        for(int i=0;i<2;i++){
            String name=i==0?"CPU":"RAM";int all=0;
            java.util.List<Float> valid=new java.util.ArrayList<>();
            for(int n=0;n<N;n++)if(times[i][n]>0){
                all++;if(Float.isFinite(levels[i][n]))valid.add(levels[i][n]);
            }
            if(all>0){
                p.add(name+" · "+getContext().getString(R.string.field_channels),100d*valid.size()/all,"%");
                p.distribution(name,valid,"%");
            }
        }
    }
}
