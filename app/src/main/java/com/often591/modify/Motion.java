package com.often591.modify;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.*;
import java.util.WeakHashMap;

/** Screen choreography is independent of the functional animations inside each tool. */
public final class Motion implements Application.ActivityLifecycleCallbacks {
    private final WeakHashMap<Activity,Boolean> pending = new WeakHashMap<>();
    private static final int[][] EXIT={
        {R.anim.mod_leave_lift,R.anim.mod_leave,R.anim.mod_leave_zoom,
            R.anim.mod_leave_fade,R.anim.mod_leave_settle,R.anim.mod_leave_glide},
        {R.anim.mod_leave_lift_quick,R.anim.mod_leave_quick,R.anim.mod_leave_zoom_quick,
            R.anim.mod_leave_fade_quick,R.anim.mod_leave_settle_quick,R.anim.mod_leave_glide_quick}
    };
    static int exitResource(int style,int speed){
        if(speed==0)return 0;
        int[] variants=EXIT[speed==2?1:0];
        return variants[style>=0&&style<variants.length?style:0];
    }
    private static int returnResource(int speed){
        return speed==0?0:speed==2?R.anim.mod_return_quick:R.anim.mod_return;
    }
    static void previewExit(View view,int style,int speed){
        view.clearAnimation();
        int id=exitResource(style,speed);
        if(id==0||!ValueAnimator.areAnimatorsEnabled())return;
        view.startAnimation(AnimationUtils.loadAnimation(view.getContext(),id));
    }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("home",0); }
    public static int speed(Context context) {
        if (!ValueAnimator.areAnimatorsEnabled()) return 0;
        return ToolProfiles.choice(context,"motion",1);
    }
    public static void tap(View view) {
        if (prefs(view.getContext()).getBoolean("touchFeedback", false))
            view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private static ObjectAnimator scale(float target, int ms) {
        ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder((Object)null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, target),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, target));
        animator.setInterpolator(new DecelerateInterpolator());
        animator.setDuration(ms);
        return animator;
    }

    public static void press(View view) {
        int speed = speed(view.getContext());
        if (speed == 0) { view.setStateListAnimator(null); return; }
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(.967f, speed == 2 ? 45 : 80));
        states.addState(new int[]{}, scale(1f, speed == 2 ? 90 : 160));
        view.setStateListAnimator(states);
    }

    static void turn(View arrow,boolean open){
        if(arrow.getTag() instanceof Boolean && (Boolean)arrow.getTag()==open)return;
        boolean ready=arrow.getTag()!=null&&arrow.isShown()&&arrow.isLaidOut();
        arrow.setTag(open);
        arrow.animate().cancel();
        int speed=speed(arrow.getContext());
        if(!ready||speed==0)arrow.setRotation(open?180:0);
        else arrow.animate().rotation(open?180:0).setDuration(speed==2?110:210)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }
    static void pop(View view){
        view.clearAnimation();
        int speed=speed(view.getContext());
        if(speed==0)return;
        ScaleAnimation animation=new ScaleAnimation(.74f,1,.74f,1,
                Animation.RELATIVE_TO_SELF,.5f,Animation.RELATIVE_TO_SELF,.5f);
        animation.setDuration(speed==2?120:240);
        animation.setInterpolator(new OvershootInterpolator(1.6f));
        view.startAnimation(animation);
    }

    static void reveal(View v, int offset, int delay) {
        int speed = speed(v.getContext());
        if (speed == 0 || v.getVisibility() != View.VISIBLE) return;
        AnimationSet set = new AnimationSet(true);
        set.addAnimation(new AlphaAnimation(.56f, 1f));
        set.addAnimation(new TranslateAnimation(0,0,Ui.dp(v.getContext(),offset),0));
        set.setDuration(speed == 2 ? 130 : 235);
        set.setStartOffset(speed == 2 ? 0 : delay);
        set.setInterpolator(new DecelerateInterpolator(1.6f));
        v.startAnimation(set);
    }

    static void enter(View view,int style){
        enter(view,style,speed(view.getContext()));
    }
    static void enter(View view,int style,int speed){
        view.clearAnimation();
        if(!ValueAnimator.areAnimatorsEnabled())return;
        if(speed==0)return;
        AnimationSet motion=new AnimationSet(true);
        motion.addAnimation(new AlphaAnimation(.35f,1f));
        if(style==1)motion.addAnimation(new TranslateAnimation(Animation.RELATIVE_TO_SELF,
                view.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-.12f:.12f,0,0,0,0,0,0));
        else if(style==2)motion.addAnimation(new ScaleAnimation(.935f,1,.935f,1,
                Animation.RELATIVE_TO_SELF,.5f,Animation.RELATIVE_TO_SELF,.45f));
        else if(style==0)motion.addAnimation(new TranslateAnimation(0,0,Ui.dp(view.getContext(),22),0));
        else if(style==4){
            motion.addAnimation(new ScaleAnimation(1.04f,1,1.04f,1,
                Animation.RELATIVE_TO_SELF,.5f,Animation.RELATIVE_TO_SELF,.25f));
            motion.addAnimation(new TranslateAnimation(0,0,-Ui.dp(view.getContext(),10),0));
        }else if(style==5){
            float dir=view.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1;
            motion.addAnimation(new TranslateAnimation(dir*Ui.dp(view.getContext(),18),0,Ui.dp(view.getContext(),14),0));
            motion.addAnimation(new ScaleAnimation(.97f,1,.97f,1,Animation.RELATIVE_TO_SELF,.5f,Animation.RELATIVE_TO_SELF,.5f));
        }
        motion.setDuration(speed==2?145:280);
        motion.setInterpolator(new android.view.animation.PathInterpolator(.18f,.78f,.22f,1f));
        view.startAnimation(motion);
    }
    static void page(ViewGroup group,int direction){
        int speed=speed(group.getContext());
        group.clearAnimation();
        if(speed==0)return;
        if(direction==0){rows(group);return;}
        float x=direction>0?.08f:-.08f;
        if(group.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)x=-x;
        AnimationSet anim=new AnimationSet(true);
        anim.addAnimation(new AlphaAnimation(.5f,1));
        anim.addAnimation(new TranslateAnimation(Animation.RELATIVE_TO_SELF,x,0,0,0,0,0,0));
        anim.setInterpolator(new DecelerateInterpolator(1.7f));
        anim.setDuration(speed==2?115:220);
        group.startAnimation(anim);
    }
    static void rows(ViewGroup group) {
        int index = 0;
        for (int i=0; i<group.getChildCount() && index<5; i++) {
            View v=group.getChildAt(i);
            if (v instanceof android.widget.Space) continue;
            reveal(v, 10, index++ * 32);
        }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {
        if(ours(activity)){Palette.theme(activity);SearchPicker.restore(activity,state);}
        if(Build.VERSION.SDK_INT>=33&&(activity instanceof WorkbenchActivity||activity instanceof FilesActivity))
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,activity::onBackPressed);
        if (state == null && activity.getPackageName().equals(BuildConfig.APPLICATION_ID)
                && activity.getClass().getName().startsWith(BuildConfig.APPLICATION_ID+"."))
            pending.put(activity, true);
    }
    @Override public void onActivityStarted(Activity a) {
        if(ours(a)){
            Palette.systemBars(a);
            if(Origin.prepare(a,pending.containsKey(a))){
                if(Build.VERSION.SDK_INT>=34&&pending.containsKey(a))BackFollow.attach(a);
                pending.remove(a);return;
            }
        }
        if (pending.remove(a) == null || a.isFinishing()) return;
        // Android animates the task surface already. Card-origin and in-task transitions stay local.
        if (a.isTaskRoot() && (a.getIntent().getFlags() & android.content.Intent.FLAG_ACTIVITY_NEW_TASK)!=0) return;
        int durationMode=speed(a);
        if(durationMode==0)return;
        ViewGroup root=a.findViewById(android.R.id.content);
        if (root!=null && root.getChildCount()>0) enter(root.getChildAt(0),ToolProfiles.choice(a,"style",0),durationMode);
    }
    @SuppressWarnings("deprecation")
    @Override public void onActivityPaused(Activity a) {
        DeviceCheck.pause(a);
        PulseBoard.pause(a);FrameProfiler.detach(a);
        if (Build.VERSION.SDK_INT < 34 && a.isFinishing() && !a.isTaskRoot() && ours(a) && !Origin.active(a)){
            int s=speed(a);
            a.overridePendingTransition(returnResource(s),exitResource(ToolProfiles.choice(a,"style",0),s));
        }
    }
    private static boolean ours(Activity a){
        return a.getClass().getName().startsWith(BuildConfig.APPLICATION_ID+".");
    }
    @Override public void onActivityResumed(Activity a) {
        DeviceCheck.resume(a);
        SearchPicker.resume(a);
        // A recreated activity does not replay its entrance, but still needs the close transition.
        if(Build.VERSION.SDK_INT>=34&&ours(a)&&!a.isTaskRoot()&&!Origin.active(a)){
            int s=speed(a);
            a.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,returnResource(s),
                    exitResource(ToolProfiles.choice(a,"style",0),s));
        }
        if(a instanceof MainActivity||a instanceof LabActivity)FrameProfiler.update(a);
        FrameProfiler.attach(a);if(ours(a))PulseBoard.resume(a);
    }
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle out) {SearchPicker.save(a,out);}
    @Override public void onActivityDestroyed(Activity a) { SearchPicker.close(a);pending.remove(a);PulseBoard.pause(a);FrameProfiler.detach(a); }
}
