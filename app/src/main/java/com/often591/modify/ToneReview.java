package com.often591.modify;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;

final class ToneReview {
    private static final class Sample {
        final int[] colors;
        final int width,height;
        Sample(int[] colors,int width,int height){this.colors=colors;this.width=width;this.height=height;}
    }
    private static Sample sample(Bitmap source,ColorFilter filter){
        int width=source.getWidth(),height=source.getHeight();
        double factor=Math.min(1,192.0/Math.max(width,height));
        int w=Math.max(1,(int)Math.round(width*factor)),h=Math.max(1,(int)Math.round(height*factor));
        Bitmap small=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try{
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);paint.setColorFilter(filter);
            new Canvas(small).drawBitmap(source,null,new Rect(0,0,w,h),paint);
            int[] pixels=new int[w*h];small.getPixels(pixels,0,w,0,0,w,h);
            return new Sample(pixels,w,h);
        }finally{small.recycle();}
    }
    private static void region(Activity a,Sample before,Sample after){
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=Desk.line(a,false);Desk.pad(box,16,6);scroll.addView(box);
        Ui.text(box,a.getString(R.string.depth_roi_note),13);
        ImageView preview=new ImageView(a);
        Bitmap base=Bitmap.createBitmap(after.colors,after.width,after.height,Bitmap.Config.ARGB_8888);
        Bitmap display=base.copy(Bitmap.Config.ARGB_8888,true);
        preview.setImageBitmap(display);box.addView(preview,Desk.lp(-1,Ui.dp(a,150)));
        Canvas canvas=new Canvas(display);
        Paint stroke=new Paint();stroke.setStyle(Paint.Style.STROKE);stroke.setColor(0xffffc348);
        TextView result=Ui.text(box,"",14);
        LinearLayout presets=Desk.line(a,true);box.addView(presets);
        SeekBar[] bars=new SeekBar[4];
        String[] names={"X₁","X₂","Y₁","Y₂"};
        for(int i=0;i<4;i++){
            LinearLayout row=Desk.line(a,true);box.addView(row);
            Ui.text(row,names[i],14);
            bars[i]=new SeekBar(a);bars[i].setMax(100);bars[i].setContentDescription(names[i]);
            bars[i].setProgress(i%2==0?0:100);row.addView(bars[i],new LinearLayout.LayoutParams(0,Ui.dp(a,44),1));
        }
        Runnable render=()->{
            RegionStats s=new RegionStats(before.colors,after.colors,after.width,bars[0].getProgress(),
                bars[1].getProgress(),bars[2].getProgress(),bars[3].getProgress());
            canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
            canvas.drawBitmap(base,0,0,null);
            canvas.drawRect(s.rect[0]+.5f,s.rect[1]+.5f,s.rect[2]-.5f,s.rect[3]-.5f,stroke);
            preview.invalidate();
            StringBuilder out=new StringBuilder("X "+bars[0].getProgress()+"–"+bars[1].getProgress()+"% · Y "+
                bars[2].getProgress()+"–"+bars[3].getProgress()+"% · n "+s.count);
            if(s.count==0)out.append("\n").append(a.getString(R.string.depth_none));
            else for(int k=0;k<4;k++)out.append(String.format(java.util.Locale.ROOT,
                "\n%c  %.1f → %.1f  Δ %+.1f\nσ %.1f → %.1f   (0/255) %d → %d","YRGB".charAt(k),s.mean(0,k),s.mean(1,k),
                s.mean(1,k)-s.mean(0,k),s.deviation(0,k),s.deviation(1,k),s.clipped[0][k],s.clipped[1][k]));
            result.setText(out);
        };
        for(int i=0;i<4;i++){
            int pos=i;
            bars[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar b){}
                public void onStopTrackingTouch(SeekBar b){}
                public void onProgressChanged(SeekBar bar,int value,boolean user){
                    int other=bars[pos^1].getProgress();
                    int bounded=pos%2==0?Math.min(value,other-1):Math.max(value,other+1);
                    if(value!=bounded){bar.setProgress(bounded);return;}
                    render.run();
                }
            });
        }
        for(int margin:new int[]{0,25}){
            Button b=Ui.button(presets,a.getString(margin==0?R.string.depth_roi_reset:R.string.depth_roi_center),v->{
                bars[0].setProgress(0);bars[2].setProgress(0);
                bars[1].setProgress(100-margin);bars[3].setProgress(100-margin);
                bars[0].setProgress(margin);bars[2].setProgress(margin);
            });
            Desk.secondary(b);b.setLayoutParams(Desk.flex());
        }
        render.run();
        new AlertDialog.Builder(a).setTitle(R.string.depth_roi).setView(scroll)
            .setNeutralButton(android.R.string.copy,(d,i)->Desk.copyReport(a,"RGB",result.getText().toString()))
            .setPositiveButton(android.R.string.ok,null).show();
    }
    static void show(Activity a,Bitmap source,ColorFilter filter){
        Sample before=sample(source,null),after=sample(source,filter);
        ToneBins[] pair={new ToneBins(before.colors),new ToneBins(after.colors)};
        int[] colors={Desk.blue(a),0xffdb514c,0xff169c74,0xff4978ef};
        ScrollView scroll=new ScrollView(a);LinearLayout body=Desk.line(a,false);scroll.addView(body);Desk.pad(body,16,6);
        Ui.text(body,a.getString(R.string.tone_note),13);
        Desk.secondary(Ui.button(body,a.getString(R.string.pixel_title),v->PixelScope.show(a,source,filter)));
        Desk.secondary(Ui.button(body,a.getString(R.string.depth_roi),v->region(a,before,after)));
        Spinner channels=new Spinner(a);body.addView(channels);
        channels.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,
            a.getResources().getStringArray(R.array.tone_channels)));
        LinearLayout graphs=Desk.line(a,false);body.addView(graphs);
        Runnable update=()->{
            int channel=Math.max(0,channels.getSelectedItemPosition());
            graphs.removeAllViews();
            ClipMap map=new ClipMap(before.colors,after.colors,channel);
            if(map.valid>0){
                Ui.section(graphs,a.getString(R.string.clip_map_title));
                ImageView image=new ImageView(a);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                image.setImageBitmap(Bitmap.createBitmap(map.overlay,after.width,after.height,Bitmap.Config.ARGB_8888));
                image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                graphs.addView(image,Desk.lp(-1,Ui.dp(a,168)));
                Ui.text(graphs,a.getString(R.string.clip_map_note,map.low,map.high,map.valid),14);
            }
            int highest=1;
            for(ToneBins bins:pair)for(int value:bins.values[channel])highest=Math.max(highest,value);
            final float scale=(float)Math.sqrt(highest);
            for(int i=0;i<pair.length;i++){
                ToneBins bins=pair[i];
                Ui.section(graphs,a.getString(i==0?R.string.photo_original:R.string.tone_after));
                if(bins.pixels==0){Ui.text(graphs,a.getString(R.string.tone_none),14);continue;}
                Sample sample=i==0?before:after;
                Ui.text(graphs,a.getString(R.string.grade_scope),13);
                for(boolean parade:new boolean[]{false,true}){
                    int[] plot=Waveform.raster(sample.colors,sample.width,channel,parade);
                    ImageView trace=new ImageView(a);
                    trace.setBackgroundColor(0xff101621);
                    trace.setScaleType(ImageView.ScaleType.FIT_XY);
                    trace.setImageBitmap(Bitmap.createBitmap(plot,plot.length/256,256,Bitmap.Config.ARGB_8888));
                    trace.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    graphs.addView(trace,Desk.lp(-1,Ui.dp(a,112)));
                }
                View graph=new View(a){
                    final Paint pen=new Paint();
                    @Override protected void onDraw(Canvas canvas){
                        canvas.drawColor(Desk.tint(a));pen.setColor(colors[channel]);
                        float step=getWidth()/256f;
                        for(int b=0;b<256;b++){
                            float h=getHeight()*(float)Math.sqrt(bins.values[channel][b])/scale;
                            canvas.drawRect(b*step,getHeight()-h,(b+1)*step,getHeight(),pen);
                        }
                    }
                };
                graph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                graphs.addView(graph,Desk.lp(-1,Ui.dp(a,88)));
                Ui.text(graphs,a.getString(R.string.tone_values,bins.pixels,bins.percentile(channel,5),
                    bins.percentile(channel,50),bins.percentile(channel,95))+"\n"+
                    a.getString(R.string.tone_clip,bins.edge(channel,0),bins.edge(channel,250)),14);
            }
            Motion.rows(graphs);
        };
        channels.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){update.run();}
            public void onNothingSelected(AdapterView<?> p){}
        });
        update.run();
        new AlertDialog.Builder(a).setTitle(R.string.tone_title).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
    }
}
