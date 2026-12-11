package com.often591.modify;

import android.app.Activity;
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

    static Button button(LinearLayout box, String s, View.OnClickListener l) {
        Button b = new Button(box.getContext());
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        box.addView(b);
        return b;
    }
}
