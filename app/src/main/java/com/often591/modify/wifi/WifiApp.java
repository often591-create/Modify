package com.often591.modify.wifi;

import android.app.Application;
import com.often591.modify.BuildConfig;
import com.often591.modify.wifi.core.Downloader;
import com.often591.modify.wifi.data.CrashLog;
import com.often591.modify.wifi.data.LegacyImport;
import com.often591.modify.wifi.service.Notify;

/** Start-up work of the Wi-Fi analysis part (it used to be the application class of the stand-alone app). */
public final class WifiApp {
    private WifiApp() { }

    public static void init(Application app) {
        CrashLog.install(app);
        Notify.channels(app);
        Downloader.agent = "Modify-WiFi/" + BuildConfig.VERSION_NAME;
        new Thread(() -> {
            // SQLiteOpenHelper opens and upgrades on demand. Never create a database
            // or write migration preferences on a fresh, unrelated tool launch.
            java.io.File root=app.getFilesDir();
            for(String name:new String[]{"logs","cell1","cell2","alerts.txt"}){
                if(new java.io.File(root,name).exists()){LegacyImport.run(app);return;}
            }
            if(!app.getSharedPreferences("observe",0).getString("report","").isEmpty())LegacyImport.run(app);
        }, "wifi-startup").start();
    }
}
