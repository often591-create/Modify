package com.often591.modify;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Transfer an in-flight decode or export across rotation without replaying a write. */
final class PhotoDocumentJob extends Thread {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ContentResolver resolver;
    private final Bitmap image;
    private final ColorMatrixColorFilter effect;
    final Uri uri;
    final String settings;
    private PhotoGradeActivity owner;
    private boolean finished,discarded;
    Bitmap decoded;
    boolean success;

    PhotoDocumentJob(PhotoGradeActivity activity,Uri uri,Bitmap image,ColorMatrixColorFilter effect,String settings){
        super("modify-photo-document");
        this.resolver=activity.getApplicationContext().getContentResolver();
        this.uri=uri;this.image=image;this.effect=effect;this.settings=settings;
        owner=activity;
    }
    void attach(PhotoGradeActivity page){owner=page;deliver();}
    void detach(PhotoGradeActivity page,boolean retain){
        if(owner!=page)return;
        owner=null;
        if(!retain){discarded=true;interrupt();deliver();}
    }
    private void deliver(){
        if(!finished)return;
        if(discarded){if(decoded!=null)decoded.recycle();}
        else if(owner!=null){owner.documentReady(this);owner=null;}
    }
    @Override public void run(){
        Bitmap result=null,rendered=null;
        boolean ok=false;
        try{
            PhotoGrade.checkInterrupted();
            if(image==null){
                try(InputStream input=resolver.openInputStream(uri)){
                    if(input==null)throw new IOException();
                    result=PhotoGrade.edit(PhotoGrade.read(input),PhotoGrade.Preset.ORIGINAL);
                    if(result==null)throw new IOException();
                }
            }else{
                rendered=Bitmap.createBitmap(image.getWidth(),image.getHeight(),Bitmap.Config.ARGB_8888);
                Paint paint=new Paint();paint.setColorFilter(effect);
                new Canvas(rendered).drawBitmap(image,0f,0f,paint);
                PhotoGrade.checkInterrupted();
                try(OutputStream output=resolver.openOutputStream(uri,"wt")){
                    if(output==null||!rendered.compress(Bitmap.CompressFormat.PNG,100,output))throw new IOException();
                    output.flush();
                }
            }
            PhotoGrade.checkInterrupted();
            ok=true;
        }catch(Exception|OutOfMemoryError unavailable){
            if(result!=null)result.recycle();
            result=null;
        }finally{if(rendered!=null)rendered.recycle();}
        Bitmap output=result;
        boolean completed=ok;
        main.post(()->{decoded=output;success=completed;finished=true;deliver();});
    }
}
