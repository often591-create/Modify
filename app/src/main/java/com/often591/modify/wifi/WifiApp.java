package com.often591.modify.wifi;

import android.app.Application;
import com.often591.modify.BuildConfig;
import com.often591.modify.wifi.core.Downloader;
import com.often591.modify.wifi.data.CrashLog;
import com.often591.modify.wifi.data.Db;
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
            Db.initialize(app);
            LegacyImport.run(app);
        }, "wifi-startup").start();
    }
}
