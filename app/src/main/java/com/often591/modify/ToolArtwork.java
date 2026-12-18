package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.widget.ImageView;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shared color stops and glyphs for the tool grid and Android launcher shortcuts. */
final class ToolArtwork {
    private static final String PREFIX="tool.";
    private static final String MIGRATED="toolArt.ribbon.1";
    private static final AtomicBoolean CHECKED=new AtomicBoolean();
    private ToolArtwork(){}

    static ImageView badge(Context context,ToolCatalog.Tool tool,int size){
        ImageView view=new ImageView(context);view.setTag("zoom.badge");
        GradientDrawable background=background(tool);
        background.setCornerRadius(Desk.dp(context,Math.round(size*0.28f)));
        view.setBackground(background);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImageResource(tool.icon);
        int inset=Desk.dp(context,Math.round(size*0.15f));
        view.setPadding(inset,inset,inset,inset);
        view.setImportantForAccessibility(ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }
    private static GradientDrawable background(ToolCatalog.Tool tool){
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{tool.light,tool.color,tool.deep});
    }
    static Bitmap adaptiveBitmap(Context c,ToolCatalog.Tool tool){
        // 108 design units at 2x, including Android's outer adaptive-icon bleed.
        Bitmap bitmap=Bitmap.createBitmap(216,216,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        GradientDrawable background=background(tool);
        background.setBounds(0,0,216,216);
        background.draw(canvas);
        Drawable art=c.getDrawable(tool.icon);
        if(art==null)throw new IllegalStateException("Missing tool artwork");
        art=art.mutate();
        art.setBounds(58,58,158,158);
        art.draw(canvas);
        return bitmap;
    }
    static Icon pinIcon(Context c,ToolCatalog.Tool tool){
        return Icon.createWithAdaptiveBitmap(adaptiveBitmap(c,tool));
    }
    static ToolCatalog.Tool forShortcut(String id){
        if(id==null||!id.startsWith(PREFIX))return null;
        return ToolCatalog.byName(id.substring(PREFIX.length()));
    }
    /** Android keeps cached pin art across updates. Change only our existing, enabled tool icons. */
    static void refreshOldPins(Context context){
        if(!CHECKED.compareAndSet(false,true))return;
        Context app=context.getApplicationContext();
        new Thread(()->{
            try{
                SharedPreferences prefs=app.getSharedPreferences("home",Context.MODE_PRIVATE);
                if(prefs.getBoolean(MIGRATED,false))return;
                ShortcutManager manager=app.getSystemService(ShortcutManager.class);
                if(manager==null)return;
                ArrayList<ShortcutInfo> updates=new ArrayList<>();
                for(ShortcutInfo old:manager.getPinnedShortcuts()){
                    ToolCatalog.Tool tool=forShortcut(old.getId());
                    if(tool==null||old.isImmutable()||!old.isEnabled())continue;
                    // An icon-only patch preserves the user's label, position and original Intent.
                    updates.add(new ShortcutInfo.Builder(app,old.getId()).setIcon(pinIcon(app,tool)).build());
                    if(updates.size()==3){
                        if(!manager.updateShortcuts(updates))return;
                        updates.clear();
                    }
                }
                if(!updates.isEmpty()&&!manager.updateShortcuts(updates))return;
                prefs.edit().putBoolean(MIGRATED,true).apply();
            }catch(RuntimeException ignored){
                // A locked or rate-limited launcher can be retried next time the app starts.
            }
        },"modify-pin-art").start();
    }
}
