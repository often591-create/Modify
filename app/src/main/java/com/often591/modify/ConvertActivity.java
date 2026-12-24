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
    private LinearLayout choices,sourceCard,resultCard,resultFileRow;
    private TextView detected;
    private volatile int generation;
    private final ArrayList<ConvertPolicy.Mode> offered=new ArrayList<>();
    private ConvertPolicy.Mode selected;
    private Button openFile,shareFile,openPlace,nextTool,clearBtn;
    private Uri resultUri;private boolean resultIsFolder;
    private long resultBytes=-1L,resultSourceBytes=-1L;
    private int resultItems=1;
    private String resultName="";
    private ConvertPolicy.Mode resultMode;
    private long knownSourceBytes;
    private int knownSourceCount;
    private volatile Uri createdOutput;
    private volatile boolean deleteOnCancel;
    private TextView state,summary,resultTitle,resultSize,resultCompare,resultMeta;
    private ProgressBar bar;
    private Button choose,convert,cancel;
    private volatile AtomicBoolean job;
    private ConvertPolicy.Mode pending;
    // A result from a picker can arrive before a recreated activity finishes sniffing.
    // Hold it in memory only, and never replay it on another selection or recreation.
    private Uri waitingTarget;
    private ConvertPolicy.Mode waitingMode;
    private boolean busy;
    private int picker;
    private boolean detecting;
    private TextView[] steps;
    private LinearLayout intro;
    private AlertDialog prompt;
    private String restoreChoice;
    private Button favorites;
    private Button arrange,retry;
    private final List<String> sourceNames=new ArrayList<>();
    private final java.util.Map<Integer,Integer> readErrors=new java.util.LinkedHashMap<>();
    private TextView outcome;
    private boolean wasDark;
    private boolean chooseIsSecondary;
    private void help(){
        if(prompt!=null)prompt.dismiss();
        prompt=new AlertDialog.Builder(this).setTitle(R.string.desk_show_guide)
                .setMessage(getString(R.string.cv_intro)+"\n\n"+getString(R.string.cv_limits)+"\n\n"+getString(R.string.cv_note))
                .setPositiveButton(android.R.string.ok,null).show();
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        wasDark=Ui.dark(this);
        setTitle(getString(R.string.cv_title));
        LinearLayout page=Ui.page(this);
        Desk.top(this,page,getString(R.string.cv_title),v->help());
        steps=Desk.steps(page,R.string.desk_picked,R.string.desk_format,R.string.desk_output);
        intro=Desk.line(this,false);page.addView(intro);
        Desk.banner(intro,R.drawable.desk_convert,getString(R.string.cv_head),getString(R.string.desk_cv_tip));
        choose=Ui.button(page,getString(R.string.cv_choose),v -> pick());
        sourceCard=Desk.staticPanel(page);
        LinearLayout.LayoutParams sourceLp=(LinearLayout.LayoutParams)sourceCard.getLayoutParams();
        sourceLp.setMargins(0,Ui.dp(this,6),0,Ui.dp(this,8));sourceCard.setLayoutParams(sourceLp);
        summary=Ui.text(sourceCard,getString(R.string.cv_none),15);
        summary.setTextColor(Desk.ink(this));
        summary.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        detected=Ui.text(sourceCard,"",14);detected.setTextIsSelectable(true);
        arrange=Ui.button(sourceCard,getString(R.string.draft_order),v->arrangeInputs());Desk.secondary(arrange);
        arrange.setTag("convert.order");
        retry=Ui.button(sourceCard,getString(R.string.draft_retry),v->analyze());retry.setTag("convert.retry");
        clearBtn=Ui.secondary(sourceCard,getString(R.string.cv_clear_selection),v->askCancel());
        favorites=Ui.button(page,getString(R.string.cv_favorites),v->favorites());
        Desk.secondary(favorites);
        choices=new LinearLayout(this);choices.setOrientation(LinearLayout.VERTICAL);page.addView(choices);
        outcome=Ui.text(page,"",14);
        outcome.setTextColor(Desk.ink(this));
        convert=Ui.button(page,getString(R.string.cv_convert),v -> save());
        state=Ui.text(page,getString(R.string.cv_waiting),14);state.setTextIsSelectable(true);
        cancel=Ui.button(page,getString(R.string.cv_cancel),v->askCancel());
        Desk.secondary(cancel);
        resultCard=Desk.staticPanel(page);
        LinearLayout.LayoutParams resultLp=(LinearLayout.LayoutParams)resultCard.getLayoutParams();
        resultLp.setMargins(0,Ui.dp(this,8),0,Ui.dp(this,10));resultCard.setLayoutParams(resultLp);
        resultTitle=Desk.label(this,getString(R.string.cv_result_title),17,Desk.ink(this),true);
        resultCard.addView(resultTitle);
        Desk.gap(resultCard,6);
        resultSize=Desk.label(this,"",18,Desk.blue(this),true);
        resultSize.setTag("convert.resultSize");resultSize.setTextIsSelectable(true);
        resultCard.addView(resultSize);
        resultCompare=Ui.text(resultCard,"",14);
        resultCompare.setTextColor(Desk.ink(this));
        resultCompare.setTag("convert.resultDelta");resultCompare.setTextIsSelectable(true);
        resultMeta=Ui.text(resultCard,"",13);resultMeta.setTextIsSelectable(true);
        resultFileRow=Desk.line(this,true);resultCard.addView(resultFileRow,Desk.lp(-1,-2));
        openFile=Ui.button(resultFileRow,getString(R.string.cv_open_file),v->openConvertedFile());
        openFile.setLayoutParams(Desk.flex());
        Desk.gap(resultFileRow,8);
        shareFile=Ui.secondary(resultFileRow,getString(R.string.cv_share_file),v->shareConvertedFile());
        shareFile.setLayoutParams(Desk.flex());
        openPlace=Ui.button(resultCard,getString(R.string.cv_open_place),v->openSavedPlace());
        Desk.secondary(openPlace);
        nextTool=Ui.secondary(resultCard,getString(R.string.handoff_output),v->DocumentNext.show(this,resultUri,false,true));
        Ui.secondary(page,getString(R.string.desk_show_guide),v->help());
        if(getSharedPreferences("home",0).getBoolean("pro",false))
            Ui.secondary(page,getString(R.string.dev_title),v->Origin.open(this,v,new Intent(this,DeveloperToolsActivity.class)));
        Ui.text(page,getString(R.string.cv_limits),13);
        if(saved!=null){
            ArrayList<String> uris=saved.getStringArrayList("uris");
            if(uris!=null)for(String uri:uris)sources.add(Uri.parse(uri));
            picker=saved.getInt("picker");
            restoreChoice=saved.getString("selected");
            resultUri=saved.getParcelable("result");
            resultIsFolder=saved.getBoolean("folder");
            resultBytes=saved.getLong("resultBytes",-1L);
            resultSourceBytes=saved.getLong("resultSourceBytes",-1L);
            resultItems=Math.max(1,saved.getInt("resultItems",1));
            resultName=saved.getString("resultName","");
            String doneMode=saved.getString("resultMode");
            if(doneMode!=null)for(ConvertPolicy.Mode mode:ConvertPolicy.Mode.values())if(mode.name().equals(doneMode))resultMode=mode;
            String chosen=saved.getString("pending");
            if(chosen!=null)for(ConvertPolicy.Mode mode:ConvertPolicy.Mode.values())if(mode.name().equals(chosen))pending=mode;
        }
        if(saved==null)receiveSafely(getIntent());
        else if(!sources.isEmpty())analyze();
        refresh();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        boolean nowDark=Ui.dark(this);
        if(nowDark!=wasDark){
            wasDark=nowDark;
            if(!busy&&!detecting&&picker==0&&waitingTarget==null)recreate();
        }
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);receiveSafely(intent);
    }
    private void receiveSafely(Intent intent){
        try{receive(intent);}catch(RuntimeException e){state.setText(getString(R.string.cv_share_bad));}
    }
    private void receive(Intent intent){
        if(intent==null||busy||picker!=0)return;
        ArrayList<Uri> found=new ArrayList<>();
        if(intent.getData()!=null)found.add(intent.getData());
        if(Intent.ACTION_SEND.equals(intent.getAction())){
            Uri value=intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if(value!=null&&!found.contains(value))found.add(value);
        }
        if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
            ArrayList<Uri> values=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if(values!=null&&values.size()>ConvertPolicy.MAX_IMAGES){state.setText(getString(R.string.cv_max32));return;}
            if(values!=null)for(Uri uri:values)if(uri!=null&&!found.contains(uri))found.add(uri);
        }
        ClipData clip=intent.getClipData();
        if(clip!=null&&clip.getItemCount()>ConvertPolicy.MAX_IMAGES){state.setText(R.string.cv_max32);return;}
        if(clip!=null)for(int i=0;i<clip.getItemCount()&&found.size()<=ConvertPolicy.MAX_IMAGES;i++){
            Uri uri=clip.getItemAt(i).getUri();
            if(uri!=null&&!found.contains(uri))found.add(uri);
        }
        if(found.isEmpty())return;
        for(Uri uri:found)if(!"content".equals(uri.getScheme())){
            state.setText(getString(R.string.cv_only_granted));return;
        }
        if(found.size()>ConvertPolicy.MAX_IMAGES){state.setText(getString(R.string.cv_max32));return;}
        clearSelection();sources.addAll(found);
        String preset=intent.getStringExtra("bench.format");
        // Only a suggestion. Re-analyze the inputs and require a destination and confirmation.
        if("FILE_ZIP".equals(preset)||"IMAGE_PDF".equals(preset))restoreChoice=preset;
        state.setText(getString(R.string.cv_received));
        analyze();
        refresh();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        ArrayList<String> values=new ArrayList<>();for(Uri uri:sources)values.add(uri.toString());
        state.putStringArrayList("uris",values);
        if(pending!=null)state.putString("pending",pending.name());
        if(selected!=null)state.putString("selected",selected.name());
        else if(restoreChoice!=null)state.putString("selected",restoreChoice);
        state.putInt("picker",picker);state.putParcelable("result",resultUri);state.putBoolean("folder",resultIsFolder);
        state.putLong("resultBytes",resultBytes);state.putLong("resultSourceBytes",resultSourceBytes);
        state.putInt("resultItems",resultItems);state.putString("resultName",resultName);
        if(resultMode!=null)state.putString("resultMode",resultMode.name());
        super.onSaveInstanceState(state);
    }
    private void pick(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        if(busy||picker!=0)return;
        try{picker=PICK;refresh();startActivityForResult(intent,PICK);}catch(RuntimeException e){picker=0;refresh();state.setText(getString(R.string.cv_picker_fail,e.getMessage()));}
    }
    private void arrangeInputs(){
        if(busy||detecting||picker!=0||sources.size()!=sourceNames.size())return;
        int revision=generation;
        List<Uri> original=new ArrayList<>(sources);
        List<String> names=new ArrayList<>(sourceNames);
        BatchOrder draft=new BatchOrder(names);
        java.util.Map<Integer,Integer> errors=new java.util.LinkedHashMap<>(readErrors);
        android.widget.ListView list=new android.widget.ListView(this);
        LinearLayout head=Desk.line(this,false);Desk.pad(head,14,6);list.addHeaderView(head,null,false);
        Ui.text(head,getString(R.string.draft_hint),14);
        if(!errors.isEmpty())Ui.text(head,getString(R.string.cv_skip_hint),14);
        Button skip=Ui.button(head,"",null);
        skip.setTag("convert.skipFailed");Desk.secondary(skip);
        LinearLayout first=Desk.line(this,true),second=Desk.line(this,true);
        head.addView(first);head.addView(second);
        Button sort=Ui.button(first,getString(R.string.draft_sort),null);
        Button reverse=Ui.button(first,getString(R.string.draft_reverse),null);
        Button undo=Ui.button(second,getString(R.string.edit_undo),null);
        Button redo=Ui.button(second,getString(R.string.edit_redo),null);
        for(Button b:new Button[]{sort,reverse,undo,redo}){b.setLayoutParams(Desk.flex());Desk.secondary(b);}
        android.widget.ArrayAdapter<String> rows=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(rows);
        Runnable update=()->{
            rows.setNotifyOnChange(false);rows.clear();int number=0;
            for(int index:draft.indices())rows.add((++number)+"   "+(errors.containsKey(index)?
                    "⚠ "+getString(errors.get(index))+" · ":"")+names.get(index));
            int count=draft.removable(errors.keySet());
            skip.setVisibility(count>0?View.VISIBLE:View.GONE);
            skip.setText(getString(R.string.cv_skip_failed,count));
            rows.notifyDataSetChanged();undo.setEnabled(draft.canUndo());redo.setEnabled(draft.canRedo());
            sort.setEnabled(rows.getCount()>1);reverse.setEnabled(rows.getCount()>1);
        };
        Desk.secondary(Ui.button(head,getString(R.string.depth_order),tap->{
            LinearLayout form=Desk.line(this,false);Desk.pad(form,16,8);
            Ui.text(form,getString(R.string.depth_order_tip),14);
            android.widget.EditText spec=new android.widget.EditText(this);
            spec.setHint("3-1,5");spec.setSingleLine(true);form.addView(spec);
            android.widget.CheckBox remainder=new android.widget.CheckBox(this);
            remainder.setText(R.string.order_rest);form.addView(remainder);
            android.widget.ScrollView orderScroll=new android.widget.ScrollView(this);orderScroll.addView(form);
            AlertDialog entryDialog=new AlertDialog.Builder(this).setTitle(R.string.depth_order).setView(orderScroll)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null)
                 .create();
            entryDialog.setOnShowListener(dialog->{
                    AlertDialog entry=(AlertDialog)dialog;
                    entry.getButton(-1).setOnClickListener(action->{
                        String text=spec.getText().toString();
                        try{
                            StringBuilder preview=new StringBuilder();
                            int index=0;
                            boolean append=remainder.isChecked();
                            for(int id:draft.preview(text,append))preview.append(++index).append("  ").append(names.get(id)).append('\n');
                            SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(R.string.depth_order).setMessage(preview)
                                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                                    draft.arrange(text,append);update.run();entry.dismiss();
                                }));
                        }catch(IllegalArgumentException invalid){spec.setError(getString(R.string.depth_order_bad));}
                    });
                });SearchPicker.present(this,entryDialog,false);
        }));
        skip.setOnClickListener(v->{draft.removeFailed(errors.keySet());update.run();});
        sort.setOnClickListener(v->{draft.sort(false);update.run();});
        reverse.setOnClickListener(v->{draft.sort(true);update.run();});
        undo.setOnClickListener(v->{draft.restore(false);update.run();});
        redo.setOnClickListener(v->{draft.restore(true);update.run();});
        list.setOnItemClickListener((p,v,pos,id)->{
            int from=pos-list.getHeaderViewsCount();
            if(from<0||from>=rows.getCount()||rows.getCount()==1)return;
            SearchPicker.owned(this,new AlertDialog.Builder(this).setTitle(rows.getItem(from)).setItems(R.array.draft_move,(d,i)->{
                int to=i==0?from-1:i==1?from+1:i==2?0:i==3?rows.getCount()-1:from;
                if(i==4)draft.remove(from);else draft.move(from,to);
                update.run();
                list.setSelection(Math.max(0,Math.min(rows.getCount(),to+1)));
            }));
        });
        update.run();
        if(prompt!=null)prompt.dismiss();
        prompt=new AlertDialog.Builder(this).setTitle(R.string.draft_order).setView(list)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,i)->{
                if(revision!=generation||busy||detecting||picker!=0)return;
                ArrayList<Uri> next=new ArrayList<>();
                for(int index:draft.indices())next.add(original.get(index));
                if(next.equals(sources))return;
                String format=selected==null?restoreChoice:selected.name();
                clearSelection();restoreChoice=format;sources.addAll(next);
                state.setText(R.string.cv_selected_detecting);analyze();
            }).show();
        Motion.rows(head);
    }
    private void clearResult(){
        resultUri=null;resultIsFolder=false;resultBytes=-1L;resultSourceBytes=-1L;
        resultItems=1;resultName="";resultMode=null;
    }
    private void clearSelection(){
        clearWaitingTarget();
        readErrors.clear();sourceNames.clear();
        knownSourceBytes=0L;knownSourceCount=0;
        generation++;detecting=false;sources.clear();offered.clear();selected=null;pending=null;restoreChoice=null;
        choices.removeAllViews();detected.setText("");clearResult();if(bar!=null)bar.setProgress(0);
    }
    String suggestedName(ConvertPolicy.Mode mode){
        int label=mode.extended()?R.string.field_output_file:mode.pdfInput?R.string.field_output_pages:
            mode.multiple?R.string.field_output_merge:R.string.field_output_image;
        return ConvertPolicy.filename(mode,sources.size(),getString(label));
    }
    private void save(){
        if(busy||picker!=0||detecting||sources.isEmpty())return;
        if(selected==null||!offered.contains(selected)){state.setText(R.string.cv_pick_format);return;}
        try{ConvertPolicy.validate(selected,sources.size());}
        catch(IllegalArgumentException e){state.setText(R.string.field_output_count);return;}
        pending=selected;
        if(pending.folder()){
            Intent tree=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            state.setText(getString(R.string.cv_pick_folder));
            try{picker=TREE;refresh();startActivityForResult(tree,TREE);}catch(RuntimeException e){picker=0;pending=null;refresh();state.setText(getString(R.string.cv_folder_fail,e.getMessage()));}
            return;
        }
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(pending.mime).putExtra(Intent.EXTRA_TITLE,suggestedName(pending));
        try{picker=SAVE;refresh();startActivityForResult(intent,SAVE);}catch(RuntimeException e){picker=0;pending=null;refresh();state.setText(getString(R.string.cv_save_fail,e.getMessage()));}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=picker||picker==0||busy)return;
        picker=0;
        ConvertPolicy.Mode choice=pending;pending=null;
        if(result!=RESULT_OK){refresh();return;}
        if(request==PICK){
            clearSelection();
            try {
                if(data==null)throw new IllegalArgumentException();
                if(data.getData()!=null)sources.add(data.getData());
                ClipData clip=data.getClipData();
                if(clip!=null){
                    if(clip.getItemCount()>ConvertPolicy.MAX_IMAGES) {
                        clearSelection();state.setText(R.string.cv_max32);refresh();return;
                    }
                    for(int i=0;i<clip.getItemCount();i++){
                        Uri uri=clip.getItemAt(i).getUri();
                        if(uri==null)throw new IllegalArgumentException();
                        if(!sources.contains(uri))sources.add(uri);
                    }
                }
                if(sources.isEmpty()||sources.size()>ConvertPolicy.MAX_IMAGES)throw new IllegalArgumentException();
                for(Uri uri:sources)if(!"content".equals(uri.getScheme()))throw new IllegalArgumentException();
                state.setText(R.string.cv_selected_detecting);analyze();
            }catch(RuntimeException bad){clearSelection();state.setText(R.string.cv_only_granted);}
            refresh();return;
        }
        Uri target=data==null?null:data.getData();
        if(choice==null||sources.isEmpty()||target==null||!"content".equals(target.getScheme())||choice.folder()!=(request==TREE)){
            state.setText(R.string.desk_cv_changed);refresh();return;
        }
        for(Uri source:sources)if(sameDocument(source,target)){
            state.setText(R.string.desk_cv_same);refresh();return;
        }
        if(detecting){
            waitingTarget=target;waitingMode=choice;refresh();return;
        }
        startIfCurrent(target,choice);
    }
    private void clearWaitingTarget(){
        waitingTarget=null;waitingMode=null;
    }
    private void startIfCurrent(Uri target,ConvertPolicy.Mode choice){
        clearWaitingTarget();
        if(busy||detecting||picker!=0||!readErrors.isEmpty()||selected!=choice||!offered.contains(choice)){
            state.setText(R.string.desk_cv_changed);refresh();return;
        }
        start(target,choice);
    }
    static boolean sameDocument(Uri a,Uri b){
        if(a.equals(b))return true;
        if(a.getAuthority()==null||!a.getAuthority().equals(b.getAuthority()))return false;
        if(android.text.TextUtils.equals(a.getEncodedPath(),b.getEncodedPath()))return true;
        try { return DocumentsContract.getDocumentId(a).equals(DocumentsContract.getDocumentId(b)); }
        catch(RuntimeException nonDocument){return false;}
    }
    private String formatBytes(long bytes){
        return android.text.format.Formatter.formatFileSize(this,Math.max(0L,bytes));
    }
    private String doneStatusText(){
        if(resultBytes>=0){
            return resultIsFolder
                    ?getString(R.string.cv_done_extract_with_size,formatBytes(resultBytes),resultItems)
                    :getString(R.string.cv_done_with_size,formatBytes(resultBytes));
        }
        return getString(resultIsFolder?R.string.cv_done_extract:R.string.cv_done);
    }
    private void start(Uri target,ConvertPolicy.Mode mode){
        List<Uri> input=new ArrayList<>(sources);
        try{ConvertPolicy.validate(mode,input.size());}catch(IllegalArgumentException e){state.setText(e.getMessage());return;}
        generation++;detecting=false;
        AtomicBoolean token=new AtomicBoolean();job=token;busy=true;
        clearResult();createdOutput=mode.folder()?null:target;deleteOnCancel=false;refresh();bar.setIndeterminate(true);
        state.setText(getString(R.string.cv_preparing));
        new Thread(()->{
            String error=null;
            ConvertPolicy.Report stats=null;
            String savedName="";
            final AtomicBoolean written=new AtomicBoolean();
            try{
                final long[] sentAt={0};
                ConvertEngine.Progress report=(done,total,step)->{
                    long now=android.os.SystemClock.elapsedRealtime();
                    if(now-sentAt[0]<90&&(total<=0||done<total))return;
                    sentAt[0]=now;
                    runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()||job!=token)return;
                    bar.setIndeterminate(total<=0);
                    if(total>0)bar.setProgress((int)(done*1000d/total));
                    state.setText(ConvertLabels.step(ConvertActivity.this,step));
                    });
                };
                if(mode.folder()){
                    Uri[] made=new Uri[1];
                    try{stats=ArchiveExtract.run(getApplicationContext(),input.get(0),target,token,report,made);}
                    finally{createdOutput=made[0];}
                    Uri outDir=createdOutput;
                    savedName=outDir!=null?ExtendedConvert.displayName(getApplicationContext(),outDir,0)
                            :ArchiveExtract.folderName(ExtendedConvert.displayName(getApplicationContext(),input.get(0),0));
                }else{
                    stats=ConvertEngine.run(getApplicationContext(),input,target,mode,token,report,written);
                    savedName=ExtendedConvert.displayName(getApplicationContext(),target,0);
                }
            }catch(Exception e){error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
            final String failure=error==null?null:error+(!mode.folder()&&written.get()?getString(R.string.cv_unverified_tail):"");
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
            final ConvertPolicy.Report doneStats=stats;
            final String doneName=savedName;
            runOnUiThread(()->{
                if(job!=token)return;
                job=null;busy=false;
                if(failure==null){
                    resultUri=mode.folder()?partial:target;resultIsFolder=mode.folder();
                    resultMode=mode;resultName=doneName;
                    resultBytes=doneStats==null?-1L:doneStats.outputBytes;
                    resultSourceBytes=doneStats==null?-1L:doneStats.inputBytes;
                    resultItems=doneStats==null?1:doneStats.items;
                    getSharedPreferences("conversion",0).edit().putString("recent",mode.name()).apply();
                }
                if(isDestroyed()||isFinishing())return;
                bar.setIndeterminate(false);
                if(discard){state.setText(cancelledText);refresh();return;}
                state.setText(failure==null?doneStatusText():getString(R.string.cv_failed,failure));
                refresh();
                if(failure==null&&resultCard.getVisibility()==View.VISIBLE){
                    Motion.reveal(resultCard,8,0);
                    resultCard.post(()->{
                        if(!isDestroyed()&&!isFinishing()&&resultCard.isShown())
                            resultCard.requestRectangleOnScreen(new android.graphics.Rect(0,0,resultCard.getWidth(),resultCard.getHeight()),false);
                    });
                }
            });
        },"modify-converter").start();
    }
    private void askCancel(){
        if(waitingTarget!=null){clearWaitingTarget();refresh();}
        if(prompt!=null)prompt.dismiss();
        if(busy){
            final AtomicBoolean active=job;
            prompt=new AlertDialog.Builder(this).setTitle(getString(R.string.cv_cancel_title))
                .setMessage(getString(R.string.cv_cancel_msg))
                .setPositiveButton(getString(R.string.cv_cancel_yes),(d,w)->{
                    AtomicBoolean current=job;
                    if(current!=null&&current==active){deleteOnCancel=true;current.set(true);state.setText(getString(R.string.cv_cancelling));}
                }).setNegativeButton(getString(R.string.cv_cancel_no),null).show();
        }else if(!sources.isEmpty()){
            final int operation=generation;
            prompt=new AlertDialog.Builder(this).setTitle(getString(R.string.cv_clear_title))
                .setMessage(getString(R.string.cv_clear_msg))
                .setPositiveButton(getString(R.string.cv_clear_yes),(d,w)->{
                    if(generation!=operation||busy||picker!=0)return;
                    clearSelection();state.setText(getString(R.string.cv_cleared));refresh();
                }).setNegativeButton(getString(R.string.cv_clear_no),null).show();
        }
    }
    private String resultMime(){
        if(resultMode!=null&&!resultMode.folder()&&!resultMode.mime.isEmpty())return resultMode.mime;
        if(resultUri!=null){
            try{
                String queried=getContentResolver().getType(resultUri);
                if(queried!=null&&!queried.isEmpty())return queried;
            }catch(RuntimeException ignored){}
        }
        return "*/*";
    }
    private void openConvertedFile(){
        Uri place=resultUri;if(place==null||resultIsFolder)return;
        try{
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(place,resultMime())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){
            state.setText(getString(R.string.cv_open_file_fail));
            android.widget.Toast.makeText(this,R.string.cv_open_file_fail,android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    private void shareConvertedFile(){
        Uri place=resultUri;if(place==null||resultIsFolder)return;
        try{
            Intent share=new Intent(Intent.ACTION_SEND).setType(resultMime())
                    .putExtra(Intent.EXTRA_STREAM,place)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share,getString(R.string.cv_share_file)));
        }catch(RuntimeException e){
            state.setText(getString(R.string.cv_place_fail,e.getMessage()));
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
        if(busy||sources.isEmpty())return;
        readErrors.clear();sourceNames.clear();
        knownSourceBytes=0L;knownSourceCount=0;
        detecting=true;final int mine=++generation;final List<Uri> input=new ArrayList<>(sources);
        offered.clear();selected=null;choices.removeAllViews();detected.setText(getString(R.string.cv_detecting));refresh();
        new Thread(()->{
            List<String> names=new ArrayList<>();
            java.util.Map<Integer,Integer> errors=new java.util.LinkedHashMap<>();
            long totalBytes=0L;
            int sizedCount=0;
            int checking=-1;
            try {
            for(int i=0;i<input.size()&&mine==generation;i++)
                names.add(ExtendedConvert.displayName(getApplicationContext(),input.get(i),i));
            long cachedOutputBytes=resultUri!=null&&!resultIsFolder&&resultBytes<0
                    ?ExtendedConvert.querySize(getApplicationContext(),resultUri):resultBytes;
            FileDetector.Result[] results=new FileDetector.Result[input.size()];
            StringBuilder text=new StringBuilder();FileDetector.Facts facts=new FileDetector.Facts();
            for(int i=0;i<input.size()&&mine==generation;i++){
                checking=i;
                Uri uri=input.get(i);String name=names.get(i);
                byte[] head=new byte[FileDetector.HEAD*8];int n=0;
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new java.io.FileNotFoundException();
                    n=FileDetector.readPrefix(in,head);
                }catch(IOException|RuntimeException e){
                    errors.put(i,e instanceof SecurityException?R.string.cv_read_access:
                            e instanceof java.io.FileNotFoundException?R.string.cv_read_missing:
                            e instanceof java.io.InterruptedIOException?R.string.cv_read_stalled:R.string.cv_read_error);
                    continue;
                }
                long fileBytes=ExtendedConvert.querySize(getApplicationContext(),uri);
                if(fileBytes<0&&n<head.length)fileBytes=n;
                if(fileBytes>=0){totalBytes+=fileBytes;sizedCount++;}
                String mime;try{mime=getContentResolver().getType(uri);}catch(RuntimeException e){mime=null;}
                FileDetector.Result r=FileDetector.detect(head,Math.min(n,FileDetector.HEAD),mime,name);
                String note="";
                if((r.kind==FileDetector.Kind.TEXT||r.kind==FileDetector.Kind.CSV||r.kind==FileDetector.Kind.JSON)
                        &&!FileDetector.readableText(head,n,n==head.length)){
                    if(input.size()==1)facts.textNotUtf8=true;
                    note=getString(R.string.cv_not_utf8);
                }
                // HEIF needs Android 9 and AVIF Android 12: ask this phone before offering picture formats.
                if(r.kind==FileDetector.Kind.IMAGE&&r.label.startsWith("HEIF")&&!decodableImage(uri)){
                    r=new FileDetector.Result(FileDetector.Kind.OTHER,r.label,false);
                    note=getString(R.string.cv_cant_decode);
                }
                results[i]=r;
                if(input.size()==1){
                    if(r.kind==FileDetector.Kind.JSON)facts.jsonTable=FileDetector.jsonTable(head,n);
                    if(!facts.textNotUtf8&&(r.kind==FileDetector.Kind.TEXT||r.kind==FileDetector.Kind.CSV||r.kind==FileDetector.Kind.JSON)){
                        String detail=checkText(uri,r.kind,facts);
                        if(detail!=null){
                            note=facts.textTooLarge?getString(R.string.cv_text_too_large)
                                    :facts.textNotUtf8?getString(R.string.cv_not_utf8)
                                    :facts.csvInvalid?getString(R.string.cv_csv_invalid):"（"+detail+"）";
                        }
                    }
                    if(r.kind==FileDetector.Kind.AUDIO||r.kind==FileDetector.Kind.VIDEO)probe(uri,facts);
                }
                if(i<8){
                    text.append(name);
                    if(fileBytes>=0)text.append("（").append(formatBytes(fileBytes)).append("）");
                    text.append("  →  ").append(ConvertLabels.detected(this,r.label)).append(note).append('\n');
                }
            }
            checking=-1;
            if(mine!=generation)return;
            final long finalTotalBytes=totalBytes;
            final int finalSizedCount=sizedCount;
            if(!errors.isEmpty()){
                StringBuilder details=new StringBuilder();
                for(int index:errors.keySet()){
                    if(details.length()>0)details.append('\n');
                    details.append('#').append(index+1).append(" · ").append(getString(errors.get(index)))
                            .append(" · ").append(names.get(index));
                }
                runOnUiThread(()->{
                    if(mine!=generation||isDestroyed()||isFinishing())return;
                    clearWaitingTarget();
                    sourceNames.addAll(names);readErrors.putAll(errors);
                    knownSourceBytes=finalTotalBytes;knownSourceCount=finalSizedCount;
                    detecting=false;detected.setText(details);
                    state.setText(getString(R.string.cv_unreadable,errors.size(),input.size()));refresh();
                });
                return;
            }
            if(input.size()>8)text.append(getString(R.string.cv_more,input.size()-8));
            final List<ConvertPolicy.Mode> modes=mine==generation?FileDetector.options(results,facts):null;
            final String shown=text.toString().trim();
            final boolean mixed=results.length>1&&results[0]!=null&&mixedKinds(results);
            runOnUiThread(()->{
                if(mine!=generation||isDestroyed()||isFinishing()||modes==null)return;
                sourceNames.addAll(names);
                knownSourceBytes=finalTotalBytes;knownSourceCount=finalSizedCount;
                if(resultUri!=null&&resultBytes<0&&cachedOutputBytes>=0)resultBytes=cachedOutputBytes;
                detecting=false;showChoices(shown,modes,mixed);refresh();
                if(waitingTarget!=null)startIfCurrent(waitingTarget,waitingMode);
            });
            }catch(RuntimeException failure){
                int failed=checking;
                runOnUiThread(()->{
                    if(mine!=generation||isDestroyed()||isFinishing())return;
                    clearWaitingTarget();
                    sourceNames.addAll(names);readErrors.putAll(errors);
                    if(failed>=0)readErrors.put(failed,R.string.cv_read_error);
                    detecting=false;detected.setText("");
                    if(failed>=0&&failed<names.size())state.setText(getString(R.string.draft_problem,failed+1,names.get(failed)));
                    else state.setText(R.string.cv_open_fail);
                    refresh();
                });
            }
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
            if(note==null&&kind==FileDetector.Kind.JSON)facts.jsonRecords=ExtendedConvert.convertsRecords(TextConvert.decode(java.util.Arrays.copyOf(all,n)));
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
    private java.util.Set<String> pinned(){
        return new java.util.HashSet<>(getSharedPreferences("conversion",0).getStringSet("favorites",java.util.Collections.emptySet()));
    }
    private void favorites(){
        if(detecting||busy||offered.isEmpty())return;
        List<ConvertPolicy.Mode> snapshot=new ArrayList<>(offered);
        java.util.Set<String> saved=pinned();
        List<ConvertPolicy.Mode> quick=new ArrayList<>();
        String[] labels=new String[snapshot.size()];boolean[] checked=new boolean[labels.length];
        for(int i=0;i<labels.length;i++){
            ConvertPolicy.Mode mode=snapshot.get(i);
            labels[i]=ConvertLabels.mode(this,mode)+" · "+mode.mime;
            checked[i]=saved.contains(mode.name());if(checked[i])quick.add(mode);
        }
        AlertDialog.Builder menu=new AlertDialog.Builder(this).setTitle(R.string.cv_favorites)
            .setMultiChoiceItems(labels,checked,(d,i,on)->checked[i]=on)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->{
                for(int i=0;i<checked.length;i++){
                    String key=snapshot.get(i).name();if(checked[i])saved.add(key);else saved.remove(key);
                }
                getSharedPreferences("conversion",0).edit().putStringSet("favorites",saved).apply();refresh();
            });
        if(!quick.isEmpty())menu.setNeutralButton(getString(R.string.cv_quick,quick.size()),(d,w)->{
            List<String> names=new ArrayList<>();
            for(ConvertPolicy.Mode mode:quick)names.add(ConvertLabels.mode(this,mode));
            SearchPicker.show(this,R.string.cv_favorites,names,index->{
                if(busy||detecting||!offered.contains(quick.get(index)))return;
                for(int i=0;i<choices.getChildCount();i++){
                    View child=choices.getChildAt(i);
                    if(child instanceof RadioButton&&child.getTag()==quick.get(index)){
                        child.performClick();Motion.reveal(outcome,6,0);break;
                    }
                }
            });
        });
        if(prompt!=null)prompt.dismiss();
        prompt=menu.show();
    }
    private void showChoices(String shown,List<ConvertPolicy.Mode> modes,boolean mixed){
        offered.clear();offered.addAll(modes);selected=null;choices.removeAllViews();
        detected.setText(getString(R.string.cv_detected,shown+(mixed?getString(R.string.cv_mixed):"")));
        if(!busy)state.setText(resultUri!=null?doneStatusText():
                getString(modes.isEmpty()?R.string.cv_none_ok:R.string.cv_pick_fmt));
        String recent=getSharedPreferences("conversion",0).getString("recent","");
        if(modes.size()>1)Desk.secondary(Ui.button(choices,getString(R.string.pick_format),v->{
            List<String> names=new java.util.ArrayList<>();
            for(ConvertPolicy.Mode mode:modes)names.add(ConvertLabels.mode(this,mode)+"\n"+mode.suffix+" · "+mode.mime);
            SearchPicker.show(this,R.string.pick_format,names,index->{
                for(int n=0;n<choices.getChildCount();n++){
                    View option=choices.getChildAt(n);
                    if(option instanceof RadioButton&&option.isEnabled()&&option.getTag()==modes.get(index)){
                        option.performClick();
                        option.requestRectangleOnScreen(new android.graphics.Rect(0,0,option.getWidth(),option.getHeight()));
                        break;
                    }
                }
            });
        }));
        if(modes.size()>1)for(ConvertPolicy.Mode mode:modes)if(mode.name().equals(recent)){
            Desk.secondary(Ui.button(choices,getString(R.string.cv_recent_format,ConvertLabels.mode(this,mode)),v->{
                for(int n=0;n<choices.getChildCount();n++){
                    View option=choices.getChildAt(n);
                    if(option instanceof RadioButton&&option.getTag()==mode){option.performClick();break;}
                }
            }));
        }
        for(String category:FileDetector.CATEGORIES){
            boolean header=false;
            for(ConvertPolicy.Mode mode:modes){
                if(!category.equals(FileDetector.category(mode)))continue;
                if(!header){
                    header=true;
                    TextView title=Ui.section(choices,ConvertLabels.category(this,category));
                    if(android.os.Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
                }
                final RadioButton radio=new RadioButton(this);
                radio.setTag(mode);
                radio.setText(ConvertLabels.mode(this,mode));
                radio.setSingleLine(false);radio.setMinHeight(Ui.dp(this,48));
                radio.setTextColor(Desk.ink(this));
                choices.addView(radio,Desk.lp(-1,-2));
                if(mode.name().equals(restoreChoice)){radio.setChecked(true);selected=mode;restoreChoice=null;}
                radio.setOnClickListener(v->{
                    if(selected!=mode){
                        clearResult();state.setText(getString(R.string.cv_convert));
                    }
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
    private void styleChoose(boolean secondary){
        if(chooseIsSecondary==secondary)return;
        chooseIsSecondary=secondary;
        if(secondary){
            Desk.secondary(choose);
        }else{
            choose.setTextColor(new android.content.res.ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled},{}},
                    new int[]{Ui.dark(this)?0xFF8A93A6:0xFF7A8496,android.graphics.Color.WHITE}));
            android.graphics.drawable.GradientDrawable states=Ui.round(Desk.bright(this),14,this);
            states.setColor(new android.content.res.ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled},{}},
                    new int[]{Ui.dark(this)?0xFF343B4A:0xFFD5DAE3,Desk.bright(this)}));
            choose.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x40FFFFFF),states,null));
            choose.setPadding(Ui.dp(this,16),Ui.dp(this,12),Ui.dp(this,16),Ui.dp(this,12));
        }
    }
    private void bindResultCard(){
        boolean showResult=!busy&&resultUri!=null;
        resultCard.setVisibility(showResult?View.VISIBLE:View.GONE);
        if(!showResult)return;
        resultTitle.setText("✓  "+getString(resultIsFolder?R.string.cv_result_extract_title:R.string.cv_result_title));
        if(resultBytes>=0){
            String formatted=formatBytes(resultBytes);
            String exact=ConvertPolicy.exactBytes(resultBytes);
            resultSize.setText(resultIsFolder
                    ?getString(R.string.cv_result_extract_size,formatted,exact,resultItems)
                    :getString(R.string.cv_result_size,formatted,exact));
            resultSize.setVisibility(View.VISIBLE);
        }else{
            resultSize.setText("");
            resultSize.setVisibility(View.GONE);
        }
        int delta=ConvertPolicy.sizeDeltaPercent(resultSourceBytes,resultBytes);
        if(resultSourceBytes>0&&resultBytes>=0&&delta!=Integer.MIN_VALUE){
            String src=formatBytes(resultSourceBytes),dst=formatBytes(resultBytes);
            String pct=ConvertPolicy.signedPercent(delta);
            resultCompare.setText(getString(resultIsFolder?R.string.cv_result_extract_compare:R.string.cv_result_compare,src,dst,pct));
            resultCompare.setVisibility(View.VISIBLE);
        }else{
            resultCompare.setText("");
            resultCompare.setVisibility(View.GONE);
        }
        ConvertPolicy.Mode shownMode=resultMode!=null?resultMode:selected;
        String modeLabel=shownMode!=null?ConvertLabels.mode(this,shownMode):getString(resultIsFolder?R.string.cv_folder_result:R.string.cv_result_title);
        String targetLabel=resultName!=null&&!resultName.isEmpty()?resultName
                :(shownMode!=null&&!resultIsFolder?suggestedName(shownMode):getString(R.string.cv_folder_result));
        resultMeta.setText(getString(R.string.cv_result_file,targetLabel,modeLabel));
        resultFileRow.setVisibility(resultIsFolder?View.GONE:View.VISIBLE);
        openPlace.setVisibility(View.VISIBLE);
        nextTool.setVisibility(resultIsFolder?View.GONE:View.VISIBLE);
    }
    private void refresh(){
        if(summary==null)return;
        boolean idle=!busy&&picker==0&&waitingTarget==null;
        boolean has=!sources.isEmpty();
        if(!has){
            summary.setText(getString(R.string.cv_none));
        }else{
            String countText=getString(R.string.cv_selected_n,sources.size());
            if(knownSourceCount>0){
                String prefix=knownSourceCount<sources.size()?"≥ ":"";
                countText+=" · "+prefix+formatBytes(knownSourceBytes);
            }
            summary.setText(countText);
        }
        styleChoose(has);
        sourceCard.setVisibility(has?View.VISIBLE:View.GONE);
        arrange.setVisibility(idle&&!detecting&&sources.size()>1&&sourceNames.size()==sources.size()?View.VISIBLE:View.GONE);
        retry.setVisibility(idle&&!detecting&&!readErrors.isEmpty()?View.VISIBLE:View.GONE);
        clearBtn.setVisibility(idle&&!detecting&&has?View.VISIBLE:View.GONE);
        Desk.stage(steps,busy||resultUri!=null||picker==SAVE||picker==TREE||selected!=null?2:has?1:0);
        intro.setVisibility(has?View.GONE:View.VISIBLE);
        summary.setVisibility(has?View.VISIBLE:View.GONE);
        detected.setVisibility(has&&!busy?View.VISIBLE:View.GONE);
        choices.setVisibility(has&&!busy?View.VISIBLE:View.GONE);
        favorites.setVisibility(has&&idle&&!detecting&&!offered.isEmpty()?View.VISIBLE:View.GONE);
        if(favorites.getVisibility()==View.VISIBLE){
            java.util.Set<String> pins=pinned();
            int count=0;
            for(ConvertPolicy.Mode mode:offered)if(pins.contains(mode.name()))count++;
            favorites.setText(getString(R.string.cv_pinned_total,count));
        }
        outcome.setVisibility(selected!=null&&has&&!busy&&!detecting?View.VISIBLE:View.GONE);
        if(selected!=null)outcome.setText(getString(R.string.cv_outcome,ConvertLabels.mode(this,selected),sources.size(),
            selected.folder()?getString(R.string.cv_folder_result):suggestedName(selected)));
        if((busy||detecting)&&bar==null){
            LinearLayout page=(LinearLayout)state.getParent();
            bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);page.addView(bar,page.indexOfChild(state));
        }
        if(bar!=null)bar.setVisibility(busy||detecting?View.VISIBLE:View.GONE);
        if(detecting)bar.setIndeterminate(true);
        state.setVisibility(!has&&!busy&&!detecting&&getString(R.string.cv_waiting).contentEquals(state.getText())?View.GONE:View.VISIBLE);
        choose.setVisibility(busy?View.GONE:View.VISIBLE);choose.setEnabled(idle);
        convert.setEnabled(idle&&has&&!detecting&&selected!=null&&offered.contains(selected));
        convert.setVisibility(has&&!busy&&!offered.isEmpty()?View.VISIBLE:View.GONE);
        for(int i=0;i<choices.getChildCount();i++)choices.getChildAt(i).setEnabled(idle);
        cancel.setEnabled(picker==0&&busy);
        cancel.setVisibility(busy?View.VISIBLE:View.GONE);
        bindResultCard();
    }
    @Override protected void onDestroy(){
        generation++;if(prompt!=null)prompt.dismiss();
        // Request cancellation on exit; never delete ordinary SAF output files.
        AtomicBoolean token=job;if(token!=null){deleteOnCancel=true;token.set(true);}
        super.onDestroy();
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(sources.isEmpty())return;
        java.util.Set<String> stems=new java.util.HashSet<>(),exts=new java.util.HashSet<>();int collisions=0;
        for(String name:sourceNames){
            if(name==null)continue;
            String lower=name.trim().toLowerCase(java.util.Locale.ROOT);
            int i=lower.lastIndexOf('.');
            if(i>0)exts.add(lower.substring(i+1));
            if(!stems.add(i>0?lower.substring(0,i):lower))collisions++;
        }
        p.add(R.string.field_picked,sources.size());p.add(R.string.field_extension,exts.size());
        p.add(R.string.field_names,collisions);p.add(R.string.field_output,offered.size());
    }
}
