package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** One-page offline converter: choose, pick a target, and watch a cancellable progress bar. */
public final class ConvertActivity extends Activity {
    private static final int PICK=71,SAVE=72;
    private final ArrayList<Uri> sources=new ArrayList<>();
    private Spinner modes;
    private TextView state,summary;
    private ProgressBar bar;
    private Button choose,convert,cancel;
    private volatile AtomicBoolean job;
    private ConvertPolicy.Mode pending;
    private boolean busy;
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);setTitle("文件转换");
        LinearLayout page=Ui.page(this);
        Ui.text(page,"文件转换 · 完全离线",23);
        Ui.text(page,"选择文件 → 选择输出格式 → 指定保存位置。支持图片、PDF、音频 WAV、兼容轨道 MP4／M4A、CSV／JSON、文本编码与压缩包。完全离线，不需要 Shizuku。",14);
        Ui.text(page,"单次最多 32 个文件、总输入 1 GiB。PDF 最多 100 页；图片自动限制解码像素。MP4／M4A 只重新封装兼容轨道，不是任意视频编码转换。",13);
        String[] titles=new String[ConvertPolicy.Mode.values().length];
        for(int i=0;i<titles.length;i++)titles[i]=ConvertPolicy.Mode.values()[i].label;
        modes=new Spinner(this);
        modes.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,titles));page.addView(modes);
        choose=Ui.button(page,"1. 选择文件（支持多选）",v -> pick());
        summary=Ui.text(page,"尚未选择文件",14);
        convert=Ui.button(page,"2. 选择保存位置并转换",v -> save());
        cancel=Ui.button(page,"停止转换",v->{AtomicBoolean current=job;if(current!=null)current.set(true);state.setText("已请求停止，正在结束本次转换…");});
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);page.addView(bar);
        state=Ui.text(page,"等待选择文件",14);state.setTextIsSelectable(true);
        Ui.text(page,"转换在本机完成。请保持此页面开启；取消或失败时，Android 文件选择器创建的目标可能保留不完整内容，需要自行删除。",13);
        if(saved!=null){
            ArrayList<String> uris=saved.getStringArrayList("uris");
            if(uris!=null)for(String uri:uris)sources.add(Uri.parse(uri));
            modes.setSelection(saved.getInt("mode",0));
        }
        if(saved==null)receiveSafely(getIntent());
        refresh();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);receiveSafely(intent);
    }
    private void receiveSafely(Intent intent){
        try{receive(intent);}catch(RuntimeException e){state.setText("无法读取分享内容：格式无效");}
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
            state.setText("只接受 Android 分享或文档选择器授权的文件");return;
        }
        if(found.size()>ConvertPolicy.MAX_IMAGES){state.setText("一次最多选择 32 个文件");return;}
        sources.clear();sources.addAll(found);
        if(intent.getType()!=null&&intent.getType().equals("application/pdf"))
            modes.setSelection(ConvertPolicy.Mode.PDF_PNG.ordinal());
        else if(intent.getType()!=null&&(intent.getType().startsWith("audio/")||intent.getType().startsWith("video/")))modes.setSelection(ConvertPolicy.Mode.AUDIO_WAV.ordinal());
        else if(intent.getType()!=null&&intent.getType().equals("text/csv"))modes.setSelection(ConvertPolicy.Mode.CSV_JSON.ordinal());
        else if(intent.getType()!=null&&intent.getType().equals("application/json"))modes.setSelection(ConvertPolicy.Mode.JSON_CSV.ordinal());
        else if(found.size()>1)modes.setSelection(ConvertPolicy.Mode.FILE_ZIP.ordinal());
        state.setText("已接收外部文件，选择转换格式和保存位置");
        refresh();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        ArrayList<String> values=new ArrayList<>();for(Uri uri:sources)values.add(uri.toString());
        state.putStringArrayList("uris",values);state.putInt("mode",modes.getSelectedItemPosition());
        super.onSaveInstanceState(state);
    }
    private void pick(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(intent,PICK);}catch(RuntimeException e){state.setText("无法打开文件选择器："+e.getMessage());}
    }
    private void save(){
        try{pending=ConvertPolicy.Mode.fromIndex(modes.getSelectedItemPosition());
            ConvertPolicy.validate(pending,sources.size());
        }catch(IllegalArgumentException e){state.setText(e.getMessage());return;}
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(pending.mime).putExtra(Intent.EXTRA_TITLE,ConvertPolicy.filename(pending,sources.size()));
        try{startActivityForResult(intent,SAVE);}catch(RuntimeException e){state.setText("无法打开保存位置："+e.getMessage());}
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
            if(sources.size()>ConvertPolicy.MAX_IMAGES){sources.clear();state.setText("一次最多选择 32 个文件");}
            else state.setText("文件已选好，请选择转换格式和保存位置");
            refresh();
        }else if(request==SAVE&&pending!=null&&data.getData()!=null&&!busy)start(data.getData(),pending);
    }
    private void start(Uri target,ConvertPolicy.Mode mode){
        List<Uri> input=new ArrayList<>(sources);
        try{ConvertPolicy.validate(mode,input.size());}catch(IllegalArgumentException e){state.setText(e.getMessage());return;}
        AtomicBoolean token=new AtomicBoolean();job=token;busy=true;refresh();bar.setIndeterminate(true);
        state.setText("准备转换…");
        new Thread(()->{
            String error=null;
            try{
                ConvertEngine.run(getApplicationContext(),input,target,mode,token,(done,total,step)->runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()||job!=token)return;
                    bar.setIndeterminate(total<=0);
                    if(total>0)bar.setProgress((int)(done*1000d/total));
                    state.setText(step);
                }));
            }catch(Exception e){error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
            final String failure=error;
            runOnUiThread(()->{
                if(job!=token)return;
                job=null;busy=false;
                if(isDestroyed()||isFinishing())return;
                bar.setIndeterminate(false);
                state.setText(failure==null?"转换完成，已保存到指定位置。":"转换未完成："+failure+"\n目标位置可能保留不完整文件。");
                refresh();
            });
        },"modify-converter").start();
    }
    private void refresh(){
        if(summary==null)return;
        summary.setText(sources.isEmpty()?"尚未选择文件":"已选择 "+sources.size()+" 个文件");
        choose.setEnabled(!busy);convert.setEnabled(!busy&&!sources.isEmpty());modes.setEnabled(!busy);
        cancel.setVisibility(busy?View.VISIBLE:View.GONE);cancel.setEnabled(busy);
    }
    @Override protected void onDestroy(){
        AtomicBoolean token=job;if(token!=null)token.set(true);
        super.onDestroy();
    }
}
