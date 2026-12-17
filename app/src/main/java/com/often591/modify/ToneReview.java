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
    static void show(Activity a,Bitmap source,ColorFilter filter){
        Sample before=sample(source,null),after=sample(source,filter);
        ToneBins[] pair={new ToneBins(before.colors),new ToneBins(after.colors)};
        int[] colors={Desk.blue(a),0xffdb514c,0xff169c74,0xff4978ef};
        ScrollView scroll=new ScrollView(a);LinearLayout body=Desk.line(a,false);scroll.addView(body);Desk.pad(body,16,6);
        Ui.text(body,a.getString(R.string.tone_note),13);
        Desk.secondary(Ui.button(body,a.getString(R.string.pixel_title),v->PixelScope.show(a,source,filter)));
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
