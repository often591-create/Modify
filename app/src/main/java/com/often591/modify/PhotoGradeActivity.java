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
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** User-selected document in, new PNG out; no storage or network permission. */
public final class PhotoGradeActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int PICK = 71, SAVE = 72;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final int[] presetLabels = {R.string.photo_original, R.string.photo_warm, R.string.photo_cool,
            R.string.photo_vivid, R.string.photo_mono};
    private Spinner presets;
    private Button choose, save;
    private TextView status;
    private ImageView preview;
    private Bitmap edited;
    private Uri source;
    private android.widget.SeekBar strength,light,contrast;
    private android.widget.CheckBox compare;
    private TextView settings;
    private boolean busy;
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.photo_title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, getString(R.string.photo_title), 24);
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
        box.addView(preview, new LinearLayout.LayoutParams(-1, Ui.dp(this, 280)));
        settings=Ui.text(box,"",14);
        strength=slider(box,100,100,R.string.grade_strength);
        light=slider(box,160,80,R.string.grade_light);
        contrast=slider(box,120,60,R.string.grade_contrast);
        compare=new android.widget.CheckBox(this);
        compare.setText(R.string.grade_compare);box.addView(compare);
        compare.setOnCheckedChangeListener((v,on)->refresh());
        Desk.secondary(Ui.button(box,getString(R.string.grade_reset),v->{
            if(busy)return;
            presets.setSelection(0);strength.setProgress(100);light.setProgress(80);contrast.setProgress(60);
            compare.setChecked(false);refresh();
        }));
        presets.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> a){}
            public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int i,long id){refresh();}
        });
        status = Ui.text(box, getString(R.string.photo_initial), 14);
        save = Ui.button(box, getString(R.string.photo_save), v -> save());
        refresh();
    }
    private android.widget.SeekBar slider(LinearLayout box,int max,int value,int title){
        Ui.text(box,getString(title),13);
        android.widget.SeekBar bar=new android.widget.SeekBar(this);
        bar.setContentDescription(getString(title));bar.setMax(max);bar.setProgress(value);
        box.addView(bar,new LinearLayout.LayoutParams(-1,Ui.dp(this,44)));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar b,int n,boolean fromUser){refresh();}
            public void onStartTrackingTouch(android.widget.SeekBar b){}
            public void onStopTrackingTouch(android.widget.SeekBar b){}
        });
        return bar;
    }
    private android.graphics.ColorMatrixColorFilter filter(){
        return PhotoGrade.filter(PhotoGrade.Preset.values()[Math.max(0,presets.getSelectedItemPosition())],
                strength.getProgress(),light.getProgress()-80,contrast.getProgress()+40);
    }
    private void refresh(){
        if(save==null)return;
        settings.setText(getString(R.string.grade_settings,strength.getProgress(),light.getProgress()-80,contrast.getProgress()+40));
        if(compare.isChecked())preview.clearColorFilter();else preview.setColorFilter(filter());
        if(edited!=null)status.setText(getString(R.string.photo_ready,getString(presetLabels[compare.isChecked()?0:
                Math.max(0,presets.getSelectedItemPosition())]),edited.getWidth(),edited.getHeight()));
        updateButtons();
    }
    private void updateButtons() {
        choose.setEnabled(!busy);
        presets.setEnabled(!busy);
        compare.setEnabled(!busy && edited!=null);
        strength.setEnabled(!busy&&!compare.isChecked());light.setEnabled(strength.isEnabled());
        contrast.setEnabled(strength.isEnabled());presets.setEnabled(strength.isEnabled());
        save.setEnabled(!busy && edited != null&&!compare.isChecked());
    }
    private void setBusy(boolean value) { busy=value; updateButtons(); }
    private boolean alive() { return !isDestroyed() && !isFinishing(); }
    private void pick() {
        if (busy) return;
        setBusy(true);
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/jpeg","image/png"}), PICK);
        } catch (RuntimeException e) { setBusy(false); status.setText(R.string.photo_failed); }
    }
    private void save() {
        if (busy || edited==null) return;
        setBusy(true);
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/png").putExtra(Intent.EXTRA_TITLE,"Modify-graded.png"), SAVE);
        } catch (RuntimeException e) { setBusy(false); status.setText(R.string.photo_failed); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=PICK && request!=SAVE) return;
        if (!alive()) return;
        Uri uri=data==null?null:data.getData();
        if (result!=RESULT_OK || uri==null || !"content".equals(uri.getScheme())) {
            setBusy(false);
            if (result==RESULT_OK) status.setText(R.string.photo_failed);
            return;
        }
        if (request==PICK) {
            // A restored activity has no in-flight selection; require a fresh explicit pick.
            if (!busy) { status.setText(R.string.photo_initial); return; }
            edited=null; source=null; preview.setImageDrawable(null); setBusy(true);
            compare.setChecked(false);
            status.setText(R.string.photo_working);
            worker.execute(() -> {
                Bitmap output=null;
                try (InputStream input=getContentResolver().openInputStream(uri)) {
                    output=PhotoGrade.edit(PhotoGrade.read(input),PhotoGrade.Preset.values()[0]);
                } catch (Exception | OutOfMemoryError failure) {
                    if (output!=null) output.recycle();
                    output=null;
                }
                final Bitmap done=output;
                runOnUiThread(() -> {
                    if (!alive()) { if (done!=null) done.recycle(); return; }
                    edited=done;
                    if (done==null) status.setText(R.string.photo_failed);
                    else {
                        source=uri; preview.setImageBitmap(done);
                        refresh();
                    }
                    setBusy(false);
                });
            });
        } else {
            if (!busy || edited==null || uri.equals(source)) {
                setBusy(false); status.setText(R.string.photo_save_failed); return;
            }
            final Bitmap image=edited;
            final android.graphics.ColorMatrixColorFilter effect=filter();
            status.setText(R.string.photo_working);
            worker.execute(() -> {
                boolean ok=false;
                Bitmap rendered=null;
                try {
                    PhotoGrade.checkInterrupted();
                    rendered=Bitmap.createBitmap(image.getWidth(),image.getHeight(),Bitmap.Config.ARGB_8888);
                    android.graphics.Paint paint=new android.graphics.Paint();
                    paint.setColorFilter(effect);
                    new android.graphics.Canvas(rendered).drawBitmap(image,0f,0f,paint);
                    try (OutputStream output=getContentResolver().openOutputStream(uri,"wt")) {
                        if (output==null || !rendered.compress(Bitmap.CompressFormat.PNG,100,output))
                            throw new java.io.IOException("PNG write failed");
                        output.flush();
                    }
                    PhotoGrade.checkInterrupted();
                    ok=true;
                } catch (Exception | OutOfMemoryError failure) { /* no sensitive path in UI */ }
                finally{if(rendered!=null)rendered.recycle();}
                final boolean success=ok;
                runOnUiThread(() -> {
                    if (alive()) { status.setText(success?R.string.photo_saved:R.string.photo_save_failed); setBusy(false); }
                });
            });
        }
    }
    @Override protected void onDestroy() {
        worker.shutdownNow();
        if (preview!=null) preview.setImageDrawable(null);
        edited=null; source=null;
        super.onDestroy();
    }
}
