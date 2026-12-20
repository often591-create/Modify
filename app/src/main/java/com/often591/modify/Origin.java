package com.often591.modify;

import android.animation.Animator;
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
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** An activity scene transition keeps the actual calling screen underneath the tool.
 * Only window-relative coordinates cross the activity boundary. No screenshots or view references. */
public final class Origin extends Visibility {
    private static final String KEY="com.often591.modify.origin";
    private static final String START=KEY+".start";
    private final int[] bounds;
    private final int speed;
    private int mode=ZoomMotion.CLASSIC;
    private WeakReference<View> previous;
    private Module tool;
    // A caller can disappear while its child is open. Never retain the activity or its view tree.
    private static final WeakHashMap<View,Long> callers=new WeakHashMap<>();
    private static long sequence;
    private static final String TOKEN=KEY+".token", ART=KEY+".art";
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
        long started=android.os.SystemClock.uptimeMillis();
        int speed=ToolProfiles.destinationSpeed(a,intent);
        if(speed==0){a.startActivity(intent);return;}
        int mode=ZoomMotion.safe(ToolProfiles.destinationChoice(a,intent,ZoomMotion.KEY,ZoomMotion.SOFT));
        if(mode!=ZoomMotion.CLASSIC){
            View icon=source.findViewWithTag("zoom.badge");
            int[] art=capture(a,icon);
            if(valid(art)&&art[2]-art[0]==art[3]-art[1]&&source.getTag() instanceof String){
                String name=(String)source.getTag();
                if(name.startsWith("tool.")&&Module.byName(name.substring(5))!=null){
                    b=art;intent.putExtra(ART,name.substring(5));
                }
            }
            View root=a.findViewById(android.R.id.content);
            if(root!=null){callers.put(root,++sequence);intent.putExtra(TOKEN,sequence);}
        }
        window.setExitTransition(null);
        window.setReenterTransition(null);
        Bundle options=ActivityOptions.makeSceneTransitionAnimation(a).toBundle();
        a.startActivity(intent.putExtra(KEY,b).putExtra(START,started),options);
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
    static boolean prepare(Activity a,boolean fresh){
        Window w=a.getWindow();
        if(!w.hasFeature(Window.FEATURE_ACTIVITY_TRANSITIONS))return false;
        int[] b=coordinates(a);
        if(b==null)return false;
        ViewGroup root=a.findViewById(android.R.id.content);
        if(root==null)return false;
        root.setTransitionGroup(true);
        if(root.getBackground()==null)root.setBackgroundColor(Desk.canvas(a));
        int speed=Motion.speed(a);
        int mode=ZoomMotion.current(a);
        Origin enter=new Origin(b,speed),exit=new Origin(b,speed);
        enter.mode=exit.mode=mode;
        if(mode!=ZoomMotion.CLASSIC){
            long token=a.getIntent().getLongExtra(TOKEN,0);
            for(java.util.Map.Entry<View,Long> e:callers.entrySet()){
                if(e.getValue()==token){
                    // Keep the launcher still behind the full-screen clock. Only zoom the clock and its badge.
                    if(!(a instanceof ClockActivity))enter.previous=exit.previous=new WeakReference<>(e.getKey());
                    enter.tool=exit.tool=Module.byName(a.getIntent().getStringExtra(ART));
                    break;
                }
            }
        }
        // A scene transition still owns the return path. Draw the opening directly
        // on the measured content instead of waiting for a second transition traversal.
        boolean initial=fresh && !(w.getReturnTransition() instanceof Origin);
        w.setEnterTransition(null);
        w.setReturnTransition(exit);
        int percent=PulseBoard.prefs(a).getInt("duration2",100);
        int closing=backgroundMillis(mode,speed,percent,false);
        if(initial){
            w.setTransitionBackgroundFadeDuration(backgroundMillis(mode,speed,percent,true));
            long started=a.getIntent().getLongExtra(START,0);
            root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                @Override public boolean onPreDraw(){
                    root.getViewTreeObserver().removeOnPreDrawListener(this);
                    if(a.isFinishing()||a.isDestroyed())return true;
                    ValueAnimator animation=enter.animate(root,true);
                    if(animation==null){w.setTransitionBackgroundFadeDuration(closing);return true;}
                    exit.opening=animation;
                    View.OnAttachStateChangeListener detach=new View.OnAttachStateChangeListener(){
                        public void onViewAttachedToWindow(View view){}
                        public void onViewDetachedFromWindow(View view){animation.cancel();}
                    };
                    root.addOnAttachStateChangeListener(detach);
                    animation.addListener(new android.animation.AnimatorListenerAdapter(){
                        @Override public void onAnimationEnd(Animator animator){
                            root.removeOnAttachStateChangeListener(detach);
                            exit.opening=null;
                            w.setTransitionBackgroundFadeDuration(closing);
                        }
                    });
                    animation.start();
                    // Include launch time in the movement, retaining at least 90% of the
                    // configured animation even on a slow start. Never seek a restored page.
                    long elapsed=android.os.SystemClock.uptimeMillis()-started;
                    if(started>0&&elapsed>0&&elapsed<1000)
                        animation.setCurrentPlayTime(Math.min(elapsed,animation.getDuration()/10));
                    return true;
                }
            });
        }else w.setTransitionBackgroundFadeDuration(closing);
        // Android fades this drawable with the scene. A transparent drawable can
        // reveal black when the caller surface stops before a slow first frame.
        w.setBackgroundDrawable(new ColorDrawable(Desk.canvas(a)));
        return true;
    }
    @Override public Animator onAppear(ViewGroup scene,View v,TransitionValues start,TransitionValues end){
        return animate(v,true);
    }
    @Override public Animator onDisappear(ViewGroup scene,View v,TransitionValues start,TransitionValues end){
        if(opening!=null)opening.cancel();
        return animate(v,false);
    }
    // The activity below an interactive preview may still have a stopped surface.
    // Cover that gap without capturing the caller or retaining its view hierarchy.
    private ValueAnimator opening,gesture;
    void commit(ValueAnimator animator){gesture=animator;}
    ValueAnimator preview(View v){
        ValueAnimator animator=animate(v,false,true);
        if(animator==null||!(v.getParent() instanceof View))return animator;
        View parent=(View)v.getParent();
        android.graphics.drawable.Drawable original=parent.getBackground();
        ColorDrawable backdrop=new ColorDrawable(Desk.canvas(v.getContext()));
        parent.setBackground(backdrop);
        animator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator animation){
                if(parent.getBackground()==backdrop)parent.setBackground(original);
            }
        });
        return animator;
    }
    private ValueAnimator animate(View v,boolean opening){return animate(v,opening,false);}
    private ValueAnimator animate(View v,boolean opening,boolean preview){
        float committed=0;
        if(!opening&&!preview&&gesture!=null){
            committed=gesture.getAnimatedFraction();
            gesture.cancel();
            gesture=null;
        }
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
        View back=previous==null?null:previous.get();
        if(back==v||back!=null&&!back.isAttachedToWindow())back=null;
        ValueAnimator anim=ZoomMotion.create(v,preview?null:back,card,preview?null:tool,mode,speed,opening);
        if(anim!=null&&!opening&&!preview&&committed>0){
            anim.setFloatValues(1f-committed,0f);
            anim.setDuration(Math.round(anim.getDuration()*(1f-committed)));
            anim.setCurrentPlayTime(0);
        }
        return anim;
    }
    static int backgroundMillis(int mode,int speed,int percent,boolean opening){
        int ms=Math.round(ZoomMotion.duration(mode,speed,opening)*(percent/100f));
        return opening&&ms>0?ms+96:ms;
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
}
