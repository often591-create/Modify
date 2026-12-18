package com.often591.modify;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.transition.TransitionValues;
import android.transition.Visibility;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.AnimationUtils;
import android.view.animation.AnimationSet;
import android.view.animation.ScaleAnimation;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;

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
        w.setTransitionBackgroundFadeDuration(duration(speed,false));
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
        float scale=startScale(card.width(),card.height(),width,height);
        float dx=card.exactCenterX()-width*.5f,dy=card.exactCenterY()-height*.5f;
        ValueAnimator animator=ValueAnimator.ofFloat(opening?0f:1f,opening?1f:0f);
        animator.setDuration(duration(speed,opening));
        animator.setInterpolator(AnimationUtils.loadInterpolator(v.getContext(),android.R.interpolator.fast_out_slow_in));
        animator.addUpdateListener(frame->{
            float p=(float)frame.getAnimatedValue();
            float zoom=scale+(1f-scale)*p;
            // Move and scale the entire page together. Never reshape or crop its contents.
            v.setScaleX(zoom);v.setScaleY(zoom);
            v.setTranslationX(dx*(1f-p));v.setTranslationY(dy*(1f-p));
            v.setAlpha(Math.min(1f,p*3f));
        });
        animator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                // The platform can temporarily hide the root before calling onAppear.
                v.setScaleX(1f);v.setScaleY(1f);
                v.setTranslationX(0f);v.setTranslationY(0f);v.setAlpha(1f);
            }
        });
        animator.setCurrentPlayTime(0);
        return animator;
    }
    static float startScale(int cardWidth,int cardHeight,int width,int height){
        // A wide one-line row must not start at full scale. Keep the initial
        // frame small even for a large panel, but readable for tiny buttons.
        return Math.min(.35f,Math.max(.12f,Math.min(cardWidth/(float)width,cardHeight/(float)height)));
    }
    static int duration(int speed,boolean opening){
        if(speed==0)return 0;
        return speed==2?(opening?185:160):(opening?300:250);
    }
    static void preview(View sample,int speed){
        sample.clearAnimation();
        if(speed==0||!ValueAnimator.areAnimatorsEnabled())return;
        AnimationSet set=new AnimationSet(true);
        set.addAnimation(new ScaleAnimation(.25f,1f,.25f,1f,
                Animation.RELATIVE_TO_SELF,.5f,Animation.RELATIVE_TO_SELF,.5f));
        set.addAnimation(new AlphaAnimation(0f,1f));
        set.setDuration(duration(speed,true));
        set.setInterpolator(AnimationUtils.loadInterpolator(sample.getContext(),android.R.interpolator.fast_out_slow_in));
        sample.startAnimation(set);
    }
}
