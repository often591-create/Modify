package com.often591.modify.wifi.ui;

import android.content.Context;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Fmt;
import com.often591.modify.wifi.service.TransferTrace;

/** Interactive inspection of a frozen snapshot. Live receipt never shifts the endpoints. */
final class TransferReview {
    final ScrollView view;
    private final TransferTrace.Window source;
    private final TransferGraph graph;
    private final TextView range,stats,rows;
    private final SeekBar first,last;
    private boolean dragging;

    TransferReview(Context context,TransferTrace.Window source){
        view=new ScrollView(context);
        this.source=source;
        LinearLayout body=new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        int inset=Ui.dp(context,18);
        body.setPadding(inset,0,inset,inset);
        view.addView(body);
        graph=new TransferGraph(context);
        graph.show(source);
        body.addView(graph,Ui.match(Ui.dp(context,96)));
        range=Ui.body(context,"");body.addView(range);
        body.addView(Ui.note(context,context.getString(R.string.trace_guide)));
        first=slider(body,R.string.trace_begin);
        last=slider(body,R.string.trace_finish);
        last.setProgress(last.getMax());
        Button stall=Ui.button(context,context.getString(R.string.trace_stall),
                v->select(source.longestStart,source.longestEnd));
        stall.setTag("trace.stall");
        stall.setEnabled(source.longestStart>=0);
        body.addView(stall);
        body.addView(Ui.button(context,context.getString(R.string.depth_slow),tap->{
            android.widget.EditText limit=new android.widget.EditText(context);
            limit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            limit.setText(String.format(java.util.Locale.ROOT,"%d",128));limit.selectAll();
            android.app.AlertDialog prompt=new android.app.AlertDialog.Builder(context)
                .setTitle(R.string.depth_slow).setMessage(R.string.depth_slow_tip).setView(limit)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).show();
            prompt.getButton(-1).setOnClickListener(go->{
                String raw=limit.getText().toString().trim().replace(',','.');
                if(!raw.matches("[0-9]{1,10}(?:\\.[0-9]{1,4})?")){limit.setError("0 – 9999999999 KiB/s");return;}
                java.util.List<int[]> found=source.slow(Double.parseDouble(raw)*1024);
                if(found.isEmpty()){limit.setError(context.getString(R.string.depth_none));return;}
                String[] labels=new String[found.size()];
                for(int i=0;i<labels.length;i++){
                    int[] span=found.get(i);
                    TransferTrace.Window w=source.slice(span[0],span[1]);
                    labels[i]="#"+(span[0]+1)+" – "+(span[1]+1)+" · "+context.getString(R.string.transfer_attempt,w.samples[0].attempt)
                        +"\n"+Math.round(w.duration/1e6)+" ms · "+Fmt.rate(w.mean)+" · "+Fmt.size(w.received);
                }
                prompt.dismiss();
                if(context instanceof android.app.Activity)
                    com.often591.modify.SearchPicker.show((android.app.Activity)context,R.string.depth_slow,
                        java.util.Arrays.asList(labels),i->select(found.get(i)[0],found.get(i)[1]));
                else new android.app.AlertDialog.Builder(context).setTitle(R.string.depth_slow)
                    .setItems(labels,(d,i)->select(found.get(i)[0],found.get(i)[1])).show();
            });
        }));
        body.addView(Ui.button(context,context.getString(R.string.trace_restore),
                v->select(0,source.samples.length-1)));
        stats=Ui.body(context,"");body.addView(stats);
        body.addView(Ui.note(context,context.getString(R.string.transfer_explain)));
        rows=Ui.body(context,"");rows.setTextIsSelectable(true);body.addView(rows);
        SeekBar.OnSeekBarChangeListener listener=new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int progress,boolean user){
                if(!user)return;
                if(first.getProgress()>last.getProgress()){
                    if(bar==first)last.setProgress(progress);else first.setProgress(progress);
                }
                render();
            }
            @Override public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            @Override public void onStopTrackingTouch(SeekBar bar){dragging=false;render();}
        };
        first.setOnSeekBarChangeListener(listener);
        last.setOnSeekBarChangeListener(listener);
        render();
    }
    private SeekBar slider(LinearLayout body,int title){
        Context c=view.getContext();
        body.addView(Ui.note(c,c.getString(title)));
        SeekBar slider=new SeekBar(c);
        slider.setMax(source.samples.length-1);
        slider.setEnabled(source.samples.length>1);
        slider.setContentDescription(c.getString(title));
        body.addView(slider,Ui.match(Ui.dp(c,48)));
        return slider;
    }
    private void select(int from,int to){
        if(from<0)return;
        first.setProgress(from);last.setProgress(to);render();
        view.smoothScrollTo(0,0);
    }
    TransferTrace.Window selected(){return source.slice(first.getProgress(),last.getProgress());}
    private void render(){
        Context c=view.getContext();
        int start=first.getProgress(),end=last.getProgress();
        graph.highlight(start,end);
        TransferTrace.Window w=selected();
        range.setText(c.getString(R.string.trace_range,start+1,end+1,source.samples.length,Fmt.size(w.received)));
        if(dragging)return;
        String summary=c.getString(R.string.transfer_elapsed,w.attempts,w.duration/1e9,Fmt.rate(w.mean))
                +"\n"+c.getString(R.string.transfer_idle,w.zero/1e9,w.longest/1e9)
                +"\n"+c.getString(R.string.trace_weighted,Fmt.rate(w.percentile(10)),
                        Fmt.rate(w.percentile(50)),Fmt.rate(w.percentile(90)));
        long active=w.duration-w.zero;
        String detail=active==0?c.getString(R.string.trace_no_data):
                c.getString(R.string.trace_active,100.0*active/w.duration,Fmt.rate(w.received*1e9/active));
        stats.setText(android.text.TextUtils.concat(summary,"\n",detail));
        StringBuilder lines=new StringBuilder();
        int prior=-1,index=start;
        for(TransferTrace.Interval row:w.samples){
            if(row.attempt!=prior){
                if(lines.length()>0)lines.append("\n\n");
                prior=row.attempt;lines.append(c.getString(R.string.transfer_attempt,prior));
            }
            lines.append('\n').append(c.getString(R.string.trace_row,++index,Math.round(row.nanos/1e6),
                    Fmt.size(row.bytes),Fmt.rate(row.rate())));
        }
        rows.setText(lines);
    }
}
