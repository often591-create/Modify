package com.often591.modify;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;

/** One timeline for the actual activity and the settings preview. */
final class ZoomMotion {
    static final int CLASSIC=0, CRISP=1, FLOAT=2, SPRING=3, SOFT=4;
    static final String KEY="zoomStyle";
    private static final int[] OPEN={300,270,380,460,360}, CLOSE={250,220,310,340,300};
    private static final float[] DEPTH={0,.035f,.055f,.065f,.065f};
    static int safe(int mode){return mode>=0&&mode<=SOFT?mode:SOFT;}
    static int current(Context c){return safe(ToolProfiles.choice(c,KEY,SOFT));}
    static int duration(int mode,int speed,boolean opening){
        if(speed==0)return 0;
        if(mode==CLASSIC)return Origin.duration(speed,opening);
        int ms=(opening?OPEN:CLOSE)[safe(mode)];
        return speed==2?Math.round(ms*.62f):ms;
    }
    private static Interpolator curve(Context c,int mode){
        switch(mode){
            case CRISP:return new PathInterpolator(.14f,.82f,.27f,1f);
            case FLOAT:return new PathInterpolator(.22f,.53f,.27f,1f);
            case SPRING:return new PathInterpolator(.2f,.85f,.28f,1f);
            case SOFT:return new PathInterpolator(.22f,.18f,.18f,1f);
            default:return AnimationUtils.loadInterpolator(c,android.R.interpolator.fast_out_slow_in);
        }
    }
    static float clamp(float x){return Math.min(1f,Math.max(0f,x));}
    static float dismissal(float remaining){
        float t=clamp(remaining);
        return t*t*(3-2*t);
    }
    static int inset(int axis,int other,float progress){
        float crop=1-clamp(progress);
        return Math.round(Math.max(0,axis-other)*.5f*crop*crop);
    }
    static float spring(float t){
        if(t<=0||t>=1)return t;
        // Short, damped settle with a zero-velocity endpoint.
        return (float)(1-Math.exp(-6.8*t)*(Math.cos(6.7*t)+6.8/6.7*Math.sin(6.7*t))*(1-t*t));
    }
    private static final class Corners extends ViewOutlineProvider {
        float radius;
        int insetX,insetY;
        @Override public void getOutline(View v,Outline outline){
            outline.setRoundRect(insetX,insetY,v.getWidth()-insetX,v.getHeight()-insetY,radius);
        }
    }
    static ValueAnimator create(View v,View previous,Rect from,Module tool,
            int style,int speed,boolean opening){
        final int mode=safe(style);
        int w=v.getWidth(),h=v.getHeight();
        if(w==0||h==0||speed==0||!ValueAnimator.areAnimatorsEnabled())return null;
        boolean classic=mode==CLASSIC;
        float dx=from.exactCenterX()-w*.5f,dy=from.exactCenterY()-h*.5f;
        float start=classic?Origin.startScale(from.width(),from.height(),w,h):
                Math.min(.36f,Math.max(.045f,Math.min(from.width(),from.height())/(float)Math.min(w,h)));
        final Interpolator ease=curve(v.getContext(),mode);
        final ViewOutlineProvider old=v.getOutlineProvider();
        final boolean clipped=v.getClipToOutline();
        final Corners corners=new Corners();
        float maxRadius=Math.min(Ui.dp(v.getContext(),34),Math.min(w,h)*.115f);
        View back=classic?null:previous;
        float sx=back==null?1:back.getScaleX(),sy=back==null?1:back.getScaleY(),alpha=back==null?1:back.getAlpha();
        ViewGroup parent=v.getParent() instanceof ViewGroup?(ViewGroup)v.getParent():null;
        int size=Math.min(from.width(),from.height());
        ImageView glyph=!classic&&tool!=null&&parent!=null?ToolArtwork.badge(v.getContext(),tool,42):null;
        if(glyph!=null){
            int spec=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY);
            glyph.setPadding(size/7,size/7,size/7,size/7);
            ((android.graphics.drawable.GradientDrawable)glyph.getBackground()).setCornerRadius(size*.28f);
            glyph.measure(spec,spec);glyph.layout(0,0,size,size);
        }
        ValueAnimator animator=ValueAnimator.ofFloat(opening?0f:1f,opening?1f:0f);
        android.content.SharedPreferences options=PulseBoard.prefs(v.getContext());
        float timing=options.getInt("duration2",100)/100f;
        float depthScale=options.getInt("depth2",100)/100f;
        float cornerScale=options.getInt("corner2",28)/28f;
        animator.setDuration(Math.round(duration(mode,speed,opening)*timing));
        animator.setInterpolator(new android.view.animation.LinearInterpolator());
        animator.addUpdateListener(frame->{
            float t=(float)frame.getAnimatedValue();
            // Reverse the spatial path, without replaying overshoot before dismissal.
            float p=opening?ease.getInterpolation(t):classic?1-ease.getInterpolation(1-t):dismissal(t);
            float travel=mode==SPRING&&opening?spring(t):p;
            float scale=start+(1-start)*travel;
            float x=dx*(1-travel),y=dy*(1-travel);
            if(mode==FLOAT)y-=h*.075f*4*p*(1-p);
            if(!classic){
                // Reveal a square icon into the full page without stretching any text.
                float reveal=clamp(travel);
                float crop=(1-reveal)*(1-reveal);
                corners.insetX=inset(w,h,reveal);
                corners.insetY=inset(h,w,reveal);
                corners.radius=(Math.min(w,h)*.28f*crop+maxRadius*reveal)*(1-reveal)*cornerScale;
                v.invalidateOutline();
            }
            v.setScaleX(scale);v.setScaleY(scale);
            v.setTranslationX(x);v.setTranslationY(y);
            // The opaque clock expands under the fading badge. Avoid a second full-screen alpha layer.
            if(tool!=Module.CLOCK || glyph==null)
                v.setAlpha(classic?clamp(p*3):clamp((travel-.025f)*3.8f));
            if(back!=null){
                float depth=DEPTH[mode]*p*depthScale;
                back.setScaleX(sx*(1-depth));back.setScaleY(sy*(1-depth));
                back.setAlpha(alpha*(1-depth*3f));
            }
            if(glyph!=null && (travel<.28f || glyph.getAlpha()>0f)){
                float grow=1+Math.max(0,travel)*1.65f;
                glyph.setScaleX(grow);glyph.setScaleY(grow);
                glyph.setTranslationX(v.getLeft()+w*.5f+x-size*.5f);
                glyph.setTranslationY(v.getTop()+h*.5f+y-size*.5f);
                glyph.setAlpha(clamp(1.1f-travel*3.6f));
            }
        });
        animator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationStart(Animator a){
                if(!classic){v.setOutlineProvider(corners);v.setClipToOutline(true);}
                if(glyph!=null)parent.getOverlay().add(glyph);
            }
            @Override public void onAnimationEnd(Animator a){
                if(glyph!=null)parent.getOverlay().remove(glyph);
                if(!classic){v.setClipToOutline(clipped);v.setOutlineProvider(old);}
                if(back!=null){back.setScaleX(sx);back.setScaleY(sy);back.setAlpha(alpha);}
                v.setScaleX(1);v.setScaleY(1);v.setTranslationX(0);v.setTranslationY(0);v.setAlpha(1);
            }
        });
        animator.setCurrentPlayTime(0);
        return animator;
    }
}
