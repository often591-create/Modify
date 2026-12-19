package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.os.Build;

/** Foregrounds are separate from solid button fills so white labels stay legible. */
public final class Palette {
    private Palette(){}
    private static final int[] DAY={0xff214fc9,0xff006c60,0xff6941bd,0xffa33353};
    private static final int[] NIGHT={0xffabc7ff,0xff70e2cd,0xffd0b6ff,0xffffb0c3};
    private static final int[] SOLID={0xff2556cf,0xff007568,0xff7041c5,0xffad3358};
    private static final int[] HERO={0xff3744a4,0xff066965,0xff6434a4,0xff902c58};
    private static final int[] OVERLAY={R.style.Ocean,R.style.Jade,R.style.Iris,R.style.Rose};
    static int choice(Context c){
        int value=c.getSharedPreferences("home",0).getInt("palette",0);
        return value>=0&&value<DAY.length?value:0;
    }
    static int accent(Context c,int index){return (Ui.dark(c)?NIGHT:DAY)[index];}
    public static int accent(Context c){return accent(c,choice(c));}
    static int solidAt(int i){return SOLID[i];}
    public static int solid(Context c){return SOLID[choice(c)];}
    static int hero(Context c){return HERO[choice(c)];}
    static int mix(int a,int b,int percent){
        int result=0xff000000;
        for(int shift=0;shift<24;shift+=8){
            int x=(a>>shift)&255,y=(b>>shift)&255;
            result|=((x*(100-percent)+y*percent+50)/100)<<shift;
        }
        return result;
    }
    static void theme(Activity a){
        a.getTheme().applyStyle(OVERLAY[choice(a)],true);
        int speed=Motion.speed(a);
        a.getTheme().applyStyle(speed==0?R.style.PopupStill:speed==2?R.style.PopupFast:R.style.PopupNormal,true);
    }
    @SuppressWarnings("deprecation")
    static void systemBars(Activity a){
        Window window=a.getWindow();
        // The remote has a permanently dark control surface, independent of the phone theme.
        boolean remote=a instanceof ClockActivity||a.getClass().getName().startsWith("com.often591.modify.tv.");
        boolean light=!remote&&!Ui.dark(a);
        if(Build.VERSION.SDK_INT<35){
            int color=remote?0xff101114:Desk.canvas(a);
            window.setStatusBarColor(color);
            window.setNavigationBarColor(color);
        }
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController ctl=window.getInsetsController();
            int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if(ctl!=null)ctl.setSystemBarsAppearance(light?mask:0,mask);
        }else{
            View decor=window.getDecorView();
            int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility((decor.getSystemUiVisibility()&~mask)|(light?mask:0));
        }
    }
}
