package com.often591.modify;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;
import java.io.*;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Video compression (hardware encoders through Media3), GIF and still-frame export. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class VideoTools {
    static void compress(Context context,File source,File target,int shortSide,AtomicBoolean cancel,
                         ConvertEngine.Progress progress)throws IOException{
        int width,height,sourceRate;
        MediaMetadataRetriever info=new MediaMetadataRetriever();
        try{
            info.setDataSource(source.getAbsolutePath());
            width=number(info,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            height=number(info,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            int rotation=number(info,MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if(rotation==90||rotation==270){int swap=width;width=height;height=swap;}
            sourceRate=number(info,MediaMetadataRetriever.METADATA_KEY_BITRATE);
        }catch(RuntimeException e){throw new IOException("无法读取视频信息",e);}
        finally{release(info);}
        if(width<1||height<1)throw new IOException("无法读取视频尺寸");
        int shorter=Math.min(width,height),wanted=Math.min(shortSide,shorter);
        int outHeight=(int)Math.round(height*(double)wanted/shorter)/2*2;
        int bitrate=shortSide>=720?2_500_000:1_200_000;
        if(sourceRate>0)bitrate=Math.max(200_000,Math.min(bitrate,sourceRate/5*4));
        final int rate=bitrate;
        Context app=context.getApplicationContext();
        HandlerThread thread=new HandlerThread("modify-transcode");thread.start();
        Handler handler=new Handler(thread.getLooper());
        CountDownLatch done=new CountDownLatch(1);
        AtomicReference<Exception> failure=new AtomicReference<>();
        AtomicReference<Transformer> running=new AtomicReference<>();
        AtomicInteger percent=new AtomicInteger();
        try{
            handler.post(()->{
                try{
                    Transformer transformer=new Transformer.Builder(app)
                        .setLooper(thread.getLooper())
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(new DefaultEncoderFactory.Builder(app).setRequestedVideoEncoderSettings(
                            new VideoEncoderSettings.Builder().setBitrate(rate).build()).build())
                        .addListener(new Transformer.Listener(){
                            @Override public void onCompleted(Composition composition,ExportResult result){done.countDown();}
                            @Override public void onError(Composition composition,ExportResult result,ExportException error){
                                failure.set(error);done.countDown();
                            }
                        }).build();
                    EditedMediaItem item=new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                        .setEffects(new Effects(Collections.emptyList(),
                            Collections.<Effect>singletonList(Presentation.createForHeight(outHeight)))).build();
                    running.set(transformer);
                    transformer.start(item,target.getAbsolutePath());
                }catch(RuntimeException e){failure.set(e);done.countDown();}
            });
            int last=-1,idle=0;
            while(!done.await(300,TimeUnit.MILLISECONDS)){
                ExtendedConvert.check(cancel);
                handler.post(()->{
                    Transformer t=running.get();ProgressHolder holder=new ProgressHolder();
                    if(t!=null&&t.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE)percent.set(holder.progress);
                });
                int now=percent.get();
                progress.update(now*10,1000,"压缩视频");
                if(now!=last){last=now;idle=0;}else if(++idle>400)throw new IOException("视频编码器 2 分钟无进展");
            }
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();throw new InterruptedIOException("已取消转换");
        }finally{
            CountDownLatch stopped=new CountDownLatch(1);
            handler.post(()->{
                Transformer t=running.get();
                try{if(t!=null&&done.getCount()>0)t.cancel();}catch(RuntimeException ignored){}
                stopped.countDown();
            });
            try{stopped.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            thread.quitSafely();
        }
        if(failure.get()!=null)throw new IOException("这台手机的编码器无法压缩此视频："+failure.get().getMessage(),failure.get());
    }
    /** gif: first 15 s at 10 fps. Otherwise one JPEG per second (at most 300) in a ZIP. */
    static void frames(File source,File target,boolean gif,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        try(OutputStream out=ExtendedConvert.boundedOutput(target)){
            reader.setDataSource(source.getAbsolutePath());
            long millis=number(reader,MediaMetadataRetriever.METADATA_KEY_DURATION);
            if(millis<=0)throw new IOException("无法读取视频时长");
            int step=gif?100:1000,max=gif?150:300;
            int count=(int)Math.min(max,(millis+step-1)/step);
            ZipOutputStream zip=gif?null:new ZipOutputStream(out);
            GifEncoder encoder=null;int width=0,height=0;
            for(int i=0;i<count;i++){
                ExtendedConvert.check(cancel);
                Bitmap frame=reader.getFrameAtTime(i*(long)step*1000,MediaMetadataRetriever.OPTION_CLOSEST);
                if(frame==null)continue;
                if(gif){
                    if(encoder==null){
                        double scale=Math.min(1d,360d/Math.max(frame.getWidth(),frame.getHeight()));
                        width=Math.max(1,(int)(frame.getWidth()*scale));height=Math.max(1,(int)(frame.getHeight()*scale));
                        encoder=new GifEncoder(out,width,height,10);
                    }
                    Bitmap small=Bitmap.createScaledBitmap(frame,width,height,true);
                    int[] pixels=new int[width*height];small.getPixels(pixels,0,width,0,0,width,height);
                    encoder.frame(pixels);
                    if(small!=frame)small.recycle();
                }else{
                    zip.putNextEntry(new ZipEntry(String.format(Locale.ROOT,"frame-%03d.jpg",i+1)));
                    if(!frame.compress(Bitmap.CompressFormat.JPEG,90,zip))throw new IOException("图片编码器返回失败");
                    zip.closeEntry();
                }
                frame.recycle();
                progress.update(i+1,count,"导出画面");
            }
            if(gif){if(encoder==null)throw new IOException("读不到视频画面");encoder.finish();}
            else zip.finish();
        }catch(RuntimeException|OutOfMemoryError e){throw new IOException("无法读取视频画面",e);}
        finally{release(reader);}
    }
    private static int number(MediaMetadataRetriever reader,int key){
        String v=reader.extractMetadata(key);
        if(v==null)return 0;
        try{return (int)Math.min(Integer.MAX_VALUE,Long.parseLong(v));}catch(NumberFormatException e){return 0;}
    }
    private static void release(MediaMetadataRetriever reader){
        try{reader.release();}catch(IOException|RuntimeException ignored){}
    }
    private VideoTools(){}
}
