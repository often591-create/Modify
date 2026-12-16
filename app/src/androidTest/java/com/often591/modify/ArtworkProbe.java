package com.often591.modify;

import static org.junit.Assert.*;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Inspect the installed resources through Android's own vector and launcher rendering pipeline. */
final class ArtworkProbe {
    private ArtworkProbe(){}
    private static Bitmap render(Drawable drawable,int size){
        assertNotNull(drawable);
        Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        drawable.setBounds(0,0,size,size);
        drawable.draw(new Canvas(bitmap));
        return bitmap;
    }
    private static void safeLayer(Drawable layer){
        Bitmap b=render(layer,216);
        int count=0;
        for(int y=0;y<216;y++)for(int x=0;x<216;x++){
            if(Color.alpha(b.getPixel(x,y))<128)continue;
            count++;
            double dx=x+0.5-108,dy=y+0.5-108;
            assertTrue("Mark outside the adaptive safe circle",dx*dx+dy*dy<=66*66);
        }
        assertTrue("Foreground is unexpectedly small",count>3600);
        b.recycle();
    }
    static void verify(Context app)throws Exception{
        Drawable installed=app.getPackageManager().getApplicationIcon(app.getPackageName());
        assertTrue(installed instanceof AdaptiveIconDrawable);
        AdaptiveIconDrawable adaptive=(AdaptiveIconDrawable)installed;
        safeLayer(adaptive.getForeground());
        if(Build.VERSION.SDK_INT>=33)safeLayer(adaptive.getMonochrome());
        Bitmap base=render(adaptive.getBackground(),216);
        for(int y:new int[]{2,108,213})for(int x:new int[]{2,108,213})assertEquals(255,Color.alpha(base.getPixel(x,y)));
        base.recycle();
        assertNull(ToolArtwork.forShortcut(null));
        assertNull(ToolArtwork.forShortcut("foreign.INSTALL"));
        assertNull(ToolArtwork.forShortcut("tool.UNKNOWN"));
        Set<Integer> fingerprints=new HashSet<>();
        Set<Integer> masks=new HashSet<>();
        for(ToolCatalog.Tool tool:ToolCatalog.ALL){
            assertSame(tool,ToolArtwork.forShortcut("tool."+tool.module.name()));
            Bitmap glyph=render(app.getDrawable(tool.icon),72);
            int[] pixels=new int[72*72];
            glyph.getPixels(pixels,0,72,0,0,72,72);
            int painted=0;
            for(int i=0;i<pixels.length;i++){
                pixels[i]=Color.alpha(pixels[i]);
                if(pixels[i]>48)painted++;
            }
            assertTrue(tool.module.name(),painted>320&&painted<4100);
            assertTrue("Repeated glyph "+tool.module,masks.add(Arrays.hashCode(pixels)));
            glyph.recycle();
            Bitmap pin=render(ToolArtwork.pinIcon(app,tool).loadDrawable(app),72);
            pin.getPixels(pixels,0,72,0,0,72,72);
            assertTrue("Repeated pin "+tool.module,fingerprints.add(Arrays.hashCode(pixels)));
            pin.recycle();
        }
    }
    static void capture(Context app,File dir)throws IOException{
        Drawable launcher=app.getDrawable(R.mipmap.ic_launcher);
        save(render(launcher,648),new File(dir,"Modify-icon.png"));
        int unit=236,side=174,margin=(unit-side)/2,cols=5;
        int rows=(ToolCatalog.ALL.length+cols)/cols;
        Bitmap gallery=Bitmap.createBitmap(cols*unit,rows*unit,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(gallery);canvas.drawColor(0xfff1f4fa);
        for(int i=0;i<=ToolCatalog.ALL.length;i++){
            Drawable icon=i==0?launcher:ToolArtwork.pinIcon(app,ToolCatalog.ALL[i-1]).loadDrawable(app);
            assertNotNull(icon);
            int x=unit*(i%cols)+margin,y=unit*(i/cols)+margin;
            icon.setBounds(x,y,x+side,y+side);icon.draw(canvas);
        }
        save(gallery,new File(dir,"Modify-tools.png"));
    }
    private static void save(Bitmap image,File file)throws IOException{
        try(FileOutputStream output=new FileOutputStream(file)){
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,output));
        }finally{image.recycle();}
    }
}
