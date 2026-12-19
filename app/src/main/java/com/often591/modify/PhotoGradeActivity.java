package com.often591.modify;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

/** User-selected document in, new PNG out; no storage or network permission. */
public final class PhotoGradeActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int PICK = 71, SAVE = 72;
    private int pendingPicker;
    private PhotoDocumentJob job;
    private LinearLayout extra;
    private Button advanced;
    private final int[] presetLabels = {R.string.photo_original, R.string.photo_warm, R.string.photo_cool,
            R.string.photo_vivid, R.string.photo_mono};
    private Spinner presets;
    private Button choose, save, nextTool;
    private Uri savedFile;
    private String savedValues;
    private static final class Draft {
        Bitmap image;
        Uri uri;
        java.util.ArrayList<String> history;
        int index,picker,divider;
        Uri output;
        String saved,current;
        boolean compare,wipe,advanced;
        PhotoDocumentJob job;
    }
    @Override public Object onRetainNonConfigurationInstance(){
        Draft d=new Draft();
        d.image=edited;d.uri=source;d.history=new java.util.ArrayList<>(edits);d.index=position;
        d.current=values();d.picker=pendingPicker;d.job=job;
        d.output=savedFile;d.saved=savedValues;
        d.compare=compare.isChecked();d.wipe=wipe.isChecked();d.divider=divider.getProgress();
        d.advanced=extra.getVisibility()==android.view.View.VISIBLE;
        if(job!=null)job.detach(this,true);
        return d;
    }
    private TextView status;
    private ImageView preview,original;
    private android.app.Dialog focus;
    private Button enlarge;
    private Button tones;
    private Button variations;
    private android.widget.FrameLayout stage;
    private android.widget.CheckBox wipe;
    private android.widget.SeekBar divider,saturation,warmth,tint;
    private String colors(int s,int w,int t){return getString(R.string.grade_extra,s,w-100,t-100);}
    private String colors(String[] v){
        return v.length<7?"":colors(Integer.parseInt(v[4]),Integer.parseInt(v[5]),Integer.parseInt(v[6]));
    }
    private Bitmap edited;
    private Uri source;
    private android.widget.SeekBar strength,light,contrast;
    private android.widget.CheckBox compare;
    private TextView settings;
    private boolean busy;
    private final java.util.ArrayList<String> edits=new java.util.ArrayList<>();
    private int position=-1;
    private Button undo,redo;
    private boolean restoring;
    private String values(){
        return Math.max(0,presets.getSelectedItemPosition())+","+strength.getProgress()+","+light.getProgress()+","+contrast.getProgress()
            +","+saturation.getProgress()+","+warmth.getProgress()+","+tint.getProgress();
    }
    private void remember(){
        if(restoring||undo==null)return;
        String value=values();
        if(position<0||!value.equals(edits.get(position))){
            while(edits.size()>position+1)edits.remove(edits.size()-1);
            edits.add(value);if(edits.size()>40)edits.remove(0);position=edits.size()-1;
        }
        updateButtons();
    }
    private void restoreEdit(String state){
        restoring=true;
        String[] v=state.split(",");
        presets.setSelection(Integer.parseInt(v[0]));strength.setProgress(Integer.parseInt(v[1]));
        light.setProgress(Integer.parseInt(v[2]));contrast.setProgress(Integer.parseInt(v[3]));
        saturation.setProgress(v.length>=7?Integer.parseInt(v[4]):100);
        warmth.setProgress(v.length>=7?Integer.parseInt(v[5]):100);
        tint.setProgress(v.length>=7?Integer.parseInt(v[6]):100);
        compare.setChecked(false);restoring=false;refresh();Motion.reveal(stage,4,0);
    }
    private void variations(){
        if(busy||edited==null)return;
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout panel=Desk.line(this,false);Desk.pad(panel,12,8);scroll.addView(panel);
        Ui.text(panel,getString(R.string.look_hint),14);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.look_grid)
            .setView(scroll).setNegativeButton(android.R.string.cancel,null).create();
        java.util.Map<String,String> options=new java.util.LinkedHashMap<>();
        options.put(getString(R.string.look_base),"0,100,80,60,100,100,100");
        String sliders=values().substring(1);
        for(int i=0;i<presetLabels.length;i++)options.put(getString(presetLabels[i]),i+sliders);
        android.content.SharedPreferences prefs=getSharedPreferences("photo_recipes",0);
        for(int i=1;i<=4;i++){
            String stored=prefs.getString("slot"+i,null);
            if(stored!=null)options.put(getString(R.string.view_slot,i),stored);
        }
        LinearLayout row=null;int index=0;
        for(java.util.Map.Entry<String,String> option:options.entrySet()){
            if(index++%2==0){row=Desk.line(this,true);panel.addView(row);Desk.gap(panel,8);}
            else Desk.gap(row,8);
            LinearLayout cell=Desk.line(this,false);row.addView(cell,Desk.flex());
            ImageView tile=new ImageView(this);tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
            tile.setImageBitmap(edited);tile.setContentDescription(option.getKey());
            String state=option.getValue();String[] v=state.split(",");
            tile.setColorFilter(PhotoGrade.filter(PhotoGrade.Preset.values()[Integer.parseInt(v[0])],
                Integer.parseInt(v[1]),Integer.parseInt(v[2])-80,Integer.parseInt(v[3])+40,
                v.length>=7?Integer.parseInt(v[4]):100,v.length>=7?Integer.parseInt(v[5])-100:0,v.length>=7?Integer.parseInt(v[6])-100:0));
            cell.addView(tile,Desk.lp(-1,Ui.dp(this,126)));
            Ui.text(cell,option.getKey(),14);
            Motion.press(cell);
            cell.setOnClickListener(t->{dialog.dismiss();restoreEdit(state);remember();});
        }
        dialog.show();Motion.rows(panel);
    }
    private void recipes(){
        if(busy)return;
        android.content.SharedPreferences p=getSharedPreferences("photo_recipes",0);
        LinearLayout panel=Desk.line(this,false);Desk.pad(panel,18,6);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(panel);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(R.string.edit_presets)
                .setView(scroll).setNegativeButton(android.R.string.cancel,null).create();
        Ui.text(panel,getString(R.string.edit_stored),14);
        for(int i=1;i<=4;i++){
            String key="slot"+i,state=p.getString(key,null);
            String name=getString(R.string.edit_empty);
            if(state!=null){
                String[] v=state.split(",");
                name=getString(presetLabels[Integer.parseInt(v[0])])+" · "+getString(R.string.grade_settings,
                        Integer.parseInt(v[1]),Integer.parseInt(v[2])-80,Integer.parseInt(v[3])+40)+"\n"+colors(v);
            }
            Ui.text(panel,i+"  "+name,14);
            LinearLayout row=Desk.line(this,true);panel.addView(row);
            Button use=Ui.button(row,getString(R.string.view_slot,i),v->{restoreEdit(state);remember();dialog.dismiss();});
            use.setEnabled(state!=null);use.setLayoutParams(Desk.flex());Desk.gap(row,8);
            Button store=Ui.button(row,getString(R.string.view_save),v->{
                p.edit().putString(key,values()).apply();dialog.dismiss();recipes();
            });
            store.setLayoutParams(Desk.flex());Desk.secondary(store);
        }
        dialog.show();
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        setTitle(R.string.photo_title);
        LinearLayout box = Ui.page(this);
        ToolFinder.bar(this,box,R.string.photo_title);
        Ui.text(box, getString(R.string.photo_info), 14);
        presets = new Spinner(this);
        String[] labels = new String[presetLabels.length];
        for (int i=0;i<labels.length;i++) labels[i]=getString(presetLabels[i]);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        presets.setAdapter(adapter);
        box.addView(presets);
        choose = Ui.button(box, getString(R.string.photo_pick), v -> pick());
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription(getString(R.string.photo_preview));
        original=new ImageView(this);original.setScaleType(ImageView.ScaleType.FIT_CENTER);
        original.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        stage=new android.widget.FrameLayout(this){
            final android.graphics.Paint line=new android.graphics.Paint();
            @Override protected void dispatchDraw(android.graphics.Canvas canvas){
                super.dispatchDraw(canvas);
                if(original.getVisibility()==VISIBLE){
                    android.graphics.Rect r=original.getClipBounds();
                    if(r!=null){
                        line.setColor(android.graphics.Color.BLACK);line.setStrokeWidth(Ui.dp(getContext(),3));
                        canvas.drawLine(r.right,0,r.right,getHeight(),line);
                        line.setColor(android.graphics.Color.WHITE);line.setStrokeWidth(Ui.dp(getContext(),1));
                        canvas.drawLine(r.right,0,r.right,getHeight(),line);
                    }
                }
            }
        };
        stage.addView(preview);stage.addView(original);
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->split());
        box.addView(stage,new LinearLayout.LayoutParams(-1,Ui.dp(this,280)));
        enlarge=Ui.button(box,getString(R.string.focus_open),v->{
            if(!busy&&edited!=null&&(focus==null||!focus.isShowing())){
                focus=PhotoFocus.show(this,edited,filter());
                focus.setOnDismissListener(d->{if(focus==d)focus=null;});
            }
        });
        Desk.secondary(enlarge);stage.setOnClickListener(v->enlarge.performClick());
        tones=Ui.button(box,getString(R.string.tone_title),v->{
            if(!busy&&edited!=null)ToneReview.show(this,edited,filter());
        });
        Desk.secondary(tones);tones.setTag("photo.histogram");
        variations=Ui.button(box,getString(R.string.look_grid),v->variations());
        Desk.secondary(variations);variations.setTag("photo.variations");
        stage.setContentDescription(getString(R.string.focus_open));
        wipe=new android.widget.CheckBox(this);wipe.setText(R.string.grade_wipe);box.addView(wipe);
        divider=new android.widget.SeekBar(this);divider.setMax(100);divider.setProgress(50);
        divider.setContentDescription(getString(R.string.grade_balance));box.addView(divider);
        divider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar b,int n,boolean user){split();}
            public void onStartTrackingTouch(android.widget.SeekBar b){}
            public void onStopTrackingTouch(android.widget.SeekBar b){}
        });
        wipe.setOnCheckedChangeListener((v,on)->split());
        settings=Ui.text(box,"",14);
        strength=slider(box,100,100,R.string.grade_strength);
        light=slider(box,160,80,R.string.grade_light);
        contrast=slider(box,120,60,R.string.grade_contrast);
        extra=Desk.line(this,false);
        advanced=Ui.button(box,getString(R.string.grade_more)+"  ▾",v->{
            boolean expand=extra.getVisibility()!=android.view.View.VISIBLE;
            extra.setVisibility(expand?android.view.View.VISIBLE:android.view.View.GONE);
            ((Button)v).setText(getString(R.string.grade_more)+(expand?"  ▴":"  ▾"));
            if(expand)Motion.rows(extra);
        });
        Desk.secondary(advanced);box.addView(extra);extra.setVisibility(android.view.View.GONE);
        saturation=slider(extra,200,100,R.string.grade_sat);
        warmth=slider(extra,200,100,R.string.grade_temp);
        tint=slider(extra,200,100,R.string.grade_tint);
        compare=new android.widget.CheckBox(this);
        compare.setText(R.string.grade_compare);box.addView(compare);
        compare.setOnCheckedChangeListener((v,on)->refresh());
        LinearLayout tools=Desk.line(this,true);box.addView(tools);
        undo=Ui.button(tools,getString(R.string.edit_undo),v->restoreEdit(edits.get(--position)));
        undo.setLayoutParams(Desk.flex());Desk.gap(tools,8);
        redo=Ui.button(tools,getString(R.string.edit_redo),v->restoreEdit(edits.get(++position)));
        redo.setLayoutParams(Desk.flex());
        Desk.secondary(Ui.button(box,getString(R.string.edit_presets),v->recipes()));
        Desk.secondary(Ui.button(box,getString(R.string.grade_reset),v->{
            if(busy)return;
            presets.setSelection(0);strength.setProgress(100);light.setProgress(80);contrast.setProgress(60);
            saturation.setProgress(100);warmth.setProgress(100);tint.setProgress(100);
            compare.setChecked(false);refresh();remember();
        }));
        presets.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> a){}
            public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int i,long id){refresh();remember();}
        });
        status = Ui.text(box, getString(R.string.photo_initial), 14);
        save = Ui.button(box, getString(R.string.photo_save), v -> save());
        nextTool=Ui.button(box,getString(R.string.handoff_output),v->{
            if(!busy&&values().equals(savedValues))DocumentNext.show(this,savedFile,true,false);
        });
        nextTool.setVisibility(android.view.View.GONE);
        Object prior=getLastNonConfigurationInstance();
        if(prior instanceof Draft){
            Draft d=(Draft)prior;
            edited=d.image;source=d.uri;edits.clear();edits.addAll(d.history);position=d.index;
            preview.setImageBitmap(edited);original.setImageBitmap(edited);
            savedFile=d.output;savedValues=d.saved;pendingPicker=d.picker;job=d.job;
            busy=pendingPicker!=0||job!=null;
            restoreEdit(d.current);
            compare.setChecked(d.compare);wipe.setChecked(d.wipe);divider.setProgress(d.divider);
            if(d.advanced)advanced.performClick();
        }else if(state==null&&getIntent().getData()!=null){
            pendingPicker=PICK;
            setBusy(true);acceptDocument(PICK,RESULT_OK,getIntent());
        }
        refresh();remember();
        if(job!=null){status.setText(R.string.photo_working);job.attach(this);}
    }
    private android.widget.SeekBar slider(LinearLayout box,int max,int value,int title){
        Ui.text(box,getString(title),13);
        android.widget.SeekBar bar=new android.widget.SeekBar(this);
        bar.setContentDescription(getString(title));bar.setMax(max);bar.setProgress(value);
        box.addView(bar,new LinearLayout.LayoutParams(-1,Ui.dp(this,44)));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar b,int n,boolean fromUser){refresh();}
            public void onStartTrackingTouch(android.widget.SeekBar b){}
            public void onStopTrackingTouch(android.widget.SeekBar b){remember();}
        });
        return bar;
    }
    private void split(){
        boolean on=edited!=null&&wipe.isChecked()&&!compare.isChecked();
        divider.setVisibility(on?android.view.View.VISIBLE:android.view.View.GONE);
        original.setVisibility(on?android.view.View.VISIBLE:android.view.View.GONE);
        if(on){
            int w=stage.getWidth(),h=stage.getHeight();
            int span=Math.min(w,Math.round(h*(float)edited.getWidth()/edited.getHeight()));
            int x=(w-span)/2+span*divider.getProgress()/100;
            original.setClipBounds(new android.graphics.Rect(0,0,x,h));
            preview.setClipBounds(new android.graphics.Rect(x,0,w,h));
        }else preview.setClipBounds(null);
        stage.invalidate();
    }
    private android.graphics.ColorMatrixColorFilter filter(){
        return PhotoGrade.filter(PhotoGrade.Preset.values()[Math.max(0,presets.getSelectedItemPosition())],
                strength.getProgress(),light.getProgress()-80,contrast.getProgress()+40,
                saturation.getProgress(),warmth.getProgress()-100,tint.getProgress()-100);
    }
    private void refresh(){
        if(save==null||restoring)return;
        settings.setText(getString(R.string.grade_settings,strength.getProgress(),light.getProgress()-80,contrast.getProgress()+40)
            +"\n"+colors(saturation.getProgress(),warmth.getProgress(),tint.getProgress()));
        if(edited==null||compare.isChecked())preview.clearColorFilter();else preview.setColorFilter(filter());
        if(edited!=null&&!busy)status.setText(getString(R.string.photo_ready,getString(presetLabels[compare.isChecked()?0:
                Math.max(0,presets.getSelectedItemPosition())]),edited.getWidth(),edited.getHeight()));
        updateButtons();
    }
    private void updateButtons() {
        undo.setEnabled(!busy&&position>0);redo.setEnabled(!busy&&position+1<edits.size());
        choose.setEnabled(!busy);
        presets.setEnabled(!busy);
        compare.setEnabled(!busy && edited!=null);
        strength.setEnabled(!busy&&!compare.isChecked());light.setEnabled(strength.isEnabled());
        contrast.setEnabled(strength.isEnabled());presets.setEnabled(strength.isEnabled());
        saturation.setEnabled(strength.isEnabled());warmth.setEnabled(strength.isEnabled());tint.setEnabled(strength.isEnabled());
        wipe.setEnabled(edited!=null&&strength.isEnabled());divider.setEnabled(wipe.isEnabled());split();
        enlarge.setEnabled(!busy&&edited!=null);stage.setEnabled(enlarge.isEnabled());
        tones.setEnabled(enlarge.isEnabled());
        variations.setEnabled(enlarge.isEnabled());
        save.setEnabled(!busy && edited != null&&!compare.isChecked());
        if(nextTool!=null)nextTool.setVisibility(!busy&&!compare.isChecked()&&savedFile!=null&&values().equals(savedValues)
            ?android.view.View.VISIBLE:android.view.View.GONE);
    }
    private void setBusy(boolean value) { busy=value; updateButtons(); }
    private boolean alive() { return !isDestroyed() && !isFinishing(); }
    private void pick() {
        if (busy) return;
        pendingPicker=PICK;
        setBusy(true);
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/jpeg","image/png"}), PICK);
        } catch (RuntimeException e) { pendingPicker=0;setBusy(false); status.setText(R.string.photo_failed); }
    }
    private void save() {
        if (busy || edited==null || compare.isChecked()) return;
        pendingPicker=SAVE;
        setBusy(true);
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/png").putExtra(Intent.EXTRA_TITLE,"Modify-graded.png"), SAVE);
        } catch (RuntimeException e) { pendingPicker=0;setBusy(false); status.setText(R.string.photo_failed); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        acceptDocument(request,result,data);
    }
    private void acceptDocument(int request,int result,Intent data){
        if(!alive()||!busy||job!=null||pendingPicker!=request||(request!=PICK&&request!=SAVE))return;
        pendingPicker=0;
        Uri uri=data==null?null:data.getData();
        if(result!=RESULT_OK||uri==null||!"content".equals(uri.getScheme())){
            setBusy(false);
            if(result==RESULT_OK)status.setText(request==SAVE?R.string.photo_save_failed:R.string.photo_failed);
            return;
        }
        if(request==PICK){
            job=new PhotoDocumentJob(this,uri,null,null,null);
        }else{
            if(edited==null||source==null||compare.isChecked()||ConvertActivity.sameDocument(uri,source)){
                setBusy(false);status.setText(R.string.photo_save_failed);return;
            }
            // Writing over an earlier export could truncate it even when the new write fails.
            if(savedFile!=null&&ConvertActivity.sameDocument(uri,savedFile)){
                savedFile=null;savedValues=null;
            }
            job=new PhotoDocumentJob(this,uri,edited,filter(),values());
        }
        status.setText(R.string.photo_working);
        job.start();
    }
    void documentReady(PhotoDocumentJob completed){
        if(job!=completed||!alive())return;
        job=null;
        setBusy(false);
        if(completed.settings==null){
            if(!completed.success){status.setText(R.string.photo_failed);return;}
            savedFile=null;savedValues=null;
            edited=completed.decoded;source=completed.uri;
            preview.setImageBitmap(edited);original.setImageBitmap(edited);
            compare.setChecked(false);refresh();Motion.reveal(stage,8,0);
        }else{
            if(completed.success){savedFile=completed.uri;savedValues=completed.settings;}
            updateButtons();
            status.setText(completed.success?R.string.photo_saved:R.string.photo_save_failed);
        }
    }
    @Override protected void onDestroy() {
        if(focus!=null)focus.dismiss();
        if(job!=null)job.detach(this,false);
        if (preview!=null) preview.setImageDrawable(null);
        if (original!=null) original.setImageDrawable(null);
        edited=null; source=null;
        super.onDestroy();
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(edited==null||busy||edited.isRecycled()||edited.getConfig()==Bitmap.Config.HARDWARE)return;
        int white=0,black=0,count=0;
        ToneReview.Sample sample=ToneReview.sample(edited,compare.isChecked()?null:filter());
        float[] hsv=new float[3];double sum=0;
        for(int pixel:sample.colors){
            if(android.graphics.Color.alpha(pixel)==0)continue;
            int rgb=pixel&0xffffff;if(rgb==0xffffff)white++;if(rgb==0)black++;
            android.graphics.Color.colorToHSV(pixel,hsv);sum+=hsv[1];count++;
        }
        p.add(R.string.field_pixels,count);
        if(count>0){
            p.add(R.string.field_highlight,100d*white/count,"%");p.add(R.string.field_shadow,100d*black/count,"%");
            p.add(R.string.field_saturation,100d*sum/count,"%");
        }
    }
}
