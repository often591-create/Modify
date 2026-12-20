package com.often591.modify;

import static com.often591.modify.Desk.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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
import com.often591.modify.wifi.service.DownloadService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final String SHIZUKU="moe.shizuku.privileged.api";
    private SharedPreferences prefs;
    private LinearLayout page,grid,access,connection,searchBar;
    private SegmentBar tools;
    private DevicePanel device;
    private TaskGuide tasks;
    private LinearLayout shortcuts;
    private ScrollView scroll;
    private TextView status,output,accessLabel,mode;
    private Trust.Steps steps;
    private Button action,test,openShizuku,getShizuku,download;
    private final TextView[] tabs=new TextView[3];
    private final EnumMap<Module,String> indexes=new EnumMap<>(Module.class);
    private EditText query;
    private ImageView clear,disclosure;
    private boolean pro,expanded,resumed,more;
    private Button catalogue,hub;
    private int welcome;
    private int tab;
    private String recentSnapshot;
    private int category;
    private android.widget.HorizontalScrollView categories;
    private final List<TextView> filters=new ArrayList<>();
    private TextView resultCount;
    private boolean compact,launching;
    private Bundle beforeSearch;
    private List<Module> searchResults;
    private int scrollGeneration;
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
        more=saved!=null&&saved.getBoolean("more");
        welcome=saved==null?(prefs.contains("pro")?0:1):saved.getInt("welcome");
        compact=prefs.getBoolean("compact",false);
        category=saved==null?0:saved.getInt("category",0);
        stars=new HashSet<>(prefs.getStringSet("stars",java.util.Collections.emptySet()));
        if(saved!=null){recentSnapshot=saved.getString("recentSnapshot");tab=saved.getInt("tab");expanded=saved.getBoolean("expanded");}
        page=Ui.page(this);
        // Focusing the tall content child scrolls it past the status-bar inset on API 35.
        // Keep the viewport focused until the user actually taps the search field.
        scroll=(ScrollView)page.getParent();
        scroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
        page.setPadding(dp(this,18),dp(this,8),dp(this,18),dp(this,30));
        bar();
        shortcuts=line(this,false);page.addView(shortcuts,lp(-1,-2));
        access=line(this,false);page.addView(access,lp(-1,-2));
        download=Ui.button(page,"",v->launch(Module.DOWNLOAD,v));
        download.setVisibility(View.GONE);secondary(download);
        gap(page,14);
        query=new EditText(this);query.setHint(R.string.desk_search);query.setTag("home.query");
        query.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        searchBar=searchBox(page,query);
        tasks=new TaskGuide(this,page,t->launch(t,tasks.entry));
        tasks.entry.setMaxWidth(Integer.MAX_VALUE);tasks.entry.setLayoutParams(lp(-1,-2));
        tasks.entry.setMinHeight(dp(this,50));tasks.entry.setSingleLine(false);
        catalogue=Ui.button(page,getString(R.string.start_less),v->catalogue(false));
        secondary(catalogue);catalogue.setTag("home.less");
        clear=action(searchBar,R.drawable.desk_clear,getString(R.string.desk_clear),v->{query.setText("");endInput();});
        clear.setVisibility(View.GONE);
        tools=new SegmentBar(this);page.addView(tools,lp(-1,-2));gap(page,1);
        int[] names={R.string.desk_all,R.string.desk_stars,R.string.desk_recent};
        for(int i=0;i<3;i++){
            final int n=i;
            TextView t=label(this,getString(names[i]),14,ink(this),true);
            t.setTag("home.tab."+i);t.setMinHeight(dp(this,50));t.setGravity(Gravity.CENTER);
            Motion.press(t);
            t.setOnClickListener(v->{
                Motion.tap(v);more=!pro;int dir=n-tab;tab=n;recentSnapshot=null;
                if(n==0){category=0;categories.scrollTo(0,0);}
                endInput();render();Motion.page(grid,dir);
            });
            tabs[i]=t;tools.addView(t,flex());
        }
        buildCategories();
        resultCount=Ui.text(page,"",13);
        grid=line(this,false);page.addView(grid,lp(-1,-2));
        LinearLayout footer=line(this,true);page.addView(footer,lp(-1,-2));
        hub=Ui.button(footer,getString(R.string.start_more)+"  ›",v->catalogue(true));
        hub.setLayoutParams(flex());hub.setTag("home.more");gap(footer,8);
        Button studio=Ui.button(footer,getString(R.string.studio_studio),v->startActivityForResult(new Intent(this,StudioActivity.class),2000));
        studio.setLayoutParams(flex());secondary(studio);studio.setTag("home.studio");
        if(saved!=null){
            query.setText(saved.getString("query",""));
            String value=query.getText().toString();
            query.setSelection(HomeAnchor.cursor(value,saved.getInt("queryStart",-1)),
                    HomeAnchor.cursor(value,saved.getInt("queryEnd",-1)));
            beforeSearch=saved.getBundle("beforeSearch");
        }
        query.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            @Override public void onTextChanged(CharSequence s,int a,int b,int c){}
            @Override public void afterTextChanged(android.text.Editable s){
                boolean searching=!s.toString().trim().isEmpty();
                if(searching&&searchResults==null){
                    scrollGeneration++;
                    if(beforeSearch==null)beforeSearch=position();
                }
                boolean changing=searching!=(searchResults!=null);
                render();
                if(changing)Motion.reveal(grid,6,0);
                if(!searching&&beforeSearch!=null){
                    restorePosition(beforeSearch);beforeSearch=null;
                }
            }
        });
        query.setOnEditorActionListener((v,i,e)->{
            if(e!=null&&e.getAction()!=android.view.KeyEvent.ACTION_DOWN)return true;
            List<Module> matches=Module.ranked(this,searchIndex(),query.getText().toString().trim());
            if(matches.size()==1)launch(matches.get(0));else endInput();
            return true;
        });
        refresh();render();
        if(saved==null)Motion.rows(grid);
        else restorePosition(saved.getBundle("viewport"));
        ToolArtwork.refreshOldPins(this);
        if(welcome!=0)welcome();
        else if(saved==null)shortcut(getIntent());
    }
    private void welcome(){
        if(welcome==1){
            show(new Welcome(this,R.string.start_welcome).mode(on->{
                popup.dismiss();
                setPro(on);
                if(getIntent().getAction()!=null&&getIntent().getAction().startsWith(getPackageName()+".tool.")){
                    welcome=0;shortcut(getIntent());return;
                }
                welcome=2;welcome();
            }));
        }else{
            Runnable done=()->{welcome=0;popup.dismiss();};
            show(new Welcome(this,R.string.start_ask).intent(pro,
                t->{done.run();launch(t);},()->{done.run();tasks.choose();},
                ()->{welcome=1;welcome();},done));
        }
    }
    private void catalogue(boolean open){
        more=open;tab=0;category=0;recentSnapshot=null;beforeSearch=null;
        categories.scrollTo(0,0);endInput();scrollGeneration++;
        render();scroll.scrollTo(0,0);Motion.reveal(grid,8,0);
    }
    private Bundle position(){
        Bundle state=new Bundle();
        int y=scroll.getScrollY();state.putInt("y",y);
        if(y<=0)return state;
        HomeAnchor anchor=new HomeAnchor();
        android.graphics.Rect rect=new android.graphics.Rect();
        for(Module tool:Module.ALL){
            String tag="tool."+tool.name();
            View card=grid.findViewWithTag(tag);
            if(card==null||card.getHeight()==0)continue;
            card.getDrawingRect(rect);scroll.offsetDescendantRectToMyCoords(card,rect);
            anchor.consider(tag,rect.top-y,rect.bottom-y,scroll.getHeight());
        }
        state.putString("tag",anchor.tool);state.putFloat("fraction",anchor.fraction);
        return state;
    }
    private void restorePosition(Bundle state){
        if(state==null)return;
        int generation=++scrollGeneration;
        scroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if(generation!=scrollGeneration||isDestroyed())return true;
                int y=state.getInt("y");
                String tag=state.getString("tag");
                View card=tag==null?null:grid.findViewWithTag(tag);
                if(card!=null){
                    android.graphics.Rect rect=new android.graphics.Rect();
                    card.getDrawingRect(rect);scroll.offsetDescendantRectToMyCoords(card,rect);
                    y=HomeAnchor.target(rect.top,rect.height(),scroll.getHeight(),state.getFloat("fraction"),y);
                }
                scroll.scrollTo(0,y);return true;
            }
        });
        scroll.invalidate();
    }
    private void buildCategories(){
        categories=new android.widget.HorizontalScrollView(this);
        categories.setHorizontalScrollBarEnabled(false);
        LinearLayout row=line(this,true);
        categories.addView(row);
        page.addView(categories,lp(-1,-2));
        String[] labels=getResources().getStringArray(R.array.exp_groups);
        for(int i=0;i<labels.length;i++){
            final int index=i;
            TextView chip=label(this,labels[i],13,ink(this),true);
            chip.setTag("home.category."+i);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(dp(this,48));
            Motion.press(chip);
            chip.setOnClickListener(v->{
                Motion.tap(v);int dir=index-category;category=index;render();Motion.page(grid,dir);
                int to=v.getLeft()-(categories.getWidth()-v.getWidth())/2;
                if(Motion.speed(this)==0)categories.scrollTo(to,0);else categories.smoothScrollTo(to,0);
            });
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,-2);
            params.setMarginEnd(dp(this,7));
            row.addView(chip,params);filters.add(chip);
        }
        if(category<0||category>=filters.size())category=0;
        categories.post(()->categories.scrollTo(Math.max(0,filters.get(category).getLeft()-dp(this,18)),0));
    }
    private static int group(Module m){
        switch(m){
            case APPS:case CAPABILITIES:case MONITOR:case HISTORY:case PRELOADED:case ADB_HOST:return 1;
            case WORKBENCH:case INSTALL:case FILES:case RECYCLE:case INTEGRITY:return 2;
            case NETWORK:case DOWNLOAD:return 3;
            case CONVERT:case PHOTO_GRADE:case BLUETOOTH:return 4;
            default:return 5;
        }
    }
    private void basicSettings(){
        LinearLayout box=line(this,false);pad(box,20,10);
        if(!pro)secondary(Ui.button(box,getString(R.string.start_shortcuts),v->{
            show(new HomeShortcuts(this,prefs).edit(prefs,()->{
                query.setText("");catalogue(false);
            }));
        }));
        android.widget.CheckBox suggestions=new android.widget.CheckBox(this);
        if(!pro){
            suggestions.setText(R.string.daily_suggest);
            suggestions.setChecked(prefs.getBoolean("dailySuggest",false));
            box.addView(suggestions);
        }
        Ui.text(box,getString(R.string.start_plain),15);
        android.widget.Switch motion=new android.widget.Switch(this);
        motion.setText(R.string.start_motion);motion.setMinHeight(dp(this,52));
        int speed=prefs.getInt("motion",1);
        motion.setChecked(speed!=0);box.addView(motion,lp(-1,-2));
        Runnable apply=()->{
            if(!pro)prefs.edit().putBoolean("dailySuggest",suggestions.isChecked()).apply();
            if(motion.isChecked()!=(speed!=0))
                prefs.edit().putInt("motion",motion.isChecked()?prefs.getInt("lastSpeed",1):0)
                    .putInt("lastSpeed",speed>0?speed:1).apply();
        };
        ScrollView sheet=new ScrollView(this);sheet.addView(box);
        show(new AlertDialog.Builder(this).setTitle(R.string.exp_settings).setView(sheet)
            .setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton(R.string.start_advanced,(dialog,which)->{apply.run();experience();})
            .setPositiveButton(android.R.string.ok,(dialog,which)->{apply.run();recreate();}));
    }
    private void experience(){
        ScrollView s=new ScrollView(this);
        LinearLayout content=line(this,false);s.addView(content);pad(content,22,8);
        Ui.section(content,getString(R.string.visual_palette));
        String[] colors=getResources().getStringArray(R.array.visual_names);
        android.widget.RadioGroup swatches=new android.widget.RadioGroup(this);
        swatches.setOrientation(getResources().getConfiguration().fontScale>1.2f||
                getResources().getConfiguration().screenWidthDp<380?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        for(int i=0;i<colors.length;i++){
            android.widget.RadioButton swatch=new android.widget.RadioButton(this);
            swatch.setId(View.generateViewId());swatch.setTag("palette."+i);
            swatch.setText(colors[i]);swatch.setTextSize(13);swatch.setMinHeight(dp(this,48));
            swatch.setButtonTintList(android.content.res.ColorStateList.valueOf(Palette.accent(this,i)));
            swatch.setTextColor(Palette.accent(this,i));
            swatches.addView(swatch,swatches.getOrientation()==LinearLayout.HORIZONTAL?
                    new android.widget.RadioGroup.LayoutParams(0,-2,1):new android.widget.RadioGroup.LayoutParams(-1,-2));
            if(i==Palette.choice(this))swatches.check(swatch.getId());
        }
        content.addView(swatches);
        TextView sample=Ui.text(content,getString(R.string.visual_preview),16);
        sample.setTag("palette.preview");sample.setGravity(Gravity.CENTER);pad(sample,14,16);
        sample.setTextColor(android.graphics.Color.WHITE);
        Runnable paint=()->{
            int n=swatches.indexOfChild(swatches.findViewById(swatches.getCheckedRadioButtonId()));
            if(n<0)return;
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0xff101e38,Palette.solidAt(n)});
            bg.setCornerRadius(dp(this,18));sample.setBackground(bg);
            sample.setText(getString(R.string.visual_sample,colors[n],getString(R.string.visual_preview)));
        };
        paint.run();
        Ui.section(content,getString(R.string.exp_speed));
        android.widget.RadioGroup speeds=new android.widget.RadioGroup(this);
        String[] names=getResources().getStringArray(R.array.exp_choices);
        for(int i=0;i<names.length;i++){
            android.widget.RadioButton option=new android.widget.RadioButton(this);
            option.setId(View.generateViewId());option.setText(names[i]);speeds.addView(option);
            if(i==prefs.getInt("motion",1))speeds.check(option.getId());
        }
        content.addView(speeds);
        android.widget.CheckBox origin=new android.widget.CheckBox(this);
        origin.setText(R.string.origin_motion);origin.setTag("motion.origin");
        origin.setChecked(prefs.getBoolean("origin",true));content.addView(origin);
        ZoomPicker zoom=new ZoomPicker(content,null,ZoomMotion.current(this),
                ()->Math.max(0,speeds.indexOfChild(speeds.findViewById(speeds.getCheckedRadioButtonId()))));
        zoom.enabled(origin.isChecked());
        TextView pathLabel=Ui.section(content,getString(R.string.path_style));
        android.widget.Spinner style=new android.widget.Spinner(this);
        style.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
                ToolProfiles.styles(this)));
        style.setSelection(prefs.getInt("style",0));content.addView(style);
        Runnable preview=()->{
            int speed=Math.max(0,speeds.indexOfChild(speeds.findViewById(speeds.getCheckedRadioButtonId())));
            if(origin.isChecked()){sample.clearAnimation();zoom.play();}
            else Motion.enter(sample,style.getSelectedItemPosition(),speed);
        };
        Runnable paths=()->{
            int show=origin.isChecked()?View.GONE:View.VISIBLE;
            style.setVisibility(show);pathLabel.setVisibility(show);
            zoom.enabled(origin.isChecked());
        };
        paths.run();
        origin.setOnCheckedChangeListener((v,on)->{paths.run();preview.run();});
        sample.setOnClickListener(v->preview.run());
        swatches.setOnCheckedChangeListener((v,id)->{paint.run();preview.run();});
        speeds.setOnCheckedChangeListener((v,id)->preview.run());
        style.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long id){if(!origin.isChecked())preview.run();}
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
        android.widget.CheckBox touch=new android.widget.CheckBox(this),dense=new android.widget.CheckBox(this);
        touch.setText(R.string.exp_touch);touch.setChecked(prefs.getBoolean("touchFeedback",false));
        dense.setText(R.string.exp_dense);dense.setChecked(compact);content.addView(touch);content.addView(dense);
        Ui.section(content,getString(R.string.personal_layout));
        android.widget.Spinner layout=new android.widget.Spinner(this);
        layout.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
                getResources().getStringArray(R.array.personal_styles)));
        layout.setSelection(prefs.getInt("layout",0));content.addView(layout);
        Ui.text(content,getString(R.string.personal_hint),13);
        Ui.text(content,getString(R.string.exp_follow),13);
        Desk.secondary(Ui.button(content,getString(R.string.profile_title),v->ToolProfiles.show(this)));
        show(new AlertDialog.Builder(this).setTitle(R.string.exp_settings).setView(s)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    int choice=speeds.indexOfChild(speeds.findViewById(speeds.getCheckedRadioButtonId()));
                    prefs.edit().putBoolean("origin",origin.isChecked()).putInt(ZoomMotion.KEY,ZoomMotion.safe(zoom.selection())).putInt("palette",Math.max(0,swatches.indexOfChild(swatches.findViewById(swatches.getCheckedRadioButtonId()))))
                            .putInt("style",Math.max(0,style.getSelectedItemPosition())).putInt("motion",Math.max(0,choice)).putBoolean("compact",dense.isChecked())
                            .putInt("layout",Math.max(0,layout.getSelectedItemPosition())).putBoolean("touchFeedback",touch.isChecked()).apply();
                    recreate();
                }));
    }
    private void bar(){
        LinearLayout row=line(this,true);page.addView(row,lp(-1,-2));
        ImageView mark=new ImageView(this);
        mark.setTag("home.logo");
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mark.setImageResource(R.mipmap.ic_launcher);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(mark,lp(dp(this,38),dp(this,38)));gap(row,10);
        TextView title=label(this,"Modify",24,ink(this),true);title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setAutoSizeTextTypeUniformWithConfiguration(15,24,1,android.util.TypedValue.COMPLEX_UNIT_SP);title.setMaxLines(1);
        row.addView(title,new LinearLayout.LayoutParams(0,dp(this,45),1));
        mode=label(this,"",13,blue(this),true);mode.setTag("home.mode");
        Motion.press(mode);mode.setOnClickListener(v->{Motion.tap(v);modes();});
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
        if(resumed&&on!=pro){
            if(on)Shell.listen(shellChanged);else Shell.unlisten(shellChanged);
        }
        if(!on){FrameProfiler.stop();FrameProfiler.update(this);}
        pro=on;more=false;prefs.edit().putBoolean("pro",on).apply();expanded=false;tab=0;category=0;
        categories.scrollTo(0,0);
        beforeSearch=null;scrollGeneration++;
        if(query.length()>0)query.setText("");else render();
        endInput();refresh();scroll.scrollTo(0,0);
        Motion.reveal(on?access:grid,12,0);
    }
    private void metrics(){
        show(new AlertDialog.Builder(this).setTitle(R.string.desk_device).setView(device.trafficDetail()).setOnDismissListener(d->device.dismissDetail())
                .setPositiveButton(R.string.desk_monitor,(d,w)->launch(Module.MONITOR,device))
                .setNegativeButton(android.R.string.cancel,null));
    }
    @Override protected void onActivityResult(int request,int code,Intent data){
        super.onActivityResult(request,code,data);
        if(request==DeviceCheck.EXPORT&&code==RESULT_OK)DeviceCheck.save(this,data);
        if(request==2000&&code==RESULT_OK){
            String tool=data==null?null:data.getStringExtra("launch");
            if(tool!=null){
                launching=false;
                page.post(()->{if(!isFinishing()&&!isDestroyed())launch(Module.byName(tool));});
            }else recreate();
        }
    }
    private void settings(){
        int[] looks={R.string.look_system,R.string.look_light,R.string.look_dark};
        boolean remember=prefs.getBoolean("remember",true);
        String[] entries={getString(pro?R.string.main_switch_normal:R.string.main_switch_pro),
                getString(R.string.main_look,getString(looks[Appearance.get(this)])),
                (remember?"✓   ":"○   ")+getString(R.string.desk_remember),getString(R.string.desk_erase),
                getString(R.string.feedback_title),getString(R.string.exp_settings),getString(R.string.trust_title),
                getString(R.string.trust_field),"Modify  v"+BuildConfig.VERSION_NAME};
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
                case 5:basicSettings();break;
                case 6:Trust.privacy(this);break;
                case 7:DeviceCheck.show(this);break;
                default:show(new AlertDialog.Builder(this).setTitle(entries[8]).setMessage(getString(R.string.desk_normal_note)
                        +"\n\n"+getString(R.string.desk_pro_info)).setPositiveButton(android.R.string.ok,null));
            }
        }).setNegativeButton(android.R.string.cancel,null));
    }
    private void erase(boolean disable){
        show(new AlertDialog.Builder(this).setTitle(R.string.desk_erase).setMessage(R.string.desk_erase_hint)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    recentSnapshot=null;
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
    @Override public boolean onKeyShortcut(int code,android.view.KeyEvent event){
        if(event.hasModifiers(android.view.KeyEvent.META_CTRL_ON)&&code==android.view.KeyEvent.KEYCODE_F){
            if(searchResults==null&&beforeSearch==null)beforeSearch=position();
            query.requestFocus();query.selectAll();return true;
        }
        if(pro&&event.hasModifiers(android.view.KeyEvent.META_CTRL_ON)&&code>=android.view.KeyEvent.KEYCODE_1&&code<=android.view.KeyEvent.KEYCODE_9){
            Module bound=ToolProfiles.bound(this,code-android.view.KeyEvent.KEYCODE_1+1);
            if(bound!=null){launch(bound);return true;}
        }
        if(pro&&event.isCtrlPressed()&&code==android.view.KeyEvent.KEYCODE_K){
            QuickLaunch.show(this,searchIndex(),this::launch);return true;
        }
        return super.onKeyShortcut(code,event);
    }
    private void buildAccess(){
        gap(access,10);
        LinearLayout lab=line(this,true);access.addView(lab,lp(-1,-2));
        Button labButton=Ui.button(lab,getString(R.string.quick_lab),v->Origin.open(this,v,new Intent(this,LabActivity.class)));
        labButton.setTag("home.lab");labButton.setLayoutParams(flex());gap(lab,8);
        Button quick=Ui.button(lab,getString(R.string.quick_title),v->QuickLaunch.show(this,searchIndex(),t->launch(t,v)));
        quick.setTag("home.quick");quick.setLayoutParams(flex());secondary(quick);
        FrameProfiler.button(this,access);
        LinearLayout card=panel(access);pad(card,12,3);
        connection=line(this,true);connection.setTag("home.connection");connection.setMinimumHeight(dp(this,45));card.addView(connection,lp(-1,-2));
        connection.setOnClickListener(v->{
            Motion.tap(v);
            if(Motion.speed(this)>0)android.transition.TransitionManager.beginDelayedTransition(page,
                    new android.transition.AutoTransition().setDuration(Motion.speed(this)==2?55:90));
            expanded=!expanded;refresh();
        });
        accessLabel=label(this,"",14,blue(this),true);connection.addView(accessLabel,flex());
        disclosure=icon(this,R.drawable.desk_down,Ui.muted(this));connection.addView(disclosure,lp(dp(this,20),dp(this,20)));
        LinearLayout inner=line(this,false);inner.setTag("home.access");card.addView(inner,lp(-1,-2));
        status=Ui.text(inner,"",14);
        steps=new Trust.Steps(this,inner);
        action=Ui.button(inner,getString(R.string.main_1),v->{
            feedbackCategory=FeedbackPolicy.Category.GENERAL;
            try{if(Shell.running()&&!Shell.granted())Shell.requestPermission(1);else Shell.connect();}
            catch(RuntimeException e){feedbackCategory=FeedbackPolicy.Category.SHIZUKU_AUTH_FAILED;output.setText(getString(R.string.main_2,e));}
        });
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
        mode.setText(getString(R.string.desk_mode_selector,getString(pro?R.string.desk_pro:R.string.desk_std)));
        surface(mode,pro?tint(this):paper(this),16,true);pad(mode,12,6);
        access.setVisibility(pro&&query.getText().toString().trim().isEmpty()?View.VISIBLE:View.GONE);
        if(!pro)return;
        if(connection==null)buildAccess();
        boolean ok=Shell.ready();
        access.findViewWithTag("home.access").setVisibility(expanded?View.VISIBLE:View.GONE);
        accessLabel.setText(ok?getString(R.string.desk_connected,Shell.rootServer()?"Root":"ADB")
                :getString(R.string.desk_disconnected,getString(R.string.start_linked)));
        accessLabel.setTextColor(ok?(Ui.dark(this)?0xff71e1bb:0xff047658):blue(this));
        Motion.turn(disclosure,expanded);
        status.setText(Shell.connectionMessage());
        action.setVisibility(!ok&&Shell.running()?View.VISIBLE:View.GONE);action.setEnabled(!ok&&Shell.running());

        test.setEnabled(ok);test.setVisibility(ok?View.VISIBLE:View.GONE);
        boolean installed=false;
        if(pro&&expanded&&!ok)try{installed=getPackageManager().getLaunchIntentForPackage(SHIZUKU)!=null;}catch(RuntimeException ignored){}
        if(expanded)steps.update(installed,Shell.running(),Shell.granted(),ok);
        openShizuku.setVisibility(!ok&&installed?View.VISIBLE:View.GONE);
        getShizuku.setVisibility(!ok&&!installed&&!Shell.running()?View.VISIBLE:View.GONE);
    }
    private void render(){
        String q=query.getText().toString().trim();boolean searching=!q.isEmpty();
        boolean simple=!pro&&!more;
        ((View)hub.getParent()).setVisibility(simple&&!searching?View.VISIBLE:View.GONE);
        catalogue.setVisibility(!pro&&more&&!searching?View.VISIBLE:View.GONE);
        boolean overview=!simple&&tab==0&&!searching&&prefs.getBoolean("device2",true);
        if(overview&&device==null){
            device=new DevicePanel(this);device.setTag("home.device");device.setOnClickListener(v->metrics());
            page.addView(device,page.indexOfChild(access),lp(-1,-2));
        }
        if(device!=null){
            device.setVisibility(overview?View.VISIBLE:View.GONE);
            if(!overview)device.stop();else if(resumed)device.start();
        }
        boolean suggest=(!simple||prefs.getBoolean("dailySuggest",false))&&!searching&&tab==0;
        if(suggest&&resumed&&(shortcuts.getVisibility()!=View.VISIBLE||shortcuts.getChildCount()==0||prefs.getBoolean("dailySuggest",false)))
            HomeStrip.fill(this,shortcuts,prefs,pro,!pro&&!more,this::launch);
        shortcuts.setVisibility(suggest?View.VISIBLE:View.GONE);
        access.setVisibility(!searching&&pro?View.VISIBLE:View.GONE);
        clear.setVisibility(query.length()>0?View.VISIBLE:View.GONE);tools.setVisibility(simple||searching?View.GONE:View.VISIBLE);
        for(int i=0;i<tabs.length;i++){
            tabs[i].setSelected(i==tab);tabs[i].setTextColor(i==tab?blue(this):Ui.muted(this));
            tabs[i].setTypeface(i==tab?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);

            pad(tabs[i],4,9);
        }
        tools.select(tab);
        List<Module> visible=new ArrayList<>();
        if(searching){
            visible.addAll(Module.ranked(this,searchIndex(),q));
            if(visible.equals(searchResults))return;
            searchResults=new ArrayList<>(visible);
        }else if(tab>0){
            if(tab==2&&recentSnapshot==null)recentSnapshot=prefs.getString("recent","");
            String raw=tab==2?recentSnapshot:prefs.getString("pinOrder","");
            for(String name:raw.split(",")){
                Module t=Module.byName(name);
                if(t!=null&&(tab==2||stars.contains(name))&&!visible.contains(t))visible.add(t);
            }
            if(tab==1)for(Module t:Module.ALL)if(stars.contains(t.name())&&!visible.contains(t))visible.add(t);
        }else if(simple){
            visible.addAll(HomeShortcuts.visible(prefs));
        }else{
            if(pro)for(Module t:Module.ALL)if(t.advanced)visible.add(t);
            for(Module t:Module.ALL)if(!t.advanced)visible.add(t);
            if(!pro)for(Module t:Module.ALL)if(t.advanced)visible.add(t);
        }
        if(!searching)searchResults=null;
        categories.setVisibility(!simple&&!searching&&tab==0?View.VISIBLE:View.GONE);
        tasks.entry.setVisibility(searching||tab!=0?View.GONE:View.VISIBLE);
        if(!simple&&!searching&&tab==0){
            int[] counts=new int[filters.size()];
            counts[0]=visible.size();
            for(Module tool:visible)counts[group(tool)]++;
            if(counts[category]==0)category=0;
            if(category!=0)visible.removeIf(t->group(t)!=category);
            String[] names=getResources().getStringArray(R.array.exp_groups);
            for(int i=0;i<filters.size();i++){
                TextView chip=filters.get(i);
                chip.setVisibility(counts[i]==0?View.GONE:View.VISIBLE);
                chip.setText(getString(R.string.home_group_count,names[i],counts[i]));
                boolean chosen=i==category;
                chip.setSelected(chosen);
                surface(chip,chosen?bright(this):paper(this),21,!chosen);
                pad(chip,14,6);chip.setTextColor(chosen?android.graphics.Color.WHITE:ink(this));
            }
        }
        resultCount.setVisibility(searching||tab==1&&!visible.isEmpty()?View.VISIBLE:View.GONE);
        resultCount.setText(searching?getString(R.string.exp_results,visible.size()):getString(R.string.exp_up));
        grid.removeAllViews();
        if(tab==0&&!searching)gap(grid,11);
        if(searching)gap(grid,12);
        if(visible.isEmpty()){
            LinearLayout empty=panel(grid);gap(empty,16);
            TextView msg=label(this,getString(searching?R.string.desk_empty:tab==1?R.string.desk_no_pins:R.string.desk_no_history),15,Ui.muted(this),false);
            msg.setGravity(Gravity.CENTER);empty.addView(msg,lp(-1,-2));gap(empty,16);
            if(searching)secondary(Ui.button(empty,getString(R.string.action_browse_tasks),v->{
                query.setText("");endInput();tasks.entry.performClick();
            }));
            if(!searching){Button all=Ui.button(empty,getString(R.string.desk_all),v->tabs[0].performClick());secondary(all);}
            return;
        }
        Module bench=Module.WORKBENCH;
        if(tab==1&&!searching&&visible.size()>1)secondary(Ui.button(grid,getString(R.string.personal_arrange),v->arrange(visible)));
        int layout=prefs.getInt("layout",0);
        if(layout==1){
            for(Module tool:visible){grid.addView(listTile(tool),lp(-1,-2));gap(grid,7);}
            if(!searching&&tab==2)secondary(Ui.button(grid,getString(R.string.desk_erase),v->erase(false)));
            return;
        }
        if(!simple&&tab==0&&!searching&&!compact&&visible.remove(bench)){
            grid.addView(workbenchTile(bench),lp(-1,-2));gap(grid,11);
        }
        android.content.res.Configuration cfg=getResources().getConfiguration();
        int cols=cfg.screenWidthDp>=840?4:cfg.screenWidthDp>=590?3:2;
        if(cfg.fontScale>1.35f||cfg.screenWidthDp<335)cols=Math.max(1,cols-1);
        if(cfg.fontScale>1.75f)cols=1;
        if(layout==2)cols=Math.min(2,cols);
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
    private void pinAction(LinearLayout row,Module tool){
        if(tool.advanced&&!pro){
            ImageView lock=icon(this,R.drawable.home_lock,Ui.muted(this));
            lock.setTag("lock."+tool.name());pad(lock,10,10);
            row.addView(lock,lp(dp(this,44),dp(this,44)));return;
        }
        String key=tool.name();
        ImageView star=action(row,R.drawable.desk_star,"",v->{
            if(stars.contains(key))stars.remove(key);else stars.add(key);
            String order=prefs.getString("pinOrder","");
            if(stars.contains(key))order=ToolSearch.promote(order,key,Module.ALL.length);
            else order=(","+order+",").replace(","+key+",",",").replaceAll("^,+|,+$","");
            prefs.edit().putStringSet("stars",new HashSet<>(stars)).putString("pinOrder",order).apply();
            if(tab==1&&query.length()==0)render();else starState((ImageView)v,tool);
        });
        star.setTag("pin."+key);starState(star,tool);
        star.setOnLongClickListener(v->{
            stars.add(key);
            prefs.edit().putStringSet("stars",new HashSet<>(stars)).putString("pinOrder",
                    ToolSearch.promote(prefs.getString("pinOrder",""),key,Module.ALL.length)).apply();
            if(tab==1&&query.length()==0){render();Motion.rows(grid);}else starState(star,tool);
            Toast.makeText(this,getString(R.string.exp_front,getString(tool.title)),Toast.LENGTH_SHORT).show();
            return true;
        });
    }
    private LinearLayout workbenchTile(Module tool){
        LinearLayout card=line(this,true);card.setTag("tool.WORKBENCH");
        surface(card,tint(this),19,false);
        card.setPadding(dp(this,14),dp(this,13),dp(this,6),dp(this,13));
        ImageView glyph=ToolArtwork.badge(this,tool,46);
        card.addView(glyph,lp(dp(this,46),dp(this,46)));gap(card,13);
        LinearLayout text=line(this,false);card.addView(text,flex());
        text.addView(label(this,getString(tool.title),17,ink(this),true));gap(text,3);
        text.addView(label(this,getString(tool.note),13,Ui.dark(this)?0xffc9c6ff:0xff4a4984,false));
        pinAction(card,tool);Motion.press(card);card.setOnClickListener(v->{Motion.tap(v);launch(tool,v);});
        card.setOnLongClickListener(v->toolOptions(tool));
        return card;
    }
    private EnumMap<Module,String> searchIndex(){
        if(indexes.size()!=Module.ALL.length)for(Module t:Module.ALL)index(t);
        return indexes;
    }
    private void index(Module tool){
        indexes.put(tool,tool.index(this)+" "+ToolSearch.key(prefs.getString("alias."+tool.name(),"")));
    }
    private LinearLayout listTile(Module tool){
        LinearLayout row=line(this,true);surface(row,paper(this),16,true);pad(row,10,8);
        row.setTag("tool."+tool.name());row.addView(ToolArtwork.badge(this,tool,38),lp(dp(this,38),dp(this,38)));gap(row,12);
        LinearLayout copy=line(this,false);row.addView(copy,flex());
        copy.addView(label(this,getString(tool.title),16,ink(this),true));
        if(!compact||tool.advanced&&!pro)copy.addView(label(this,getString(tool.advanced&&!pro?R.string.start_lock:tool.note),13,Ui.muted(this),false));
        pinAction(row,tool);Motion.press(row);row.setOnClickListener(v->{Motion.tap(v);launch(tool,v);});
        if(tool.advanced&&!pro){
            surface(row.getChildAt(0),edge(this),11,false);((ImageView)row.getChildAt(0)).setColorFilter(Ui.muted(this));((TextView)copy.getChildAt(0)).setTextColor(Ui.muted(this));
        }else row.setOnLongClickListener(v->toolOptions(tool));return row;
    }
    private void arrange(List<Module> current){
        List<Module> order=new ArrayList<>(current);
        ScrollView scroll=new ScrollView(this);LinearLayout body=line(this,false);scroll.addView(body);pad(body,12,6);
        Runnable draw=new Runnable(){
            public void run(){
                body.removeAllViews();
                for(int i=0;i<order.size();i++){
                    final int pos=i;Module tool=order.get(i);
                    LinearLayout row=line(MainActivity.this,true);body.addView(row);
                    row.addView(label(MainActivity.this,(i+1)+"  "+getString(tool.title),15,ink(MainActivity.this),true),flex());
                    for(int delta:new int[]{-1,1}){
                        int dest=pos+delta;
                        Button move=Ui.button(row,delta<0?"↑":"↓",v->{
                            java.util.Collections.swap(order,pos,dest);run();Motion.reveal(body.getChildAt(dest),delta*10,0);
                        });
                        move.setEnabled(dest>=0&&dest<order.size());move.setLayoutParams(lp(dp(MainActivity.this,50),-2));
                        move.setContentDescription(getString(delta<0?R.string.personal_up:R.string.personal_down)+" "+getString(tool.title));
                        secondary(move);
                    }
                }
            }
        };
        draw.run();
        show(new AlertDialog.Builder(this).setTitle(R.string.personal_arrange).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,i)->{
                List<String> keys=new ArrayList<>();for(Module t:order)keys.add(t.name());
                prefs.edit().putString("pinOrder",String.join(",",keys)).apply();render();Motion.rows(grid);
            }));
    }
    private boolean toolOptions(Module tool){
        String key="alias."+tool.name();
        ScrollView scroll=new ScrollView(this);LinearLayout body=line(this,false);scroll.addView(body);pad(body,18,6);
        Ui.text(body,tool.description(this),15);Ui.text(body,getResources().getStringArray(R.array.path_tips)[tool.ordinal()],14);
        EditText alias=new EditText(this);alias.setHint(R.string.personal_alias);alias.setSingleLine(true);
        alias.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        alias.setText(prefs.getString(key,""));body.addView(alias);
        Desk.secondary(Ui.button(body,getString(R.string.personal_save),v->{
            String words=alias.getText().toString().trim();
            if(words.isEmpty())prefs.edit().remove(key).apply();else prefs.edit().putString(key,words).apply();
            index(tool);popup.dismiss();render();Motion.rows(grid);
        }));
        Desk.secondary(Ui.button(body,getString(R.string.studio_pin),v->{
            prefs.edit().putString("pin2",tool.name()).apply();
            if(shortcuts.getVisibility()==View.VISIBLE)HomeStrip.fill(this,shortcuts,prefs,pro,!pro&&!more,this::launch);
            popup.dismiss();Toast.makeText(this,R.string.studio_saved,Toast.LENGTH_SHORT).show();
        }));
        Ui.section(body,getString(R.string.personal_link));
        for(Module other:Module.ALL)if(other!=tool&&group(other)==group(tool))
            Desk.secondary(Ui.button(body,getString(other.title),v->{popup.dismiss();launch(other);}));
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(tool.title(this))
                .setView(scroll).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.desk_open,(d,i)->launch(tool));
        android.content.pm.ShortcutManager manager=getSystemService(android.content.pm.ShortcutManager.class);
        try{
            if(manager!=null&&manager.isRequestPinShortcutSupported()){
                dialog.setNeutralButton(R.string.bench_pin,(d,w)->{
                    try{
                        Intent route=new Intent(this,MainActivity.class).setAction(getPackageName()+".tool."+tool.name());
                        android.content.pm.ShortcutInfo item=new android.content.pm.ShortcutInfo.Builder(this,"tool."+tool.name())
                                .setShortLabel(getString(tool.title)).setIntent(route)
                                .setIcon(ToolArtwork.pinIcon(this,tool)).build();
                        if(!manager.requestPinShortcut(item,null))unavailable();
                    }catch(RuntimeException e){unavailable();}
                });
            }
        }catch(RuntimeException ignored){}
        show(dialog);Motion.rows(body);return true;
    }
    private void shortcut(Intent intent){
        String key=getPackageName()+".tool.";
        String action=intent==null?null:intent.getAction();
        if(action==null||!action.startsWith(key))return;
        Module t=Module.byName(action.substring(key.length()));
        // Route only by known module. Do not forward caller extras, URIs, grants or commands.
        if(t!=null)launch(t,null);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);if(welcome==0)shortcut(intent);
    }
    private LinearLayout tile(Module tool){
        String key=tool.name();
        LinearLayout tile=line(this,false);tile.setTag("tool."+key);surface(tile,paper(this),19,true);
        tile.setPadding(dp(this,14),dp(this,10),dp(this,10),dp(this,15));
        LinearLayout row=line(this,true);tile.addView(row,lp(-1,-2));
        ImageView img=ToolArtwork.badge(this,tool,42);
        row.addView(img,lp(dp(this,42),dp(this,42)));
        row.addView(new android.widget.Space(this),flex());
        pinAction(row,tool);
        gap(tile,7);
        String title=getString(tool.title);
        TextView label=label(this,title,16,ink(this),true);label.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(label,lp(-1,-2));gap(tile,5);
        TextView note=label(this,tool.advanced&&!pro?getString(R.string.start_lock):getString(tool.note),12,Ui.muted(this),false);
        if(!compact||tool.advanced&&!pro)tile.addView(note);
        Motion.press(tile);tile.setOnClickListener(v->{Motion.tap(v);launch(tool,v);});
        if(tool.advanced&&!pro){surface(img,edge(this),12,false);img.setColorFilter(Ui.muted(this));label.setTextColor(Ui.muted(this));}
        else tile.setOnLongClickListener(v->toolOptions(tool));
        return tile;
    }
    private void starState(ImageView star,Module t){
        boolean saved=stars.contains(t.name());
        if(star.isLaidOut()&&star.isSelected()!=saved)Motion.pop(star);
        star.setImageResource(saved?R.drawable.desk_saved:R.drawable.desk_star);
        star.setColorFilter(saved?0xffea9c08:Ui.dark(this)?0xff92a0bb:0xff98a8c0);
        star.setSelected(saved);star.setContentDescription(getString(saved?R.string.desk_unpin:R.string.desk_pin)+" · "+getString(t.title));
    }
    private void launch(Module t){
        launch(t,t==null?null:grid.findViewWithTag("tool."+t.name()));
    }
    private void launch(Module t,View from){
        if(launching||t==null)return;
        // A normal card tap has no input session to dismiss.
        if(query.hasFocus())endInput();
        if(!pro&&t.advanced){
            show(new AlertDialog.Builder(this).setTitle(t.title(this)).setMessage(t.description(this)+"\n\n"+getString(R.string.start_reason)+"\n\n"+getString(t==Module.ADB_HOST?R.string.start_adb:R.string.start_why))
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.main_switch_pro,(d,w)->{setPro(true);launch(t);}));
            return;
        }
        try{
            launching=true;
            Origin.open(this,from,new Intent(this,t.screen()).putExtra("module",t.name()));
            if(prefs.getBoolean("remember",true))prefs.edit().putString("recent",
                    ToolSearch.promote(prefs.getString("recent",""),t.name(),8)).apply();
        }catch(RuntimeException ignored){launching=false;unavailable();}
    }
    private void unavailable(){Toast.makeText(this,R.string.desk_unavailable,Toast.LENGTH_SHORT).show();}
    @Override protected void onResume(){
        super.onResume();resumed=true;launching=false;if(pro)Shell.listen(shellChanged);refresh();
        if(shortcuts.getVisibility()==View.VISIBLE)HomeStrip.fill(this,shortcuts,prefs,pro,!pro&&!more,this::launch);
        tasks.resume();
        if(device!=null&&device.getVisibility()==View.VISIBLE)device.start();
        download.removeCallbacks(transferTick);transferTick.run();
    }
    @Override protected void onPause(){
        resumed=false;if(pro)Shell.unlisten(shellChanged);if(device!=null)device.stop();download.removeCallbacks(transferTick);super.onPause();
    }
    @Override protected void onDestroy(){if(tasks!=null)tasks.close();if(popup!=null)popup.dismiss();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putString("query",query.getText().toString());out.putInt("tab",tab);
        out.putBoolean("more",more);out.putInt("welcome",welcome);out.putBoolean("expanded",expanded);out.putBundle("viewport",position());
        out.putInt("queryStart",query.getSelectionStart());out.putInt("queryEnd",query.getSelectionEnd());
        if(beforeSearch!=null)out.putBundle("beforeSearch",beforeSearch);
        if(tab==2&&recentSnapshot!=null)out.putString("recentSnapshot",recentSnapshot);
        out.putInt("category",category);
    }
    @Override public void onBackPressed(){
        if(query.length()>0){query.setText("");endInput();}
        else if(beforeSearch!=null){endInput();restorePosition(beforeSearch);beforeSearch=null;}
        else if(tab!=0){int old=tab;tab=0;render();Motion.page(grid,-old);}
        else if(category!=0){int old=category;category=0;categories.scrollTo(0,0);render();Motion.page(grid,-old);}
        else if(!pro&&more)catalogue(false);
        else super.onBackPressed();
    }
}
