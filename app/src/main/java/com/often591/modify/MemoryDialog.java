package com.often591.modify;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

final class MemoryDialog {
    static void show(Activity a,List<MemoryReview.Sample> samples){
        if(samples.isEmpty())return;
        Set<String> keys=new TreeSet<>();
        for(MemoryReview.Sample row:samples)keys.addAll(row.values.keySet());
        List<String> processes=new ArrayList<>(keys);
        processes.add(0,a.getString(R.string.pss_sum));
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=line(a,false);pad(box,16,6);scroll.addView(box);
        Ui.text(box,a.getString(R.string.pss_rules),13);
        Spinner pick=new Spinner(a);box.addView(pick,lp(-1,-2));
        pick.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,processes));
        TextView summary=Ui.text(box,"",15);
        Chart chart=new Chart(a);box.addView(chart,lp(-1,dp(a,145)));
        SeekBar slider=new SeekBar(a);slider.setContentDescription(a.getString(R.string.pss_cursor));
        slider.setMax(samples.size()-1);box.addView(slider,lp(-1,dp(a,48)));
        TextView point=Ui.text(box,"",15);
        Button peak=Ui.button(box,a.getString(R.string.pss_peak),v->slider.setProgress(chart.series.peak));
        Button jump=Ui.button(box,a.getString(R.string.pss_jump),v->slider.setProgress(chart.series.rise));
        secondary(jump);
        Button copy=Ui.button(box,a.getString(R.string.pss_copy),
            v->copyReport(a,a.getString(R.string.pss_title),chart.series.csv()));secondary(copy);
        SeekBar.OnSeekBarChangeListener seek=new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int pos,boolean user){
                MemoryReview.Series s=chart.series;
                if(s==null)return;
                chart.selected=pos;chart.invalidate();
                String value="#"+(pos+1)+" · "+LabRun.fmt(s.time[pos]/1000d)+" s · "+(s.value[pos]<0?"—":s.value[pos]+" KiB");
                if(s.linked[pos])value+="\nΔ "+(s.value[pos]-s.value[pos-1])+" KiB";
                point.setText(value);
            }
        };
        slider.setOnSeekBarChangeListener(seek);
        java.util.function.IntConsumer update=pos->{
            MemoryReview.Series s=new MemoryReview.Series(samples,pos==0?null:processes.get(pos));
            chart.series=s;
            String text=a.getString(R.string.pss_count,s.count,samples.size(),s.segments);
            if(s.count>0)text+="\n"+a.getString(R.string.lab_average)+" "+Math.round(s.mean)+" KiB · P95 "+s.p95+" KiB"+
                "\nMAX "+s.value[s.peak]+" KiB";
            if(s.rise>=0)text+="\n"+a.getString(R.string.pss_jump)+" +"+s.gain+" KiB";
            summary.setText(text);chart.setContentDescription(text);
            peak.setEnabled(s.peak>=0);jump.setEnabled(s.rise>=0);
            slider.setProgress(samples.size()-1);seek.onProgressChanged(slider,samples.size()-1,false);
            Motion.reveal(chart,5,0);
        };
        pick.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){update.accept(pos);}
        });
        update.accept(0);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.pss_title).setView(scroll)
            .setPositiveButton(android.R.string.ok,null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private static final class Chart extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        MemoryReview.Series series;
        int selected;
        Chart(Activity a){super(a);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            MemoryReview.Series s=series;
            if(s==null||s.peak<0)return;
            float margin=dp(getContext(),6),w=getWidth()-2*margin,h=getHeight()-2*margin;
            long last=Math.max(1,s.time[s.time.length-1]),top=Math.max(1,s.value[s.peak]);
            paint.setColor(edge(getContext()));paint.setStrokeWidth(dp(getContext(),1));
            for(int i=0;i<=4;i++)canvas.drawLine(margin,margin+h*i/4,margin+w,margin+h*i/4,paint);
            float px=0,py=0;
            for(int i=0;i<s.time.length;i++){
                float x=margin+w*s.time[i]/last;
                if(i==selected){paint.setColor(ink(getContext()));canvas.drawLine(x,margin,x,margin+h,paint);}
                if(s.value[i]<0)continue;
                float y=margin+h*(1-(float)s.value[i]/top);
                paint.setColor(blue(getContext()));
                if(s.linked[i])canvas.drawLine(px,py,x,y,paint);
                canvas.drawCircle(x,y,dp(getContext(),i==selected?5:2),paint);
                px=x;py=y;
            }
        }
    }
}
