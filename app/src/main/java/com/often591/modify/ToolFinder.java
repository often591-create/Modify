package com.often591.modify;

import android.app.*;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

/** Search the attached page only. Never persist labels, expose text entered by the user or replay an action. */
public final class ToolFinder {
    static final String TAG="tool.find";
    public static void bar(Activity a,LinearLayout parent,int title){
        top(a,parent,a.getString(title),null);
    }
    public static void attach(Activity a,LinearLayout row){
        Module owner=ToolProfiles.owner(a);
        android.content.res.Configuration config=a.getResources().getConfiguration();
        if(owner!=null&&owner!=Module.CLOCK&&owner!=Module.NETWORK&&config.screenWidthDp>=360&&config.fontScale<=1.2f){
            ImageView analysis=action(row,R.drawable.desk_monitor,a.getString(R.string.field_insight),v->PageStats.show(a,owner));
            analysis.setTag("tool.metrics");
            analysis.setColorFilter(blue(a));
        }
        ImageView entry=action(row,R.drawable.desk_search,a.getString(R.string.field_actions),v->open(a));
        entry.setTag(TAG);
        if(owner!=null){
            entry.setOnLongClickListener(v->{Trust.help(a,owner);return true;});
        }
    }
    static final class Item{
        final View target;
        final String label;
        Item(View target,String name){this.target=target;label=name;}
    }
    static List<Item> scan(Activity a){
        List<Item> result=new ArrayList<>();
        collect(a.findViewById(android.R.id.content),result);
        return result;
    }
    private static void collect(View v,List<Item> result){
        if(v==null||v.getVisibility()!=View.VISIBLE||TAG.equals(v.getTag())||"tool.metrics".equals(v.getTag())||result.size()>=250)return;
        CharSequence name=null;
        if(v instanceof EditText)name=((EditText)v).getHint();
        else if(v instanceof Button)name=((Button)v).getText();
        else if(v instanceof Spinner)name=((Spinner)v).getContentDescription();
        else if(v.isClickable()&&v.getContentDescription()!=null)name=v.getContentDescription();
        if(name!=null){
            String s=name.toString().trim();
            if(!s.isEmpty()&&!s.equals(v.getContext().getString(R.string.desk_home_back)))
                result.add(new Item(v,s.substring(0,Math.min(128,s.length()))));
        }
        if(v instanceof ListView){
            ListView list=(ListView)v;
            for(int i=0;i<list.getChildCount()&&list.getFirstVisiblePosition()+i<list.getHeaderViewsCount();i++)
                collect(list.getChildAt(i),result);
        }else if(v instanceof ViewGroup&&!(v instanceof AdapterView)){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)collect(group.getChildAt(i),result);
        }
    }
    static void open(Activity a){
        Module module=ToolProfiles.owner(a);
        if(module==null)return;
        List<Item> rows=scan(a);
        List<String> labels=new ArrayList<>();
        labels.add(a.getString(R.string.field_insight)+" · "+module.title(a));
        for(Item r:rows)labels.add((r.target.isEnabled()?"":"· "+a.getString(R.string.field_unready)+" · ")+r.label);
        labels.add(a.getString(R.string.trust_help)+" · "+module.title(a));
        SearchPicker.show(a,R.string.field_find,labels,i->{
            if(i==0){
                PageStats.show(a,module);return;
            }
            if(i==labels.size()-1){Trust.help(a,module);return;}
            Item item=rows.get(i-1);
            if(!item.target.isEnabled()){Trust.help(a,module);return;}
            highlight(a,item);
        });
    }
    static void highlight(Activity a,Item item){
        View v=item.target;
        if(!v.isAttachedToWindow()||!v.isShown()){
            Toast.makeText(a,R.string.field_unready,Toast.LENGTH_SHORT).show();return;
        }
        v.requestRectangleOnScreen(new Rect(0,0,v.getWidth(),v.getHeight()),true);
        v.post(()->{
            if(!v.isAttachedToWindow()||!v.isShown()){
                Toast.makeText(a,R.string.field_unready,Toast.LENGTH_SHORT).show();return;
            }
            GradientDrawable focus=new GradientDrawable();
            focus.setColor(0x21518aff);focus.setCornerRadius(dp(a,12));focus.setStroke(dp(a,3),blue(a));
            focus.setBounds(0,0,v.getWidth(),v.getHeight());v.getOverlay().add(focus);
            v.postDelayed(()->v.getOverlay().remove(focus),1800);
            String msg=a.getString(v.isEnabled()?R.string.field_found:R.string.field_unready)+" · "+item.label;
            v.announceForAccessibility(msg);
            if(!v.isEnabled())Toast.makeText(a,msg,Toast.LENGTH_SHORT).show();
        });
    }
}