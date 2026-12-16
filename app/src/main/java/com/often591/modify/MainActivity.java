package com.often591.modify;

import static com.often591.modify.Desk.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.often591.modify.ToolCatalog.Tool;
import com.often591.modify.wifi.service.DownloadService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final String SHIZUKU="moe.shizuku.privileged.api";
    private SharedPreferences prefs;
    private LinearLayout page,grid,access,tools,connection,searchBar;
    private DevicePanel device;
    private ScrollView scroll;
    private TextView status,output,guide,accessLabel,mode;
    private Button action,test,openShizuku,getShizuku,download;
    private final TextView[] tabs=new TextView[3];
    private final EnumMap<Module,String> indexes=new EnumMap<>(Module.class);
    private EditText query;
    private ImageView clear,disclosure;
    private boolean pro,expanded,resumed;
    private int tab;
    private AlertDialog popup;
    private Set<String> stars;
    private FeedbackPolicy.Category feedbackCategory=FeedbackPolicy.Category.GENERAL;
    private final Runnable shellChanged=this::refresh;
    private final Runnable transferTick=new Runnable(){
        @Override public void run(){
            boolean active=DownloadService.running;
            boolean kept=!DownloadService.state(MainActivity.this).getString("uri","").isEmpty();
            boolean done=DownloadService.completed!=null;
            download.setVisibility(active||kept||done?View.VISIBLE:View.GONE);
            if(active||kept||done){
                int n=DownloadService.percent;
                String label=getString(active?R.string.desk_dl_idle:kept?R.string.desk_dl_paused:R.string.desk_dl_done);
                String next=n>=0&&active?getString(R.string.desk_download_percent,label,n)
                        :getString(R.string.desk_download_entry,label);
                if(!next.contentEquals(download.getText()))download.setText(next);
                download.postDelayed(this,1500);
            }
        }
    };

    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);requestWindowFeature(Window.FEATURE_NO_TITLE);
        prefs=getSharedPreferences("home",MODE_PRIVATE);pro=prefs.getBoolean("pro",false);
        stars=new HashSet<>(prefs.getStringSet("stars",java.util.Collections.emptySet()));
        if(saved!=null){tab=saved.getInt("tab");expanded=saved.getBoolean("expanded");}
        page=Ui.page(this);
        // Focusing the tall content child scrolls it past the status-bar inset on API 35.
        // Keep the viewport focused until the user actually taps the search field.
        scroll=(ScrollView)page.getParent();
        scroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
        page.setPadding(dp(this,18),dp(this,8),dp(this,18),dp(this,30));
        bar();
        device=new DevicePanel(this);device.setTag("home.device");device.setOnClickListener(v->metrics());
        page.addView(device,lp(-1,-2));
        buildAccess();
        download=Ui.button(page,"",v->launch(ToolCatalog.byName("DOWNLOAD")));
        download.setVisibility(View.GONE);secondary(download);
        gap(page,14);
        query=new EditText(this);query.setHint(R.string.desk_search);query.setTag("home.query");
        query.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        searchBar=searchBox(page,query);
        clear=action(searchBar,R.drawable.desk_clear,getString(R.string.desk_clear),v->{query.setText("");endInput();});
        clear.setVisibility(View.GONE);
        tools=line(this,true);page.addView(tools,lp(-1,-2));gap(page,1);
        int[] names={R.string.desk_all,R.string.desk_stars,R.string.desk_recent};
        for(int i=0;i<3;i++){
            final int n=i;
            TextView t=label(this,getString(names[i]),14,ink(this),true);
            t.setTag("home.tab."+i);t.setMinHeight(dp(this,50));t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v->{tab=n;endInput();render();});
            tabs[i]=t;tools.addView(t,flex());
        }
        grid=line(this,false);page.addView(grid,lp(-1,-2));
        for(Tool t:ToolCatalog.ALL)indexes.put(t.module,t.index(this));
        query.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            @Override public void onTextChanged(CharSequence s,int a,int b,int c){}
            @Override public void afterTextChanged(android.text.Editable s){render();}
        });
        query.setOnEditorActionListener((v,i,e)->{endInput();return true;});
        if(saved!=null)query.setText(saved.getString("query",""));
        refresh();render();
        int initialY=saved==null?0:saved.getInt("y",0);
        scroll.post(()->{if(!query.hasFocus())scroll.scrollTo(0,initialY);});
        if(saved==null)shortcut(getIntent());
    }
    private void bar(){
        LinearLayout row=line(this,true);page.addView(row,lp(-1,-2));
        ImageView mark=icon(this,R.drawable.ic_launcher_foreground,Color.WHITE);
        mark.setTag("home.logo");
        mark.setBackground(Ui.round(0xff2559e3,11,this));
        // Use the safe area of the adaptive launcher mark without the launcher's outer padding.
        mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
        row.addView(mark,lp(dp(this,35),dp(this,35)));gap(row,9);
        TextView title=label(this,"Modify",24,ink(this),true);title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setAutoSizeTextTypeUniformWithConfiguration(15,24,1,android.util.TypedValue.COMPLEX_UNIT_SP);title.setMaxLines(1);
        row.addView(title,new LinearLayout.LayoutParams(0,dp(this,45),1));
        mode=label(this,"",13,blue(this),true);mode.setTag("home.mode");
        mode.setOnClickListener(v->modes());
        mode.setGravity(Gravity.CENTER);mode.setMinHeight(dp(this,44));row.addView(mode);
        action(row,R.drawable.desk_settings,getString(R.string.desk_options),v->settings()).setTag("home.settings");
        gap(page,9);
    }
    private void modes(){
        show(new AlertDialog.Builder(this).setTitle(R.string.desk_options)
                .setSingleChoiceItems(new String[]{getString(R.string.main_mode_normal),getString(R.string.main_mode_pro)},pro?1:0,
                        (d,i)->{d.dismiss();setPro(i==1);})
                .setNegativeButton(android.R.string.cancel,null));
    }
    private void setPro(boolean on){
        pro=on;prefs.edit().putBoolean("pro",on).apply();expanded=on&&!Shell.ready();tab=0;
        query.setText("");endInput();refresh();render();
    }
    private void metrics(){
        show(new AlertDialog.Builder(this).setTitle(R.string.desk_device).setView(device.trafficDetail()).setOnDismissListener(d->device.dismissDetail())
                .setPositiveButton(R.string.desk_monitor,(d,w)->launch(ToolCatalog.byName("MONITOR")))
                .setNegativeButton(android.R.string.cancel,null));
    }
    private void settings(){
        int[] looks={R.string.look_system,R.string.look_light,R.string.look_dark};
        boolean remember=prefs.getBoolean("remember",true);
        String[] entries={getString(pro?R.string.main_switch_normal:R.string.main_switch_pro),
                getString(R.string.main_look,getString(looks[Appearance.get(this)])),
                (remember?"✓   ":"○   ")+getString(R.string.desk_remember),getString(R.string.desk_erase),
                getString(R.string.feedback_title),"Modify  v"+BuildConfig.VERSION_NAME};
        show(new AlertDialog.Builder(this).setTitle(R.string.desk_options).setItems(entries,(d,i)->{
            switch(i){
                case 0:setPro(!pro);break;
                case 1:show(new AlertDialog.Builder(this).setTitle(R.string.main_look_title)
                        .setSingleChoiceItems(new String[]{getString(looks[0]),getString(looks[1]),getString(looks[2])},
                                Appearance.get(this),(dialog,which)->{dialog.dismiss();Appearance.set(this,which);recreate();})
                        .setNegativeButton(android.R.string.cancel,null));break;
                case 2:if(remember)erase(true);else{prefs.edit().putBoolean("remember",true).apply();settings();}break;
                case 3:erase(false);break;
                case 4:FeedbackDialog.show(this,feedbackCategory);break;
                default:show(new AlertDialog.Builder(this).setTitle(entries[5]).setMessage(getString(R.string.desk_normal_note)
                        +"\n\n"+getString(R.string.desk_pro_info)).setPositiveButton(android.R.string.ok,null));
            }
        }).setNegativeButton(android.R.string.cancel,null));
    }
    private void erase(boolean disable){
        show(new AlertDialog.Builder(this).setTitle(R.string.desk_erase).setMessage(R.string.desk_erase_hint)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    SharedPreferences.Editor e=prefs.edit().remove("recent");
                    if(disable)e.putBoolean("remember",false);
                    e.apply();render();
                }));
    }
    private void show(AlertDialog.Builder b){
        if(isDestroyed()||isFinishing())return;
        if(popup!=null)popup.dismiss();
        popup=b.show();
    }
    private void endInput(){
        InputMethodManager imm=getSystemService(InputMethodManager.class);
        if(imm!=null)imm.hideSoftInputFromWindow(query.getWindowToken(),0);
        scroll.requestFocus();
    }
    private void buildAccess(){
        access=line(this,false);page.addView(access,lp(-1,-2));gap(access,10);
        LinearLayout card=panel(access);pad(card,12,3);
        connection=line(this,true);connection.setMinimumHeight(dp(this,45));card.addView(connection,lp(-1,-2));
        connection.setOnClickListener(v->{expanded=!expanded;refresh();});
        accessLabel=label(this,"",14,blue(this),true);connection.addView(accessLabel,flex());
        disclosure=icon(this,R.drawable.desk_down,Ui.muted(this));connection.addView(disclosure,lp(dp(this,20),dp(this,20)));
        LinearLayout inner=line(this,false);inner.setTag("home.access");card.addView(inner,lp(-1,-2));
        status=Ui.text(inner,"",14);
        action=Ui.button(inner,getString(R.string.main_1),v->{
            feedbackCategory=FeedbackPolicy.Category.GENERAL;
            try{if(Shell.running()&&!Shell.granted())Shell.requestPermission(1);else Shell.connect();}
            catch(RuntimeException e){feedbackCategory=FeedbackPolicy.Category.SHIZUKU_AUTH_FAILED;output.setText(getString(R.string.main_2,e));}
        });
        guide=Ui.text(inner,getString(R.string.main_steps),13);
        openShizuku=Ui.button(inner,getString(R.string.main_open_shizuku),v->{
            try{Intent i=getPackageManager().getLaunchIntentForPackage(SHIZUKU);
                if(i!=null)startActivity(i);else unavailable();}
            catch(RuntimeException e){unavailable();}
        });
        getShizuku=Ui.button(inner,getString(R.string.main_get_shizuku),v->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://shizuku.rikka.app/download/")));}
            catch(RuntimeException ignored){unavailable();}
        });
        test=Ui.button(inner,getString(R.string.main_3),v->Shell.run(r->{
            if(isDestroyed()||isFinishing())return;
            feedbackCategory=r.ok?FeedbackPolicy.Category.GENERAL:FeedbackPolicy.Category.SHIZUKU_TEST_FAILED;
            String s=r.output==null?"":r.output.trim();
            output.setText(!r.ok?s:s.matches("(?s)^uid=2000(?:\\D.*|$)")?getString(R.string.main_ok_shell)
                    :s.matches("(?s)^uid=0(?:\\D.*|$)")?getString(R.string.main_ok_root):getString(R.string.main_ok_other,s));
        },"id"));
        output=Ui.text(inner,"",13);
    }
    private void refresh(){
        if(isDestroyed()||isFinishing())return;
        boolean ok=Shell.ready();
        mode.setText(getString(R.string.desk_mode_selector,getString(pro?R.string.desk_pro:R.string.desk_std)));
        surface(mode,pro?tint(this):paper(this),16,true);pad(mode,12,6);
        access.setVisibility(pro&&query.getText().toString().trim().isEmpty()?View.VISIBLE:View.GONE);
        access.findViewWithTag("home.access").setVisibility(expanded?View.VISIBLE:View.GONE);
        accessLabel.setText(ok?getString(R.string.desk_connected,Shell.rootServer()?"Root":"ADB")
                :getString(R.string.desk_disconnected,getString(R.string.desk_access)));
        accessLabel.setTextColor(ok?(Ui.dark(this)?0xff71e1bb:0xff047658):blue(this));
        disclosure.setRotation(expanded?180:0);
        status.setText(Shell.connectionMessage());
        action.setVisibility(!ok&&Shell.running()?View.VISIBLE:View.GONE);action.setEnabled(!ok&&Shell.running());
        guide.setVisibility(ok?View.GONE:View.VISIBLE);
        test.setEnabled(ok);test.setVisibility(ok?View.VISIBLE:View.GONE);
        boolean installed=false;
        if(pro&&expanded&&!ok)try{installed=getPackageManager().getLaunchIntentForPackage(SHIZUKU)!=null;}catch(RuntimeException ignored){}
        openShizuku.setVisibility(!ok&&installed?View.VISIBLE:View.GONE);
        getShizuku.setVisibility(!ok&&!installed?View.VISIBLE:View.GONE);
    }
    private void render(){
        String q=query.getText().toString().trim();boolean searching=!q.isEmpty();
        device.setVisibility(searching?View.GONE:View.VISIBLE);
        if(searching)device.stop();else if(resumed)device.start();
        access.setVisibility(!searching&&pro?View.VISIBLE:View.GONE);
        clear.setVisibility(query.length()>0?View.VISIBLE:View.GONE);tools.setVisibility(searching?View.GONE:View.VISIBLE);
        for(int i=0;i<tabs.length;i++){
            tabs[i].setSelected(i==tab);tabs[i].setTextColor(i==tab?blue(this):Ui.muted(this));
            tabs[i].setTypeface(i==tab?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            tabs[i].setBackground(null);
            if(i==tab)tabs[i].setBackground(new android.graphics.drawable.InsetDrawable(Ui.round(tint(this),13,this),
                    dp(this,2),dp(this,7),dp(this,2),dp(this,7)));
            pad(tabs[i],4,9);
        }
        List<Tool> visible=new ArrayList<>();
        if(searching){
            String[] terms=ToolSearch.terms(q);
            for(Tool t:ToolCatalog.ALL)if(ToolSearch.matches(indexes.get(t.module),terms))visible.add(t);
        }else if(tab>0){
            String raw=prefs.getString(tab==1?"pinOrder":"recent","");
            for(String name:raw.split(",")){
                Tool t=ToolCatalog.byName(name);
                if(t!=null&&(tab==2||stars.contains(name))&&!visible.contains(t))visible.add(t);
            }
            if(tab==1)for(Tool t:ToolCatalog.ALL)if(stars.contains(t.module.name())&&!visible.contains(t))visible.add(t);
        }else{
            if(pro)for(Tool t:ToolCatalog.ALL)if(t.advanced)visible.add(t);
            for(Tool t:ToolCatalog.ALL)if(!t.advanced)visible.add(t);
        }
        grid.removeAllViews();
        if(searching)gap(grid,12);
        if(visible.isEmpty()){
            LinearLayout empty=panel(grid);gap(empty,16);
            TextView msg=label(this,getString(searching?R.string.desk_empty:tab==1?R.string.desk_no_pins:R.string.desk_no_history),15,Ui.muted(this),false);
            msg.setGravity(Gravity.CENTER);empty.addView(msg,lp(-1,-2));gap(empty,16);
            if(!searching){Button all=Ui.button(empty,getString(R.string.desk_all),v->{tab=0;render();});secondary(all);}
            return;
        }
        Tool bench=ToolCatalog.byName("WORKBENCH");
        if(tab==0&&!searching&&visible.remove(bench)){
            grid.addView(workbenchTile(bench),lp(-1,-2));gap(grid,11);
        }
        android.content.res.Configuration cfg=getResources().getConfiguration();
        int cols=cfg.screenWidthDp>=840?4:cfg.screenWidthDp>=590?3:2;
        if(cfg.fontScale>1.35f||cfg.screenWidthDp<335)cols=Math.max(1,cols-1);
        if(cfg.fontScale>1.75f)cols=1;
        for(int i=0;i<visible.size();i+=cols){
            LinearLayout row=tileRow(this);grid.addView(row,lp(-1,-2));
            for(int j=0;j<cols;j++){
                View card=i+j<visible.size()?tile(visible.get(i+j)):new android.widget.Space(this);
                LinearLayout.LayoutParams slot=flex();
                if(j>0)slot.setMarginStart(dp(this,11));
                row.addView(card,slot);
            }
            gap(grid,11);
        }
        if(!searching&&tab==2)secondary(Ui.button(grid,getString(R.string.desk_erase),v->erase(false)));
    }
    private void pinAction(LinearLayout row,Tool tool){
        String key=tool.module.name();
        ImageView star=action(row,R.drawable.desk_star,"",v->{
            if(stars.contains(key))stars.remove(key);else stars.add(key);
            String order=prefs.getString("pinOrder","");
            if(stars.contains(key))order=ToolSearch.promote(order,key,ToolCatalog.ALL.length);
            else order=(","+order+",").replace(","+key+",",",").replaceAll("^,+|,+$","");
            prefs.edit().putStringSet("stars",new HashSet<>(stars)).putString("pinOrder",order).apply();
            if(tab==1&&query.length()==0)render();else starState((ImageView)v,tool);
        });
        star.setTag("pin."+key);starState(star,tool);
    }
    private LinearLayout workbenchTile(Tool tool){
        LinearLayout card=line(this,true);card.setTag("tool.WORKBENCH");
        surface(card,Ui.dark(this)?0xff272650:0xffe8e8ff,19,false);
        card.setPadding(dp(this,14),dp(this,13),dp(this,6),dp(this,13));
        ImageView glyph=icon(this,tool.icon,Color.WHITE);pad(glyph,9,9);
        android.graphics.drawable.GradientDrawable gradient=new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,new int[]{0xff476cf2,0xff6138bd});
        gradient.setCornerRadius(dp(this,14));glyph.setBackground(gradient);
        card.addView(glyph,lp(dp(this,46),dp(this,46)));gap(card,13);
        LinearLayout text=line(this,false);card.addView(text,flex());
        text.addView(label(this,getString(tool.title),17,ink(this),true));gap(text,3);
        text.addView(label(this,getString(tool.note),13,Ui.dark(this)?0xffc9c6ff:0xff4a4984,false));
        pinAction(card,tool);card.setOnClickListener(v->launch(tool));
        card.setOnLongClickListener(v->toolOptions(tool));
        return card;
    }
    private boolean toolOptions(Tool tool){
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(tool.module.title(this))
                .setMessage(tool.module.description(this)).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.desk_open,(d,i)->launch(tool));
        android.content.pm.ShortcutManager manager=getSystemService(android.content.pm.ShortcutManager.class);
        try{
            if(manager!=null&&manager.isRequestPinShortcutSupported()){
                dialog.setNeutralButton(R.string.bench_pin,(d,w)->{
                    try{
                        Intent route=new Intent(this,MainActivity.class).setAction(getPackageName()+".tool."+tool.module.name());
                        android.content.pm.ShortcutInfo item=new android.content.pm.ShortcutInfo.Builder(this,"tool."+tool.module.name())
                                .setShortLabel(getString(tool.title)).setIntent(route)
                                .setIcon(android.graphics.drawable.Icon.createWithResource(this,R.mipmap.ic_launcher)).build();
                        if(!manager.requestPinShortcut(item,null))unavailable();
                    }catch(RuntimeException e){unavailable();}
                });
            }
        }catch(RuntimeException ignored){}
        show(dialog);return true;
    }
    private void shortcut(Intent intent){
        String key=getPackageName()+".tool.";
        String action=intent==null?null:intent.getAction();
        if(action==null||!action.startsWith(key))return;
        Tool t=ToolCatalog.byName(action.substring(key.length()));
        // Route only by known module. Do not forward caller extras, URIs, grants or commands.
        if(t!=null)launch(t);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);shortcut(intent);
    }
    private LinearLayout tile(Tool tool){
        String key=tool.module.name();
        LinearLayout tile=line(this,false);tile.setTag("tool."+key);surface(tile,paper(this),19,true);
        tile.setPadding(dp(this,14),dp(this,10),dp(this,10),dp(this,15));
        LinearLayout row=line(this,true);tile.addView(row,lp(-1,-2));
        ImageView img=icon(this,tool.icon,Ui.dark(this)?mix(tool.color,0.50f):tool.color);
        img.setBackground(Ui.round(Ui.dark(this)?(tool.color&0xffffff)|0x68_000000:mix(tool.color,0.90f),13,this));pad(img,9,9);
        row.addView(img,lp(dp(this,40),dp(this,40)));
        row.addView(new android.widget.Space(this),flex());
        pinAction(row,tool);
        gap(tile,7);
        String title=getString(tool.title);
        TextView label=label(this,title,16,ink(this),true);label.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(label,lp(-1,-2));gap(tile,5);
        TextView note=label(this,tool.advanced&&!pro?getString(R.string.desk_pro):getString(tool.note),12,Ui.muted(this),false);
        tile.addView(note);tile.setOnClickListener(v->launch(tool));
        tile.setOnLongClickListener(v->toolOptions(tool));
        return tile;
    }
    private int mix(int rgb,float a){
        return Color.rgb((int)(Color.red(rgb)*(1-a)+255*a),(int)(Color.green(rgb)*(1-a)+255*a),(int)(Color.blue(rgb)*(1-a)+255*a));
    }
    private void starState(ImageView star,Tool t){
        boolean saved=stars.contains(t.module.name());
        star.setImageResource(saved?R.drawable.desk_saved:R.drawable.desk_star);
        star.setColorFilter(saved?0xffea9c08:Ui.dark(this)?0xff92a0bb:0xff98a8c0);
        star.setSelected(saved);star.setContentDescription(getString(saved?R.string.desk_unpin:R.string.desk_pin)+" · "+getString(t.title));
    }
    private void launch(Tool t){
        endInput();
        if(!pro&&t.advanced){
            show(new AlertDialog.Builder(this).setTitle(t.module.title(this)).setMessage(getString(R.string.desk_pro_info)+"\n\n"+t.module.description(this))
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.main_switch_pro,(d,w)->{setPro(true);launch(t);}));
            return;
        }
        try{
            startActivity(new Intent(this,t.module.screen()).putExtra("module",t.module.name()));
            if(prefs.getBoolean("remember",true))prefs.edit().putString("recent",
                    ToolSearch.promote(prefs.getString("recent",""),t.module.name(),8)).apply();
        }catch(RuntimeException ignored){unavailable();}
    }
    private void unavailable(){Toast.makeText(this,R.string.desk_unavailable,Toast.LENGTH_SHORT).show();}
    @Override protected void onResume(){
        super.onResume();resumed=true;Shell.listen(shellChanged);Shell.connect();refresh();
        if(device.getVisibility()==View.VISIBLE)device.start();
        if(tab==2)render();download.removeCallbacks(transferTick);transferTick.run();
    }
    @Override protected void onPause(){
        resumed=false;Shell.unlisten(shellChanged);device.stop();download.removeCallbacks(transferTick);super.onPause();
    }
    @Override protected void onDestroy(){if(popup!=null)popup.dismiss();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putString("query",query.getText().toString());out.putInt("tab",tab);
        out.putBoolean("expanded",expanded);out.putInt("y",scroll.getScrollY());
    }
    @Override public void onBackPressed(){
        if(query.length()>0){query.setText("");endInput();}
        else if(tab!=0){tab=0;render();}
        else super.onBackPressed();
    }
}
