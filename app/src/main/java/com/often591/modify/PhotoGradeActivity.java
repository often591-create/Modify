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
    private int selected;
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
        status = Ui.text(box, getString(R.string.photo_initial), 14);
        save = Ui.button(box, getString(R.string.photo_save), v -> save());
        updateButtons();
    }
    private void updateButtons() {
        choose.setEnabled(!busy);
        presets.setEnabled(!busy);
        save.setEnabled(!busy && edited != null);
    }
    private void setBusy(boolean value) { busy=value; updateButtons(); }
    private boolean alive() { return !isDestroyed() && !isFinishing(); }
    private void pick() {
        if (busy) return;
        selected=presets.getSelectedItemPosition();
        if (selected<0 || selected>=presetLabels.length) return;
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
            final int chosen=selected;
            status.setText(R.string.photo_working);
            worker.execute(() -> {
                Bitmap output=null;
                try (InputStream input=getContentResolver().openInputStream(uri)) {
                    output=PhotoGrade.edit(PhotoGrade.read(input),PhotoGrade.Preset.values()[chosen]);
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
                        status.setText(getString(R.string.photo_ready,getString(presetLabels[chosen]),done.getWidth(),done.getHeight()));
                    }
                    setBusy(false);
                });
            });
        } else {
            if (!busy || edited==null || uri.equals(source)) {
                setBusy(false); status.setText(R.string.photo_save_failed); return;
            }
            final Bitmap image=edited;
            status.setText(R.string.photo_working);
            worker.execute(() -> {
                boolean ok=false;
                try {
                    PhotoGrade.checkInterrupted();
                    try (OutputStream output=getContentResolver().openOutputStream(uri,"wt")) {
                        if (output==null || !image.compress(Bitmap.CompressFormat.PNG,100,output))
                            throw new java.io.IOException("PNG write failed");
                        output.flush();
                    }
                    PhotoGrade.checkInterrupted();
                    ok=true;
                } catch (Exception | OutOfMemoryError failure) { /* no sensitive path in UI */ }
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
