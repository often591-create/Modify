package com.often591.modify;

import android.app.Activity;
import android.view.View;
import android.window.*;
import android.animation.ValueAnimator;

/** Only the platform can start this gesture. Horizontal tool controls keep their touch events. */
@android.annotation.TargetApi(34)
final class BackFollow implements OnBackAnimationCallback {
    private final Activity host;
    private final View page;
    private Origin origin;
    private ValueAnimator preview;
    private ValueAnimator restore;
    static void attach(Activity a){
        if(!Origin.active(a)||!PulseBoard.prefs(a).getBoolean("follow21",true))return;
        Module m=ToolProfiles.owner(a);
        if(m==null||m.screen()!=a.getClass())return;
        BackFollow callback=new BackFollow(a);
        a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback);
        a.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks(){
            public void onActivityPaused(Activity x){if(x==a)callback.reset();}
            public void onActivityDestroyed(Activity x){
                if(x!=a)return;
                callback.reset();a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);
                a.unregisterActivityLifecycleCallbacks(this);
            }
            public void onActivityStarted(Activity x){}
            public void onActivityCreated(Activity x,android.os.Bundle state){}
            public void onActivityResumed(Activity x){}
            public void onActivityStopped(Activity x){}
            public void onActivitySaveInstanceState(Activity x,android.os.Bundle state){}
        });
    }
    BackFollow(Activity a){
        host=a;page=a.findViewById(android.R.id.content);
        origin=(Origin)a.getWindow().getReturnTransition();
    }
    private void reset(){
        if(restore!=null){restore.cancel();restore=null;}
        if(preview!=null){preview.cancel();preview=null;}
    }
    @Override public void onBackStarted(BackEvent e){
        reset();
        if(!page.isShown()||page.getScaleX()!=1||page.getAlpha()!=1||host.isFinishing())return;
        if(host instanceof FilesActivity&&((FilesActivity)host).willNavigate())return;
        if(host instanceof WorkbenchActivity&&((WorkbenchActivity)host).isOrdering())return;
        if(!Origin.active(host))return;
        origin=(Origin)host.getWindow().getReturnTransition();
        preview=origin.preview(page);
        if(preview!=null){preview.start();preview.pause();preview.setCurrentFraction(0);}
    }
    static float fraction(float progress){return .32f*Math.max(0f,Math.min(1f,progress));}
    @Override public void onBackProgressed(BackEvent e){
        if(preview!=null)preview.setCurrentFraction(fraction(e.getProgress()));
    }
    @Override public void onBackCancelled(){
        if(preview==null)return;
        restore=ValueAnimator.ofFloat(preview.getAnimatedFraction(),0);
        restore.setDuration(150);
        restore.addUpdateListener(v->{
            if(preview==null)return;
            float f=(float)v.getAnimatedValue();preview.setCurrentFraction(f);
            if(f==0){preview.cancel();preview=null;}
        });
        restore.start();
    }
    @SuppressWarnings("deprecation")
    @Override public void onBackInvoked(){
        if(preview==null||preview.getAnimatedFraction()==0){
            reset();
        }else{
            // Keep the last visible transform until the return transition takes over.
            ValueAnimator held=preview;
            preview=null;
            origin.commit(held);
            page.postDelayed(held::cancel,650);
        }
        host.onBackPressed();
    }
}
