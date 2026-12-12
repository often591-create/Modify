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
        ScrollView s = new ScrollView(a);
        s.addView(box);
        // targetSdk 35 默认全屏绘制，要自己避开状态栏和导航栏
        s.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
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
        t.setPadding(0, 12, 0, 12);
        box.addView(t);
        return t;
    }

    static boolean dark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
    static int dp(Context c, int v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }
    static int accent(Context c) { return dark(c) ? Color.parseColor("#5B8CFF") : Color.parseColor("#2F6BFF"); }
    static int cardColor(Context c) { return dark(c) ? Color.parseColor("#1F2430") : Color.parseColor("#F1F4FA"); }
    static int muted(Context c) { return dark(c) ? Color.parseColor("#9AA3B5") : Color.parseColor("#5F6B7E"); }
    static GradientDrawable round(int color, int radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static Button button(LinearLayout box, String s, View.OnClickListener l) {
        Context c = box.getContext();
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(round(accent(c), 14, c));
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 6), 0, dp(c, 6));
        b.setLayoutParams(lp);
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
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
        box.addView(t);
        return t;
    }

    /** Rounded tappable card: bold title, muted description. */
    static LinearLayout card(LinearLayout box, String title, String desc, View.OnClickListener l) {
        Context c = box.getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(cardColor(c), 16, c));
        card.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 5), 0, dp(c, 5));
        card.setLayoutParams(lp);
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(17);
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
        if (l != null) { card.setClickable(true); card.setOnClickListener(l); }
        box.addView(card);
        return card;
    }
}
