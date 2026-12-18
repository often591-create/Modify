package com.often591.modify;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.IntSupplier;
import static com.often591.modify.Desk.*;

/** Local-only preview. No real tool is launched and nothing is saved by this control. */
final class ZoomPicker {
    final LinearLayout box;
    private final Spinner styles;
    private final boolean individual;
    private final IntSupplier speed;
    private final FrameLayout stage;
    private final LinearLayout home,page;
    private final ImageView anchor;
    private final ToolCatalog.Tool tool;
    private ValueAnimator animation;
    private final Runnable close=()->run(false);

    ZoomPicker(LinearLayout parent,ToolCatalog.Tool item,int selected,IntSupplier speed){
        Context c=parent.getContext();
        this.speed=speed;
        individual=item!=null;
        tool=individual?item:ToolCatalog.byName("CONVERT");
        box=line(c,false);parent.addView(box,lp(-1,-2));
        Ui.section(box,c.getString(R.string.zoom_title));
        ArrayList<String> labels=new ArrayList<>(Arrays.asList(c.getResources().getStringArray(R.array.zoom_styles)));
        if(individual)labels.add(0,c.getString(R.string.profile_global));
        styles=new Spinner(c);styles.setTag("zoom.styles");
        styles.setAdapter(new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,labels));
        styles.setSelection(individual&&selected<0?0:ZoomMotion.safe(selected)+(individual?1:0));
        box.addView(styles,lp(-1,-2));
        stage=new FrameLayout(c);stage.setTag("zoom.stage");
        stage.setContentDescription(c.getString(R.string.zoom_play));
        stage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        stage.setBackground(Ui.round(0xff111a2d,16,c));stage.setClipToOutline(true);
        box.addView(stage,lp(-1,dp(c,134)));
        home=line(c,false);home.setGravity(Gravity.CENTER);
        home.setBackground(Ui.round(Desk.canvas(c),16,c));
        stage.addView(home,new FrameLayout.LayoutParams(-1,-1));
        anchor=ToolArtwork.badge(c,tool,34);
        for(int row=0;row<2;row++){
            LinearLayout strip=line(c,true);
            home.addView(strip,lp(-2,-2));
            if(row==0)gap(home,14);
            for(int col=0;col<4;col++){
                if(col>0)gap(strip,16);
                ImageView glyph=row==1&&col==2?anchor:ToolArtwork.badge(c,ToolCatalog.ALL[4*row+col],34);
                strip.addView(glyph,lp(dp(c,34),dp(c,34)));
            }
        }
        page=line(c,false);page.setBackgroundColor(paper(c));pad(page,16,10);
        LinearLayout header=line(c,true);page.addView(header,lp(-1,-2));
        header.addView(ToolArtwork.badge(c,tool,30),lp(dp(c,30),dp(c,30)));gap(header,10);
        header.addView(single(label(c,c.getString(tool.title),16,ink(c),true)),flex());
        for(int i=0;i<3;i++){
            gap(page,11);
            View bar=new View(c);bar.setBackground(Ui.round(i==2?bright(c):edge(c),9,c));
            page.addView(bar,lp(i==1?dp(c,104):-1,dp(c,i==2?18:7)));
        }
        stage.addView(page,new FrameLayout.LayoutParams(-1,-1));
        page.setVisibility(View.INVISIBLE);
        stage.setOnClickListener(v->play());
        TextView link=Ui.text(box,c.getString(R.string.zoom_play),14);
        link.setGravity(Gravity.CENTER);link.setMinHeight(dp(c,44));link.setTextColor(blue(c));
        link.setOnClickListener(v->play());
        Ui.text(box,c.getString(R.string.zoom_explain),12);
        styles.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> p,View v,int i,long id){play();}
            @Override public void onNothingSelected(AdapterView<?> p){}
        });
        stage.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){}
            @Override public void onViewDetachedFromWindow(View v){stop();}
        });
    }
    int selection(){return styles.getSelectedItemPosition()-(individual?1:0);}
    void enabled(boolean on){
        if(!on)stop();
        box.setVisibility(on?View.VISIBLE:View.GONE);
    }
    void stop(){
        stage.removeCallbacks(close);
        ValueAnimator old=animation;animation=null;
        if(old!=null)old.cancel();
        page.setVisibility(View.INVISIBLE);
    }
    void play(){
        stop();
        if(!stage.isShown()||stage.getWidth()==0)return;
        run(true);
    }
    private void run(boolean opening){
        int mode=selection();
        if(mode<0)mode=ZoomMotion.safe(stage.getContext().getSharedPreferences("home",0)
                .getInt(ZoomMotion.KEY,ZoomMotion.SOFT));
        Rect r=new Rect(0,0,anchor.getWidth(),anchor.getHeight());
        stage.offsetDescendantRectToMyCoords(anchor,r);
        int s=speed.getAsInt();
        if(s<0)s=stage.getContext().getSharedPreferences("home",0).getInt("motion",1);
        animation=ZoomMotion.create(page,home,r,tool,mode,s,opening);
        if(animation==null){stop();return;}
        page.setVisibility(View.VISIBLE);
        animation.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                if(a!=animation)return;
                animation=null;
                if(opening)stage.postDelayed(close,460);
                else page.setVisibility(View.INVISIBLE);
            }
        });
        animation.start();
    }
}
