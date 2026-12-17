package com.often591.modify;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static com.often591.modify.Desk.*;

// Constructed only with an open editor bitmap and its active filter. Never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
final class PixelScope extends View {
    private final Bitmap source,point=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
    private final Canvas sampler=new Canvas(point);
    private final Rect target=new Rect(0,0,1,1);
    private final Paint paint=new Paint(),cursor=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds=new RectF();
    private final SeekBar x,y;
    private final TextView values,contrast;
    private final View left,right;
    private int[] pinned;
    private PixelScope(Activity a,LinearLayout body,Bitmap bitmap,ColorFilter filter){
        super(a);source=bitmap;paint.setColorFilter(filter);
        setContentDescription(a.getString(R.string.pixel_title));setClickable(true);
        body.addView(this,lp(-1,dp(a,220)));
        x=axis(body,"X",bitmap.getWidth());y=axis(body,"Y",bitmap.getHeight());
        LinearLayout colors=line(a,true);body.addView(colors);
        left=new View(a);right=new View(a);
        for(View v:new View[]{left,right})colors.addView(v,new LinearLayout.LayoutParams(0,dp(a,28),1));
        values=Ui.text(body,"",14);values.setTextIsSelectable(true);values.setTypeface(Typeface.MONOSPACE);
        contrast=Ui.text(body,"",14);
        Ui.button(body,a.getString(R.string.pixel_pin),v->{
            pinned=pinned==null?new int[]{x.getProgress(),y.getProgress(),sample(false),sample(true)}:null;
            ((Button)v).setText(pinned==null?R.string.pixel_pin:R.string.pixel_unpin);update();
        });
        Ui.text(body,a.getString(R.string.pixel_note),13);update();
    }
    static void show(Activity a,Bitmap bitmap,ColorFilter filter){
        ScrollView scroll=new ScrollView(a);LinearLayout body=line(a,false);pad(body,16,6);scroll.addView(body);
        PixelScope scope=new PixelScope(a,body,bitmap,filter);
        new AlertDialog.Builder(a).setTitle(R.string.pixel_title).setView(scroll)
            .setPositiveButton(android.R.string.ok,null).show();Motion.reveal(scope,6,0);
    }
    private SeekBar axis(LinearLayout body,String title,int length){
        LinearLayout row=line(getContext(),true);body.addView(row);
        Ui.text(row,title,14);
        SeekBar bar=new SeekBar(getContext());bar.setMax(length-1);bar.setProgress(length/2);
        bar.setContentDescription(title);row.addView(bar,flex());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int pos,boolean user){if(user)update();}
        });return bar;
    }
    private int sample(boolean edited){
        int u=x.getProgress(),v=y.getProgress();
        if(!edited)return source.getPixel(u,v);
        point.eraseColor(Color.TRANSPARENT);sampler.drawBitmap(source,new Rect(u,v,u+1,v+1),target,paint);
        return point.getPixel(0,0);
    }
    private static double linear(double channel){
        double c=channel/255d;
        return c<=.04045?c/12.92:Math.pow((c+.055)/1.055,2.4);
    }
    private static double luma(int rgb){
        return .2126*linear(Color.red(rgb))+.7152*linear(Color.green(rgb))+.0722*linear(Color.blue(rgb));
    }
    static String ratio(int a,int b){
        if(Color.alpha(a)!=255||Color.alpha(b)!=255)return "—";
        double x=luma(a),y=luma(b);
        return String.format(Locale.ROOT,"%.2f:1",(Math.max(x,y)+.05)/(Math.min(x,y)+.05));
    }
    private static String labelColor(int c){
        return String.format(Locale.ROOT,"#%08X  RGB %d %d %d",c,Color.red(c),Color.green(c),Color.blue(c));
    }
    private void update(){
        int a=sample(false),b=sample(true);left.setBackgroundColor(a);right.setBackgroundColor(b);
        String text="X "+x.getProgress()+"   Y "+y.getProgress()+"\n"+getContext().getString(R.string.photo_original)+
            "\n"+labelColor(a)+"\n"+getContext().getString(R.string.tone_after)+"\n"+labelColor(b);
        values.setText(text);
        String detail=pinned==null?"":"("+pinned[0]+", "+pinned[1]+")   "+getContext().getString(R.string.pixel_ratio)+
            "\n"+ratio(a,pinned[2])+" → "+ratio(b,pinned[3]);
        contrast.setText(detail);invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_UP){
            if(bounds.contains(e.getX(),e.getY())){
                x.setProgress((int)((e.getX()-bounds.left)*source.getWidth()/bounds.width()));
                y.setProgress((int)((e.getY()-bounds.top)*source.getHeight()/bounds.height()));update();
            }
            performClick();
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float scale=Math.min(getWidth()/(float)source.getWidth(),getHeight()/(float)source.getHeight());
        float w=source.getWidth()*scale,h=source.getHeight()*scale;
        bounds.set(0,0,w,h);bounds.offset((getWidth()-w)/2,(getHeight()-h)/2);
        canvas.drawBitmap(source,null,bounds,paint);
        cursor.setStyle(Paint.Style.STROKE);
        if(pinned!=null)circle(canvas,pinned[0],pinned[1],scale,Color.YELLOW);
        circle(canvas,x.getProgress(),y.getProgress(),scale,Color.WHITE);
    }
    private void circle(Canvas c,int u,int v,float scale,int color){
        float px=bounds.left+(u+.5f)*scale,py=bounds.top+(v+.5f)*scale;
        cursor.setColor(Color.BLACK);cursor.setStrokeWidth(dp(getContext(),3));c.drawCircle(px,py,dp(getContext(),8),cursor);
        cursor.setColor(color);cursor.setStrokeWidth(dp(getContext(),1));c.drawCircle(px,py,dp(getContext(),8),cursor);
    }
}
