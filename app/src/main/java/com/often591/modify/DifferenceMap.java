package com.often591.modify;

import android.app.Activity;
import android.graphics.*;
import android.view.View;
import android.widget.*;
import static com.often591.modify.Desk.*;

final class DifferenceMap extends View {
    private ByteCompare data;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int selected;
    public DifferenceMap(android.content.Context c){
        super(c);setContentDescription(c.getString(R.string.diff_map));
    }
    static void attach(Activity a,LinearLayout box,ByteCompare data){
        Ui.section(box,a.getString(R.string.diff_map));
        if(data.longest>0)Ui.text(box,a.getString(R.string.diff_long)+"  0x"+Long.toHexString(data.longestStart)
            +" · "+data.longest+" B\n"+a.getString(R.string.diff_extra)+"  "+data.tail+" B",14);
        Ui.text(box,a.getString(R.string.diff_explain),13);
        DifferenceMap chart=new DifferenceMap(a);chart.data=data;box.addView(chart,lp(-1,dp(a,105)));
        SeekBar cursor=new SeekBar(a);cursor.setMax(data.bins()-1);
        cursor.setContentDescription(a.getString(R.string.diff_map));box.addView(cursor,lp(-1,dp(a,48)));
        TextView details=Ui.text(box,"",14);
        SeekBar.OnSeekBarChangeListener listener=new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
            public void onProgressChanged(SeekBar bar,int pos,boolean user){
                chart.selected=pos;chart.invalidate();
                long start=pos*data.width,n=data.size(pos),changed=data.changedBytes[pos];
                String line="0x"+Long.toHexString(start)+" – 0x"+Long.toHexString(start+n-1)
                    +"\n"+changed+" / "+n+" B · "+LabRun.fmt(100d*changed/n)+"%";
                details.setText(line);
            }
        };
        cursor.setOnSeekBarChangeListener(listener);
        int first=data.ranges.isEmpty()?0:(int)(data.ranges.get(0).start/data.width);
        cursor.setProgress(first);listener.onProgressChanged(cursor,first,false);
        if(data.differences>0)secondary(Ui.button(box,a.getString(R.string.diff_next),v->{
            for(int i=1;i<=data.bins();i++){
                int bin=(chart.selected+i)%data.bins();
                if(data.changedBytes[bin]>0){cursor.setProgress(bin);break;}
            }
        }));
        secondary(Ui.button(box,a.getString(R.string.diff_csv),v->copyReport(a,a.getString(R.string.diff_map),data.csv())));
    }
    @Override protected void onDraw(Canvas canvas){
        if(data==null||data.bins()==0)return;
        float step=getWidth()/(float)data.bins(),height=getHeight();
        for(int i=0;i<data.bins();i++){
            float left=i*step,right=(i+1)*step-Math.min(step*.2f,2);
            paint.setColor(i==selected?Ui.muted(getContext()):edge(getContext()));
            canvas.drawRect(left,0,right,height,paint);
            if(data.changedBytes[i]==0)continue;
            paint.setColor(i==selected?ink(getContext()):blue(getContext()));
            float h=(float)(height*(double)data.changedBytes[i]/data.size(i));
            canvas.drawRect(left,height-Math.max(2,h),right,height,paint);
        }
    }
}
