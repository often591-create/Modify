package com.often591.modify;

import android.app.*;
import android.view.*;
import android.widget.*;
import static com.often591.modify.Desk.*;
import java.util.function.Consumer;

final class Welcome {
    static final Module[] DAILY={Module.CONVERT,Module.INSTALL,Module.NETWORK,Module.DOWNLOAD,Module.TV_REMOTE,Module.WORKBENCH};
    private final Activity a;
    private final LinearLayout body;
    private final ScrollView scroll;
    Welcome(Activity host,int title){
        a=host;
        scroll=new ScrollView(a);
        body=line(a,false);scroll.addView(body);pad(body,20,20);
        TextView heading=label(a,a.getString(title),23,ink(a),true);
        if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        body.addView(heading);gap(body,8);
    }
    private void choice(int title,int tip,int icon,String tag,Runnable select){
        gap(body,10);
        LinearLayout row=line(a,true);row.setTag(tag);
        surface(row,tint(a),18,false);pad(row,14,14);row.setMinimumHeight(dp(a,58));
        row.addView(icon(a,icon,blue(a)),lp(dp(a,26),dp(a,26)));gap(row,12);
        LinearLayout copy=line(a,false);
        copy.addView(label(a,a.getString(title),17,ink(a),true));
        if(tip!=0){gap(copy,4);copy.addView(label(a,a.getString(tip),14,Ui.muted(a),false));}
        row.addView(copy,flex());gap(row,6);row.addView(label(a,"›",21,blue(a),true));
        Motion.press(row);row.setOnClickListener(v->{Motion.tap(v);select.run();});
        body.addView(row,lp(-1,-2));
    }
    private AlertDialog.Builder builder(){return new AlertDialog.Builder(a).setView(scroll);}
    AlertDialog.Builder mode(Consumer<Boolean> select){
        body.addView(label(a,a.getString(R.string.start_pick),14,Ui.muted(a),false));
        choice(R.string.desk_std,R.string.start_normal,R.drawable.desk_workbench,"start.normal",()->select.accept(false));
        choice(R.string.desk_pro,R.string.start_pro,R.drawable.desk_monitor,"start.pro",()->select.accept(true));
        return builder().setOnCancelListener(d->a.finish());
    }
    AlertDialog.Builder intent(boolean pro,Consumer<ToolCatalog.Tool> open,Runnable guide,Runnable back,Runnable skip){
        Module[] options=pro?new Module[]{Module.CAPABILITIES,Module.MONITOR,Module.ADB_HOST,Module.WORKBENCH}:DAILY;
        for(Module m:options){
            ToolCatalog.Tool tool=ToolCatalog.byName(m.name());
            choice(tool.title,0,tool.icon,"start."+m.name(),()->open.accept(tool));
        }
        secondary(Ui.button(body,a.getString(R.string.start_steps),v->guide.run()));
        return builder().setNegativeButton(R.string.start_back,(d,w)->back.run())
            .setPositiveButton(R.string.start_later,(d,w)->skip.run()).setOnCancelListener(d->skip.run());
    }
}
