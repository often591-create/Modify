package com.often591.modify;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.transition.TransitionValues;
import android.transition.Visibility;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.animation.PathInterpolator;

/** An activity scene transition keeps the actual calling screen underneath the tool.
 * Only window-relative coordinates cross the activity boundary. No screenshots or view references. */
public final class Origin extends Visibility {
    private static final String KEY="com.often591.modify.origin";
    private final int[] bounds;
    private final int speed;
    Origin(int[] bounds,int speed){
        this.bounds=bounds;
        this.speed=speed;
        addTarget(android.R.id.content);
    }

    static int[] capture(Activity host,View card){
        if(card==null||!card.isAttachedToWindow()||!card.isShown())return null;
        View decor=host.getWindow().getDecorView();
        if(card.getRootView()!=decor||decor.getWidth()<=0||decor.getHeight()<=0)return null;
        Rect r=new Rect();
        if(!card.getGlobalVisibleRect(r)||r.width()<Ui.dp(host,16)||r.height()<Ui.dp(host,16))return null;
        return new int[]{r.left,r.top,r.right,r.bottom,decor.getWidth(),decor.getHeight()};
    }
    static boolean valid(int[] b){
        return b!=null&&b.length==6&&b[0]>=0&&b[1]>=0&&b[0]<b[2]&&b[1]<b[3]
                &&b[2]<=b[4]&&b[3]<=b[5]&&b[4]<=32768&&b[5]<=32768;
    }
    public static void open(Context context,View source,Intent intent){
        if(!(context instanceof Activity)){context.startActivity(intent);return;}
        Activity a=(Activity)context;
        Window window=a.getWindow();
        int[] b=capture(a,source);
        if(!valid(b)||!window.hasFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
                ||!ValueAnimator.areAnimatorsEnabled()||!a.getSharedPreferences("home",0).getBoolean("origin",true)
                ||intent.getComponent()==null||!a.getPackageName().equals(intent.getComponent().getPackageName())){
            a.startActivity(intent);return;
        }
        int speed=ToolProfiles.destinationSpeed(a,intent);
        if(speed==0){a.startActivity(intent);return;}
        window.setExitTransition(null);
        window.setReenterTransition(null);
        Bundle options=ActivityOptions.makeSceneTransitionAnimation(a).toBundle();
        a.startActivity(intent.putExtra(KEY,b),options);
    }
    private static int[] coordinates(Activity a){
        Intent intent=a.getIntent();
        if(intent==null||a.isTaskRoot()||a instanceof MainActivity)return null;
        try{
            int[] b=intent.getIntArrayExtra(KEY);
            return valid(b)?b:null;
        }catch(RuntimeException invalid){return null;}
    }
    static boolean active(Activity a){
        return a.getWindow().getReturnTransition() instanceof Origin;
    }
    static boolean prepare(Activity a){
        Window w=a.getWindow();
        if(!w.hasFeature(Window.FEATURE_ACTIVITY_TRANSITIONS))return false;
        int[] b=coordinates(a);
        if(b==null)return false;
        ViewGroup root=a.findViewById(android.R.id.content);
        if(root==null)return false;
        root.setTransitionGroup(true);
        if(root.getBackground()==null)root.setBackgroundColor(Desk.canvas(a));
        int speed=Motion.speed(a);
        w.setEnterTransition(new Origin(b,speed));
        w.setReturnTransition(new Origin(b,speed));
        w.setTransitionBackgroundFadeDuration(speed==2?145:275);
        w.setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
        return true;
    }
    @Override public Animator onAppear(ViewGroup scene,View v,TransitionValues start,TransitionValues end){
        return animate(v,true);
    }
    @Override public Animator onDisappear(ViewGroup scene,View v,TransitionValues start,TransitionValues end){
        return animate(v,false);
    }
    private Animator animate(View v,boolean opening){
        if(speed==0||!ValueAnimator.areAnimatorsEnabled()||v.getWidth()==0||v.getHeight()==0)return null;
        View decor=v.getRootView();
        if(decor.getWidth()!=bounds[4]||decor.getHeight()!=bounds[5]){
            // Rotation or split screen invalidated the old card position.
            return null;
        }
        int[] xy=new int[2];v.getLocationInWindow(xy);
        final int width=v.getWidth(),height=v.getHeight();
        Rect card=new Rect(bounds[0]-xy[0],bounds[1]-xy[1],bounds[2]-xy[0],bounds[3]-xy[1]);
        if(!card.intersect(0,0,width,height))return null;
        float minScale=Math.max((float)card.width()/width,(float)card.height()/height);
        float dx=card.exactCenterX()-width*.5f,dy=card.exactCenterY()-height*.5f;
        float corner=Ui.dp(v.getContext(),18);
        ViewOutlineProvider original=v.getOutlineProvider();
        boolean clipped=v.getClipToOutline();
        // Android hides transitioning views before creating the animator and restores them
        // in onTransitionStart. The temporary alpha is not the final content opacity.
        class Mask extends ViewOutlineProvider {
            float insetX,insetY,radius;
            @Override public void getOutline(View view,Outline out){
                int x=Math.round(insetX),y=Math.round(insetY);
                out.setRoundRect(x,y,width-x,height-y,radius);
            }
        }
        Mask mask=new Mask();
        v.setOutlineProvider(mask);v.setClipToOutline(true);
        ValueAnimator animator=ValueAnimator.ofFloat(opening?0:1,opening?1:0);
        animator.setDuration(speed==2?(opening?195:165):(opening?350:295));
        animator.setInterpolator(opening?new PathInterpolator(.2f,.74f,.18f,1):
                new PathInterpolator(.35f,0,.24f,1));
        ValueAnimator.AnimatorUpdateListener draw=frame->{
            float p=(float)frame.getAnimatedValue(),q=1-p;
            float scale=p+minScale*q;
            // A uniform scale keeps circles round while the rounded clip changes aspect ratio.
            mask.insetX=q*(width*minScale-card.width())/(2*scale);
            mask.insetY=q*(height*minScale-card.height())/(2*scale);
            mask.radius=corner*q/scale;
            v.invalidateOutline();
            v.setScaleX(scale);v.setScaleY(scale);
            v.setTranslationX(dx*q);v.setTranslationY(dy*q);
            v.setAlpha(Math.min(1,p*5));
        };
        animator.addUpdateListener(draw);
        animator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                v.setOutlineProvider(original);v.setClipToOutline(clipped);
                v.setScaleX(1);v.setScaleY(1);v.setTranslationX(0);v.setTranslationY(0);v.setAlpha(1f);
            }
        });
        animator.setCurrentPlayTime(0);
        return animator;
    }
}
