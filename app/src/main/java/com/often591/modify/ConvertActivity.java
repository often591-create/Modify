package com.often591.modify;

import android.graphics.BitmapFactory;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.media.MediaExtractor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** One-page offline converter: choose, pick a target, and watch a cancellable progress bar. */
public final class ConvertActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int PICK=71,SAVE=72,TREE=73;
    private final ArrayList<Uri> sources=new ArrayList<>();
    private LinearLayout choices;
    private TextView detected;
    private volatile int generation;
    private final ArrayList<ConvertPolicy.Mode> offered=new ArrayList<>();
    private ConvertPolicy.Mode selected;
    private Button openPlace;
    private Uri resultUri;private boolean resultIsFolder;
    private volatile Uri createdOutput;
    private volatile boolean deleteOnCancel;
    private TextView state,summary;
    private ProgressBar bar;
    private Button choose,convert,cancel;
    private volatile AtomicBoolean job;
    private ConvertPolicy.Mode pending;
    private boolean busy;
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);setTitle(getString(R.string.cv_title));
        LinearLayout page=Ui.page(this);
        Ui.text(page,getString(R.string.cv_head),23);
        Ui.text(page,getString(R.string.cv_intro),14);
        Ui.text(page,getString(R.string.cv_limits),13);
        choose=Ui.button(page,getString(R.string.cv_choose),v -> pick());
        summary=Ui.text(page,getString(R.string.cv_none),14);
        detected=Ui.text(page,"",14);detected.setTextIsSelectable(true);
        choices=new LinearLayout(this);choices.setOrientation(LinearLayout.VERTICAL);page.addView(choices);
        convert=Ui.button(page,getString(R.string.cv_convert),v -> save());
        cancel=Ui.button(page,getString(R.string.cv_cancel),v->askCancel());
        openPlace=Ui.button(page,getString(R.string.cv_open_place),v->openSavedPlace());
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);page.addView(bar);
        state=Ui.text(page,getString(R.string.cv_waiting),14);state.setTextIsSelectable(true);
        Ui.text(page,getString(R.string.cv_note),13);
        if(saved!=null){
            ArrayList<String> uris=saved.getStringArrayList("uris");
            if(uris!=null)for(String uri:uris)sources.add(Uri.parse(uri));
            String chosen=saved.getString("pending");
            if(chosen!=null)for(ConvertPolicy.Mode mode:ConvertPolicy.Mode.values())if(mode.name().equals(chosen))pending=mode;
        }
        if(saved==null)receiveSafely(getIntent());
        else if(!sources.isEmpty())analyze();
        refresh();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);receiveSafely(intent);
    }
    private void receiveSafely(Intent intent){
        try{receive(intent);}catch(RuntimeException e){state.setText(getString(R.string.cv_share_bad));}
    }
    private void receive(Intent intent){
        if(intent==null||busy)return;
        ArrayList<Uri> found=new ArrayList<>();
        if(intent.getData()!=null)found.add(intent.getData());
        if(Intent.ACTION_SEND.equals(intent.getAction())){
            Uri value=intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if(value!=null&&!found.contains(value))found.add(value);
        }
        if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
            ArrayList<Uri> values=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if(values!=null)for(Uri uri:values)if(uri!=null&&!found.contains(uri))found.add(uri);
        }
        ClipData clip=intent.getClipData();
        if(clip!=null)for(int i=0;i<clip.getItemCount()&&found.size()<=ConvertPolicy.MAX_IMAGES;i++){
            Uri uri=clip.getItemAt(i).getUri();
            if(uri!=null&&!found.contains(uri))found.add(uri);
        }
        if(found.isEmpty())return;
        for(Uri uri:found)if(!"content".equals(uri.getScheme())){
            state.setText(getString(R.string.cv_only_granted));return;
        }
        if(found.size()>ConvertPolicy.MAX_IMAGES){state.setText(getString(R.string.cv_max32));return;}
        sources.clear();sources.addAll(found);
        state.setText(getString(R.string.cv_received));
        analyze();
        refresh();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        ArrayList<String> values=new ArrayList<>();for(Uri uri:sources)values.add(uri.toString());
        state.putStringArrayList("uris",values);
        if(pending!=null)state.putString("pending",pending.name());
        super.onSaveInstanceState(state);
    }
    private void pick(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(intent,PICK);}catch(RuntimeException e){state.setText(getString(R.string.cv_picker_fail,e.getMessage()));}
    }
    private void save(){
        try{
            if(selected==null||!offered.contains(selected))throw new IllegalArgumentException(getString(R.string.cv_pick_format));
            pending=selected;ConvertPolicy.validate(pending,sources.size());
        }catch(IllegalArgumentException e){state.setText(e.getMessage());return;}
        if(pending.folder()){
            Intent tree=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            state.setText(getString(R.string.cv_pick_folder));
            try{startActivityForResult(tree,TREE);}catch(RuntimeException e){state.setText(getString(R.string.cv_folder_fail,e.getMessage()));}
            return;
        }
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(pending.mime).putExtra(Intent.EXTRA_TITLE,ConvertPolicy.filename(pending,sources.size()));
        try{startActivityForResult(intent,SAVE);}catch(RuntimeException e){state.setText(getString(R.string.cv_save_fail,e.getMessage()));}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null)return;
        if(request==PICK){
            sources.clear();
            if(data.getData()!=null)sources.add(data.getData());
            ClipData clip=data.getClipData();
            if(clip!=null)for(int i=0;i<clip.getItemCount()&&sources.size()<=ConvertPolicy.MAX_IMAGES;i++){
                Uri uri=clip.getItemAt(i).getUri();
                if(uri!=null&&!sources.contains(uri))sources.add(uri);
            }
            if(sources.size()>ConvertPolicy.MAX_IMAGES){sources.clear();state.setText(getString(R.string.cv_max32));}
            else{state.setText(getString(R.string.cv_selected_detecting));analyze();}
            refresh();
        }else if((request==SAVE||request==TREE)&&pending!=null&&data.getData()!=null&&!busy)start(data.getData(),pending);
    }
    private void start(Uri target,ConvertPolicy.Mode mode){
        List<Uri> input=new ArrayList<>(sources);
        try{ConvertPolicy.validate(mode,input.size());}catch(IllegalArgumentException e){state.setText(e.getMessage());return;}
        AtomicBoolean token=new AtomicBoolean();job=token;busy=true;
        resultUri=null;createdOutput=mode.folder()?null:target;deleteOnCancel=false;refresh();bar.setIndeterminate(true);
        state.setText(getString(R.string.cv_preparing));
        new Thread(()->{
            String error=null;
            final AtomicBoolean written=new AtomicBoolean();
            try{
                ConvertEngine.Progress report=(done,total,step)->runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()||job!=token)return;
                    bar.setIndeterminate(total<=0);
                    if(total>0)bar.setProgress((int)(done*1000d/total));
                    state.setText(step);
                });
                if(mode.folder()){
                    Uri[] made=new Uri[1];
                    try{ArchiveExtract.run(getApplicationContext(),input.get(0),target,token,report,made);}
                    finally{createdOutput=made[0];}
                }
                else ConvertEngine.run(getApplicationContext(),input,target,mode,token,report,written);
            }catch(Exception e){error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
            final String failure=error;
            final boolean discard=ConvertPolicy.cancelledFailure(deleteOnCancel,token.get(),failure!=null);
            final Uri partial=createdOutput;
            final boolean removable=ConvertPolicy.discardable(mode.folder(),discard,partial!=null);
            boolean deleted=false;
            if(discard&&partial!=null&&removable)try{deleted=DocumentsContract.deleteDocument(getApplicationContext().getContentResolver(),partial);}catch(Exception ignored){}
            final String cancelledText=deleted?getString(R.string.cv_c_deleted)
                    :partial==null?getString(R.string.cv_c_nothing)
                    :removable?getString(R.string.cv_c_delfail)
                    :written.get()?getString(R.string.cv_c_written)
                    :getString(R.string.cv_c_blank);
            runOnUiThread(()->{
                if(job!=token)return;
                job=null;busy=false;
                if(failure==null){resultUri=mode.folder()?partial:target;resultIsFolder=mode.folder();}
                if(isDestroyed()||isFinishing())return;
                bar.setIndeterminate(false);
                if(discard){state.setText(cancelledText);refresh();return;}
                state.setText(failure==null?(mode.folder()?getString(R.string.cv_done_extract):getString(R.string.cv_done)):getString(R.string.cv_failed,failure));
                refresh();
            });
        },"modify-converter").start();
    }
    private void askCancel(){
        if(busy){
            new AlertDialog.Builder(this).setTitle(getString(R.string.cv_cancel_title))
                .setMessage(getString(R.string.cv_cancel_msg))
                .setPositiveButton(getString(R.string.cv_cancel_yes),(d,w)->{
                    AtomicBoolean current=job;
                    if(current!=null){deleteOnCancel=true;current.set(true);state.setText(getString(R.string.cv_cancelling));}
                }).setNegativeButton(getString(R.string.cv_cancel_no),null).show();
        }else if(!sources.isEmpty()){
            new AlertDialog.Builder(this).setTitle(getString(R.string.cv_cancel_title))
                .setMessage(getString(R.string.cv_clear_msg))
                .setPositiveButton(getString(R.string.cv_clear_yes),(d,w)->{
                    generation++;sources.clear();offered.clear();selected=null;choices.removeAllViews();
                    detected.setText("");resultUri=null;state.setText(getString(R.string.cv_cleared));refresh();
                }).setNegativeButton(getString(R.string.cv_clear_no),null).show();
        }
    }
    private void openSavedPlace(){
        Uri place=resultUri;if(place==null)return;
        if(resultIsFolder){
            try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(place,DocumentsContract.Document.MIME_TYPE_DIR)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK));return;}
            catch(RuntimeException ignored){}
        }
        try{
            startActivity(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(DocumentsContract.EXTRA_INITIAL_URI,place));
            state.setText(getString(R.string.cv_opened_place));
        }catch(RuntimeException e){state.setText(getString(R.string.cv_place_fail,e.getMessage()));}
    }
    /** Sniff every chosen file off the UI thread, then show only the conversions that can really run. */
    private void analyze(){
        final int mine=++generation;final List<Uri> input=new ArrayList<>(sources);
        offered.clear();selected=null;choices.removeAllViews();detected.setText(getString(R.string.cv_detecting));refresh();
        new Thread(()->{
            FileDetector.Result[] results=new FileDetector.Result[input.size()];
            StringBuilder text=new StringBuilder();FileDetector.Facts facts=new FileDetector.Facts();
            for(int i=0;i<input.size()&&mine==generation;i++){
                Uri uri=input.get(i);String name=ExtendedConvert.displayName(getApplicationContext(),uri,i);
                byte[] head=new byte[FileDetector.HEAD*8];int n=0;
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException(getString(R.string.cv_open_fail));
                    while(n<head.length){int c=in.read(head,n,head.length-n);if(c<=0)break;n+=c;}
                }catch(IOException|RuntimeException e){n=0;}
                String mime;try{mime=getContentResolver().getType(uri);}catch(RuntimeException e){mime=null;}
                FileDetector.Result r=FileDetector.detect(head,Math.min(n,FileDetector.HEAD),mime,name);
                if((r.kind==FileDetector.Kind.TEXT||r.kind==FileDetector.Kind.CSV||r.kind==FileDetector.Kind.JSON)
                        &&!FileDetector.readableText(head,n,n==head.length)){
                    if(input.size()==1)facts.textNotUtf8=true;
                    r=new FileDetector.Result(r.kind,r.label+getString(R.string.cv_not_utf8),r.repack,r.extract);
                }
                // HEIF needs Android 9 and AVIF Android 12: ask this phone before offering picture formats.
                if(r.kind==FileDetector.Kind.IMAGE&&r.label.startsWith("HEIF")&&!decodableImage(uri))
                    r=new FileDetector.Result(FileDetector.Kind.OTHER,r.label+getString(R.string.cv_cant_decode),false);
                results[i]=r;
                if(input.size()==1){
                    if(r.kind==FileDetector.Kind.JSON)facts.jsonTable=FileDetector.jsonTable(head,n);
                    if(!facts.textNotUtf8&&(r.kind==FileDetector.Kind.TEXT||r.kind==FileDetector.Kind.CSV||r.kind==FileDetector.Kind.JSON)){
                        String note=checkText(uri,r.kind,facts);
                        if(note!=null){r=new FileDetector.Result(r.kind,r.label+"（"+note+"）",r.repack,r.extract);results[i]=r;}
                    }
                    if(r.kind==FileDetector.Kind.AUDIO||r.kind==FileDetector.Kind.VIDEO)probe(uri,facts);
                }
                if(i<8)text.append(name).append("  →  ").append(ConvertLabels.detected(this,r.label)).append('\n');
            }
            if(input.size()>8)text.append(getString(R.string.cv_more,input.size()-8));
            final List<ConvertPolicy.Mode> modes=mine==generation?FileDetector.options(results,facts):null;
            final String shown=text.toString().trim();
            final boolean mixed=results.length>1&&results[0]!=null&&mixedKinds(results);
            runOnUiThread(()->{
                if(mine!=generation||isDestroyed()||isFinishing()||modes==null)return;
                showChoices(shown,modes,mixed);refresh();
            });
        },"modify-detect").start();
    }
    private boolean decodableImage(Uri uri){
        try(InputStream in=getContentResolver().openInputStream(uri)){
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeStream(in,null,bounds);
            return bounds.outWidth>0&&bounds.outHeight>0;
        }catch(IOException|RuntimeException e){return false;}
    }
    /** Reads at most one byte past the text limit; an unreadable source is left for the conversion to report. */
    private String checkText(Uri uri,FileDetector.Kind kind,FileDetector.Facts facts){
        try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)return null;
            byte[] all=new byte[TextConvert.MAX_BYTES+1];int n=0;
            while(n<all.length){int c=in.read(all,n,all.length-n);if(c<=0)break;n+=c;}
            String note=FileDetector.checkWholeText(kind,all,n,facts);
            if(note==null&&facts.jsonTable)facts.jsonTable=ExtendedConvert.convertsToCsv(TextConvert.decode(java.util.Arrays.copyOf(all,n)));
            return note;
        }catch(IOException|RuntimeException e){return null;}
    }
    private static boolean mixedKinds(FileDetector.Result[] results){
        for(FileDetector.Result r:results)if(r==null||r.kind!=results[0].kind)return true;
        return false;
    }
    private void probe(Uri uri,FileDetector.Facts facts){
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(getApplicationContext(),uri,null);
            MediaProbe.fill(extractor,facts);
        }catch(IOException|RuntimeException ignored){}
        finally{extractor.release();}
    }
    private void showChoices(String shown,List<ConvertPolicy.Mode> modes,boolean mixed){
        offered.clear();offered.addAll(modes);selected=null;choices.removeAllViews();
        detected.setText(getString(R.string.cv_detected,shown+(mixed?getString(R.string.cv_mixed):"")));
        if(!busy)state.setText(modes.isEmpty()?getString(R.string.cv_none_ok):getString(R.string.cv_pick_fmt));
        for(String category:FileDetector.CATEGORIES){
            boolean header=false;
            for(ConvertPolicy.Mode mode:modes){
                if(!category.equals(FileDetector.category(mode)))continue;
                if(!header){
                    header=true;TextView title=new TextView(this);
                    title.setText("▍"+category);title.setTextSize(16);title.setPadding(0,18,0,4);choices.addView(title);
                }
                final RadioButton radio=new RadioButton(this);radio.setText(ConvertLabels.mode(this,mode));choices.addView(radio);
                radio.setOnClickListener(v->{
                    selected=mode;
                    for(int k=0;k<choices.getChildCount();k++){
                        View other=choices.getChildAt(k);
                        if(other instanceof RadioButton&&other!=radio)((RadioButton)other).setChecked(false);
                    }
                    refresh();
                });
            }
        }
    }
    private void refresh(){
        if(summary==null)return;
        summary.setText(sources.isEmpty()?getString(R.string.cv_none):getString(R.string.cv_selected_n,sources.size()));
        choose.setEnabled(!busy);convert.setEnabled(!busy&&selected!=null&&offered.contains(selected));
        for(int i=0;i<choices.getChildCount();i++)choices.getChildAt(i).setEnabled(!busy);
        cancel.setEnabled(busy||!sources.isEmpty());
        openPlace.setVisibility(!busy&&resultUri!=null?View.VISIBLE:View.GONE);
    }
    @Override protected void onDestroy(){
        // Request cancellation on exit; never delete ordinary SAF output files.
        AtomicBoolean token=job;if(token!=null){deleteOnCancel=true;token.set(true);}
        super.onDestroy();
    }
}
