package com.often591.modify;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small native components shared by the launcher, file workflows and live monitor. */
final class Desk {
    private Desk() {}
    static int dp(Context c,int n) { return Ui.dp(c,n); }
    static int ink(Context c) { return Ui.dark(c) ? 0xfff0f4ff : 0xff142038; }
    static int paper(Context c) { return Ui.dark(c) ? 0xff191f2e : Color.WHITE; }
    static int canvas(Context c) { return Palette.mix(Ui.dark(c)?0xff0c1018:0xfffbfcff,blue(c),4); }
    static int edge(Context c) { return Ui.dark(c) ? 0xff30394b : 0xffe1e7f1; }
    static int tint(Context c) { return Palette.mix(paper(c),blue(c),Ui.dark(c)?20:10); }
    static int blue(Context c) { return Palette.accent(c); }
    static int bright(Context c) { return Palette.solid(c); }
    static LinearLayout.LayoutParams lp(int w,int h) { return new LinearLayout.LayoutParams(w,h); }
    static LinearLayout.LayoutParams flex() { return new LinearLayout.LayoutParams(0,-2,1); }
    static void pad(View v,int x,int y) { Context c=v.getContext(); v.setPadding(dp(c,x),dp(c,y),dp(c,x),dp(c,y)); }
    static LinearLayout line(Context c,boolean row) {
        LinearLayout v=new LinearLayout(c);
        v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row){ v.setGravity(Gravity.CENTER_VERTICAL);v.setBaselineAligned(false); }
        return v;
    }
    /** Measure wrapped text before equalizing heights. A fixed spacer must not determine row height. */
    static LinearLayout tileRow(Context context) {
        LinearLayout row=new LinearLayout(context) {
            @Override protected void onMeasure(int width,int height) {
                super.onMeasure(width,height);
                int h=getMeasuredHeight()-getPaddingTop()-getPaddingBottom();
                if(h<=0)return;
                for(int i=0;i<getChildCount();i++){
                    View child=getChildAt(i);
                    if(child.getVisibility()==View.GONE||child.getMeasuredHeight()==h)continue;
                    child.measure(View.MeasureSpec.makeMeasureSpec(child.getMeasuredWidth(),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                }
            }
        };
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        return row;
    }
    static void gap(LinearLayout v,int n) {
        int size=dp(v.getContext(),n);
        v.addView(new android.widget.Space(v.getContext()),lp(size,size));
    }
    static TextView label(Context c,String s,int size,int color,boolean bold) {
        TextView t=new TextView(c);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER_VERTICAL);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    static TextView single(TextView t) { t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);return t; }
    static void surface(View v,int bg,int radius,boolean border) {
        Context c=v.getContext();
        GradientDrawable d=Ui.round(bg,radius,c);
        if(border)d.setStroke(Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*0.6f)),edge(c));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf((blue(c)&0xffffff)|0x26000000),
                d,Ui.round(Color.WHITE,radius,c)));
    }
    // These cards have independent controls but no click action on the container.
    static LinearLayout staticPanel(LinearLayout parent) {
        Context c=parent.getContext();
        LinearLayout p=line(c,false);
        GradientDrawable shape=Ui.round(paper(c),20,c);
        shape.setStroke(Math.max(1,Math.round(c.getResources().getDisplayMetrics().density*.6f)),edge(c));
        p.setBackground(shape);pad(p,16,14);parent.addView(p,lp(-1,-2));return p;
    }
    static LinearLayout panel(LinearLayout parent) {
        Context c=parent.getContext();LinearLayout p=line(c,false);
        surface(p,paper(c),20,true);pad(p,16,14);parent.addView(p,lp(-1,-2));return p;
    }
    static ImageView icon(Context c,int res,int color) {
        ImageView v=new ImageView(c);v.setImageResource(res);v.setColorFilter(color);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);return v;
    }
    static ImageView action(LinearLayout p,int res,String name,View.OnClickListener listener) {
        Context c=p.getContext();ImageView v=new ImageView(c){
            @Override public void setPressed(boolean down){
                super.setPressed(down);
                if(down && isPressed() && getStateListAnimator()==null)Motion.press(this);
            }
        };
        v.setImageResource(res);v.setColorFilter(ink(c));v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setContentDescription(name);
        v.setFocusable(listener!=null);
        if(listener!=null&&android.os.Build.VERSION.SDK_INT>=26)v.setTooltipText(name);
        surface(v,Color.TRANSPARENT,22,false);pad(v,12,12);
        v.setOnClickListener(listener==null ? null : x->{Motion.tap(x);listener.onClick(x);});
        p.addView(v,lp(dp(c,48),dp(c,48)));return v;
    }
    static void top(Activity a,LinearLayout parent,String title,View.OnClickListener info) {
        LinearLayout row=line(a,true);parent.addView(row,lp(-1,-2));
        action(row,R.drawable.desk_back,a.getString(R.string.desk_home_back),x->a.onBackPressed());
        TextView t=label(a,title,21,ink(a),true);
        if(android.os.Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(true);
        row.addView(t,flex());
        Module module=ToolProfiles.owner(a);
        if(module!=null&&module.screen()==a.getClass())ToolFinder.attach(a,row);
        if(info!=null)action(row,R.drawable.desk_info,a.getString(R.string.desk_tools_help),info);
        gap(parent,12);
    }
    static boolean copy(Context c, String title, String value) {
        try {
            android.content.ClipboardManager clipboard=c.getSystemService(android.content.ClipboardManager.class);
            if (clipboard==null) return false;
            android.content.ClipData clip=android.content.ClipData.newPlainText(title,value);
            // Reports can contain package names and log excerpts. Hide Android's clipboard preview.
            if (android.os.Build.VERSION.SDK_INT>=33) {
                android.os.PersistableBundle flags=new android.os.PersistableBundle();
                flags.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true);
                clip.getDescription().setExtras(flags);
            }
            clipboard.setPrimaryClip(clip);
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }
    static void copyReport(Context c,String title,String value) {
        boolean ok=copy(c,title,value);
        if(!ok||android.os.Build.VERSION.SDK_INT<33)
            android.widget.Toast.makeText(c,ok?R.string.desk_copy_done:R.string.desk_copy_error,android.widget.Toast.LENGTH_SHORT).show();
    }
    static void secondary(Button b) {
        Context c=b.getContext();
        surface(b,tint(c),14,false);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{Ui.muted(c),blue(c)}));
        pad(b,10,12);
    }
    /** Focus the viewport on entry. Only an explicit tap should put focus in the editor. */
    static android.widget.ScrollView searchViewport(LinearLayout page) {
        android.widget.ScrollView scroll=(android.widget.ScrollView)page.getParent();
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
        return scroll;
    }
    static void searchDone(EditText field,android.widget.ScrollView viewport) {
        field.setOnEditorActionListener((v,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                    && (event==null||event.getKeyCode()!=android.view.KeyEvent.KEYCODE_ENTER))return false;
            android.view.inputmethod.InputMethodManager ime=v.getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(ime!=null)ime.hideSoftInputFromWindow(v.getWindowToken(),0);
            viewport.requestFocus();
            return true;
        });
    }
    static void search(EditText t) {
        Context c=t.getContext();
        t.setBackgroundColor(Color.TRANSPARENT);t.setTextSize(15);t.setTextColor(ink(c));
        t.setHintTextColor(Ui.muted(c));t.setSingleLine(true);
        t.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        t.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        t.setMinimumHeight(dp(c,50));pad(t,6,6);
    }
    static LinearLayout searchBox(LinearLayout parent,EditText field) {
        Context c=parent.getContext();LinearLayout row=line(c,true);surface(row,paper(c),17,true);
        ImageView glass=icon(c,R.drawable.desk_search,Ui.muted(c));
        gap(row,15);row.addView(glass,lp(dp(c,21),dp(c,21)));gap(row,4);
        field.setOnFocusChangeListener((v,focused)->{
            glass.setColorFilter(focused?blue(c):Ui.muted(c));
            if(focused){
                GradientDrawable outline=Ui.round(paper(c),17,c);
                outline.setStroke(dp(c,2),blue(c));row.setBackground(outline);
                Motion.pop(glass);
            }else surface(row,paper(c),17,true);
        });
        search(field);row.addView(field,flex());parent.addView(row,lp(-1,-2));return row;
    }
    static TextView[] steps(LinearLayout parent,int one,int two,int three) {
        Context c=parent.getContext();int[] labels={one,two,three};
        LinearLayout row=line(c,true);parent.addView(row,lp(-1,-2));TextView[] out=new TextView[3];
        for(int i=0;i<3;i++){
            if(i>0)gap(row,5);
            out[i]=label(c,(i+1)+"  "+c.getString(labels[i]),13,ink(c),true);
            out[i].setGravity(Gravity.CENTER);row.addView(out[i],flex());
        }
        stage(out,0);gap(parent,14);return out;
    }
    static void stage(TextView[] steps,int index) {
        if(steps==null)return;
        for(int i=0;i<steps.length;i++){
            TextView t=steps[i];Context c=t.getContext();
            if(t.getTag() instanceof Integer && ((Integer)t.getTag())==index)continue;
            if(i==index&&t.isLaidOut())Motion.reveal(t,5,0);
            t.setTag(index);t.setSelected(i==index);
            t.setBackground(Ui.round(i==index?bright(c):i<index?tint(c):edge(c),12,c));
            t.setTextColor(i==index?Color.WHITE:i<index?blue(c):Ui.muted(c));pad(t,3,10);
        }
    }
    static void banner(LinearLayout page,int icon,String title,String body) {
        Context c=page.getContext();LinearLayout panel=panel(page);
        LinearLayout row=line(c,true);panel.addView(row,lp(-1,-2));
        ImageView image=icon(c,icon,blue(c));image.setBackground(Ui.round(tint(c),13,c));pad(image,10,10);
        row.addView(image,lp(dp(c,44),dp(c,44)));gap(row,12);
        row.addView(label(c,title,18,ink(c),true),flex());gap(panel,12);
        TextView note=label(c,body,14,Ui.muted(c),false);note.setLineSpacing(dp(c,2),1);
        panel.addView(note);gap(page,10);
    }
}
