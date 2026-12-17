package com.often591.modify;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class PhotoGradeDeviceTest {
    @Test public void pixelContrastUsesOnlyOpaqueSamples(){
        assertEquals("21.00:1",PixelScope.ratio(0xff000000,0xffffffff));
        assertEquals("1.00:1",PixelScope.ratio(0xff808080,0xff808080));
        assertEquals("—",PixelScope.ratio(0,0xffffffff));
    }
    @Test public void lumaAndChannelThresholdsAreIndependent(){
        ToneBins data=new ToneBins(new int[]{Color.RED,Color.BLACK,Color.WHITE,Color.TRANSPARENT});
        assertEquals(3,data.pixels);
        assertEquals(54,data.percentile(0,50));assertEquals(255,data.percentile(1,50));
        assertEquals(0,data.percentile(2,50));
    }
    @Test public void advancedControlsRenderWithoutChangingSource(){
        Bitmap in=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        Bitmap out=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        try{
            in.eraseColor(Color.rgb(100,100,100));
            android.graphics.Paint paint=new android.graphics.Paint();
            paint.setColorFilter(PhotoGrade.filter(PhotoGrade.Preset.ORIGINAL,100,0,100,100,100,0));
            new android.graphics.Canvas(out).drawBitmap(in,0,0,paint);
            assertEquals(Color.rgb(125,100,75),out.getPixel(0,0));
            assertEquals(Color.rgb(100,100,100),in.getPixel(0,0));
        }finally{in.recycle();out.recycle();}
    }
    @Test public void zeroStrengthAndBrightnessUseOriginalPixels(){
        Bitmap in=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        Bitmap out=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        try{
            in.eraseColor(Color.rgb(40,80,120));
            android.graphics.Paint paint=new android.graphics.Paint();
            paint.setColorFilter(PhotoGrade.filter(PhotoGrade.Preset.MONO,0,12,100));
            new android.graphics.Canvas(out).drawBitmap(in,0,0,paint);
            assertEquals(Color.rgb(52,92,132),out.getPixel(0,0));
            assertEquals(Color.rgb(40,80,120),in.getPixel(0,0));
        }finally{in.recycle();out.recycle();}
    }
    @Test public void colorAndOrientation() {
        Bitmap source=Bitmap.createBitmap(2,1,Bitmap.Config.ARGB_8888);
        source.setPixel(0,0,Color.rgb(100,100,100));
        source.setPixel(1,0,Color.BLUE);
        Bitmap warm=PhotoGrade.render(source,PhotoGrade.Preset.WARM,1);
        Bitmap cool=PhotoGrade.render(source,PhotoGrade.Preset.COOL,1);
        Bitmap mono=PhotoGrade.render(source,PhotoGrade.Preset.MONO,1);
        Bitmap rotated=PhotoGrade.render(source,PhotoGrade.Preset.ORIGINAL,6);
        try {
            assertTrue(Color.red(warm.getPixel(0,0))>Color.blue(warm.getPixel(0,0)));
            assertTrue(Color.blue(cool.getPixel(0,0))>Color.red(cool.getPixel(0,0)));
            int gray=mono.getPixel(1,0);
            assertEquals(Color.red(gray),Color.green(gray));
            assertEquals(Color.green(gray),Color.blue(gray));
            assertEquals(1,rotated.getWidth()); assertEquals(2,rotated.getHeight());
            assertEquals(source.getPixel(0,0),rotated.getPixel(0,0));
            assertEquals(Color.BLUE,rotated.getPixel(0,1));
            assertEquals(Color.rgb(100,100,100),source.getPixel(0,0));
        } finally { warm.recycle(); cool.recycle(); mono.recycle(); rotated.recycle(); source.recycle(); }
    }
    @Test public void pngRoundTripAndInvalidInput() throws Exception {
        Bitmap source=Bitmap.createBitmap(3,2,Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.argb(128,80,120,160));
        ByteArrayOutputStream png=new ByteArrayOutputStream();
        assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,png));
        Bitmap result=PhotoGrade.edit(PhotoGrade.read(new ByteArrayInputStream(png.toByteArray())),PhotoGrade.Preset.ORIGINAL);
        try {
            assertEquals(3,result.getWidth()); assertEquals(2,result.getHeight());
            assertEquals(128,Color.alpha(result.getPixel(0,0)));
        } finally { source.recycle(); result.recycle(); }
        try { PhotoGrade.edit(new byte[]{1,2,3},PhotoGrade.Preset.ORIGINAL); fail("invalid accepted"); }
        catch (IOException expected) { }
        InputStream unlimited=new InputStream() {
            @Override public int read() { return 0; }
            @Override public int read(byte[] b,int off,int len) { return len; }
        };
        try { PhotoGrade.read(unlimited); fail("unbounded input accepted"); }
        catch (IOException expected) { }
    }
}
