package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Ui {
    static LinearLayout page(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * a.getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, p);
        ScrollView s = new ScrollView(a){
            private final android.graphics.Paint mark=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final int thickness=Math.max(2,dp(a,3));
            private final int accent=Desk.blue(a);
            @Override public void onDrawForeground(android.graphics.Canvas canvas){
                super.onDrawForeground(canvas);
                int viewport=getHeight()-getPaddingTop()-getPaddingBottom();
                int range=box.getHeight()-viewport;
                if(viewport<=0||range<viewport/2||range<=0||getScrollY()<=0)return;
                float progress=Math.min(1f,getScrollY()/(float)range);
                float y=getScrollY()+getPaddingTop();
                int x=getPaddingLeft(),right=getWidth()-getPaddingRight();
                float length=(right-x)*progress;
                boolean rtl=getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;
                mark.setColor(accent);
                canvas.drawRoundRect(rtl?right-length:x,y,rtl?right:x+length,y+thickness,
                        thickness/2f,thickness/2f,mark);
            }
        };
        s.setFillViewport(true);
        s.setBackgroundColor(Desk.canvas(a));
        s.setVerticalScrollBarEnabled(false);
        s.addView(box);
        // targetSdk 35 默认全屏绘制，要自己避开状态栏和导航栏
        s.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            }
            return in;
        });
        a.setContentView(s);
        return box;
    }

    static TextView text(LinearLayout box, String s, int size) {
        TextView t = new TextView(box.getContext());
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(size >= 16 ? Desk.ink(t.getContext()) : muted(t.getContext()));
        t.setLineSpacing(dp(t.getContext(),2),1f);
        if(size>=18)t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(box.getContext(), 6), 0, dp(box.getContext(), 6));
        box.addView(t);
        return t;
    }

    static boolean dark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
    static int dp(Context c, int v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }
    static int accent(Context c) { return Desk.blue(c); }
    static int cardColor(Context c) { return Desk.paper(c); }
    static int muted(Context c) { return dark(c) ? 0xFFADBBD2 : 0xFF52627B; }
    static GradientDrawable round(int color, int radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    // No animator objects or idle scale-to-1 transition before the first press.
    // View.setPressed covers keyboard activation as well as touch and cancellation.
    static Button control(Context c) {
        Button b=new Button(c,null,0){
            @Override public void setPressed(boolean down){
                super.setPressed(down);
                if(down && isPressed() && getStateListAnimator()==null)Motion.press(this);
            }
        };
        b.setGravity(android.view.Gravity.CENTER);
        b.setFocusable(true);
        return b;
    }

    static Button button(LinearLayout box, String s, View.OnClickListener l) {
        return button(box,s,l,false);
    }
    static Button secondary(LinearLayout box,String s, View.OnClickListener l){
        return button(box,s,l,true);
    }
    private static Button button(LinearLayout box,String s, View.OnClickListener l,boolean secondary){
        Context c = box.getContext();
        // Our controls provide typography, background, feedback and bounds below.
        // Avoid creating and immediately discarding a themed drawable and animator.
        Button b = control(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinimumHeight(dp(c,50));
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        if(secondary)Desk.secondary(b);
        else {
            // Disabled buttons must look disabled (e.g. install blocked by the pre-install check),
            // and a press must give visible feedback.
            b.setTextColor(new android.content.res.ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled}, {}},
                    new int[]{dark(c) ? 0xFF8A93A6 : 0xFF7A8496, Color.WHITE}));
            GradientDrawable states=round(Desk.bright(c),14,c);
            states.setColor(new android.content.res.ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled},{}},
                    new int[]{dark(c)?0xFF343B4A:0xFFD5DAE3,Desk.bright(c)}));
            b.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x40FFFFFF), states, null));
        }
        b.setOnClickListener(l==null ? null : v->{ Motion.tap(v); l.onClick(v); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 6), 0, dp(c, 6));
        b.setLayoutParams(lp);
        if(!secondary)b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        box.addView(b);
        return b;
    }

    /** Section heading in the accent colour. */
    static TextView section(LinearLayout box, String s) {
        TextView t = new TextView(box.getContext());
        t.setText(s);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(accent(box.getContext()));
        t.setPadding(dp(box.getContext(), 4), dp(box.getContext(), 20), 0, dp(box.getContext(), 6));
        if(android.os.Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(true);
        box.addView(t);
        return t;
    }

    /** Rounded tappable card: bold title, muted description. */
    static LinearLayout card(LinearLayout box, String title, String desc, View.OnClickListener l) {
        Context c = box.getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        Desk.surface(card,cardColor(c),18,true);
        card.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 5), 0, dp(c, 5));
        card.setLayoutParams(lp);
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(17);
        t.setTextColor(Desk.ink(c));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t);
        if (desc != null && !desc.isEmpty()) {
            TextView d = new TextView(c);
            d.setText(desc);
            d.setTextSize(13);
            d.setTextColor(muted(c));
            d.setPadding(0, dp(c, 4), 0, 0);
            card.addView(d);
        }
        if (l != null) { card.setClickable(true); Motion.press(card); card.setOnClickListener(v->{Motion.tap(v);l.onClick(v);}); }
        box.addView(card);
        return card;
    }
}
