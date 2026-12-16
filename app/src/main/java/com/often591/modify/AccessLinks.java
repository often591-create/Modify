package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.util.ArrayList;

/** Only system-owned consent screens, never a shortcut that writes a special-access setting. */
final class AccessLinks {
    private AccessLinks(){}
    static void details(Activity a,String pkg){
        try{a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",pkg,null)));}
        catch(RuntimeException e){Toast.makeText(a,a.getString(R.string.cap_17,pkg),Toast.LENGTH_SHORT).show();}
    }
    private static ArrayList<Intent> pages(String pkg){
        Uri target=Uri.fromParts("package",pkg,null);
        ArrayList<Intent> intents=new ArrayList<>();
        intents.add(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,target));
        intents.add(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,pkg));
        intents.add(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,target));
        intents.add(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,target));
        intents.add(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,target));
        intents.add(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        intents.add(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        intents.add(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        intents.add(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        if(Build.VERSION.SDK_INT>=30)intents.add(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,target));
        if(Build.VERSION.SDK_INT>=31)intents.add(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,target));
        return intents;
    }
    static void open(Activity a,String pkg,int page){
        if(!Guard.validPackage(pkg))return;
        ArrayList<Intent> options=pages(pkg);
        if(page<0||page>=options.size()){details(a,pkg);return;}
        try{a.startActivity(options.get(page));}
        catch(RuntimeException unavailable){details(a,pkg);}
    }
    static void show(Activity a,String pkg){
        if(!Guard.validPackage(pkg))return;
        String[] names=a.getResources().getStringArray(R.array.pa_links);
        ArrayList<String> labels=new ArrayList<>();
        int count=pages(pkg).size();
        for(int i=0;i<count;i++)labels.add(names[i]);
        new AlertDialog.Builder(a).setTitle(a.getString(R.string.pa_special)+"\n"+pkg)
                .setItems(labels.toArray(new String[0]),(d,w)->open(a,pkg,w)).setNegativeButton(android.R.string.cancel,null).show();
    }
}
