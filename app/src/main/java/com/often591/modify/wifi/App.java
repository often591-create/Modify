package com.often591.modify.wifi;

import android.app.Application;
import com.often591.modify.wifi.core.Downloader;
import com.often591.modify.wifi.data.Db;
import com.often591.modify.wifi.data.LegacyImport;
import com.often591.modify.wifi.service.Notify;

public class App extends Application {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.often591.modify.wifi.data.Lang.wrap(base));
    }

    @Override public void onCreate() {
        super.onCreate();
        com.often591.modify.wifi.data.CrashLog.install(this);
        Notify.channels(this);
        Downloader.agent = "WiFiAnalyzer/" + BuildConfig.VERSION_NAME;
        new Thread(() -> {
            Db.initialize(this);
            LegacyImport.run(this);
        }, "startup").start();
    }
}
