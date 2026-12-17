package com.often591.modify;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;

/** Independent, bounded local color grading. Never writes the source. */
final class PhotoGrade {
    enum Preset { ORIGINAL, WARM, COOL, VIVID, MONO }
    static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Cancelled");
    }
    static byte[] read(InputStream input) throws IOException {
        if (input == null) throw new IOException("Missing input");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        for (;;) {
            checkInterrupted();
            int n = input.read(buffer);
            if (n < 0) break;
            if (n == 0) throw new IOException("Input made no progress");
            if (n > PhotoGradePolicy.MAX_BYTES - bytes.size()) throw new IOException("Image too large");
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }
    static Bitmap edit(byte[] bytes, Preset preset) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > PhotoGradePolicy.MAX_BYTES)
            throw new IOException("Invalid image size");
        checkInterrupted();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        boolean jpeg = "image/jpeg".equals(bounds.outMimeType);
        if (!jpeg && !"image/png".equals(bounds.outMimeType)) throw new IOException("JPEG or PNG required");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = PhotoGradePolicy.sample(bounds.outWidth, bounds.outHeight);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inScaled = false;
        int orientation = jpeg ? new ExifInterface(new ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) : 1;
        checkInterrupted();
        Bitmap source = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (source == null) throw new IOException("Decode failed");
        try {
            if (!PhotoGradePolicy.fits(source.getWidth(), source.getHeight())) throw new IOException("Decoded image too large");
            checkInterrupted();
            return render(source, preset, orientation);
        } finally { source.recycle(); }
    }
    static Bitmap render(Bitmap source, Preset preset, int orientation) {
        int w = source.getWidth(), h = source.getHeight();
        if (!PhotoGradePolicy.fits(w, h)) throw new IllegalArgumentException("Image too large");
        boolean swap = PhotoGradePolicy.swaps(orientation);
        Bitmap result = Bitmap.createBitmap(swap ? h : w, swap ? w : h, Bitmap.Config.ARGB_8888);
        try {
            Matrix matrix = new Matrix();
            matrix.setValues(PhotoGradePolicy.orientation(orientation, w, h));
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            paint.setColorFilter(filter(preset,100,0,100));
            new Canvas(result).drawBitmap(source, matrix, paint);
            return result;
        } catch (RuntimeException | Error failure) {
            result.recycle();
            throw failure;
        }
    }
    static ColorMatrixColorFilter filter(Preset preset,int strength,int light,int contrast){
        return filter(preset,strength,light,contrast,100,0,0);
    }
    static ColorMatrixColorFilter filter(Preset preset,int strength,int light,int contrast,int saturation,int warmth,int tint){
            ColorMatrix color = new ColorMatrix();
            switch (preset) {
                case WARM: color.set(new float[]{1.08f,0,0,0,4, 0,1.02f,0,0,0, 0,0,0.90f,0,0, 0,0,0,1,0}); break;
                case COOL: color.set(new float[]{0.90f,0,0,0,0, 0,1.02f,0,0,0, 0,0,1.08f,0,4, 0,0,0,1,0}); break;
                case VIVID: color.setSaturation(1.35f); break;
                case MONO: color.setSaturation(0); break;
                default: break;
            }
            float[] matrix=color.getArray();
            for(int i=0;i<20;i++){
                float identity=i%6==0?1f:0f;
                matrix[i]=identity+(matrix[i]-identity)*strength/100f;
            }
            float c=contrast/100f,offset=128*(1-c)+light;
            color.postConcat(new ColorMatrix(new float[]{c,0,0,0,offset,0,c,0,0,offset,0,0,c,0,offset,0,0,0,1,0}));
            if(saturation!=100){
                ColorMatrix chroma=new ColorMatrix();
                chroma.setSaturation(saturation/100f);color.postConcat(chroma);
            }
            if(warmth!=0||tint!=0){
                float w=warmth/400f,m=tint/500f;
                ColorMatrix balance=new ColorMatrix();
                balance.setScale(1+w+m,1-m,1-w+m,1);
                color.postConcat(balance);
            }
            return new ColorMatrixColorFilter(color);
    }
}
