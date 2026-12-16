package com.often591.modify;

import android.app.Application;
import android.content.Context;

/** Runs before content providers, activities and Android services in each app process. */
public final class ModifyApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new Motion());
        S.init(this);
        // the Wi-Fi analysis part keeps its database and notification channels in the main process only
        if (android.os.Build.VERSION.SDK_INT < 28 || getPackageName().equals(Application.getProcessName()))
            com.often591.modify.wifi.WifiApp.init(this);
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        S.init(base);
        if (!OfficialSignature.PACKAGE.equals(base.getPackageName()))
            throw new SecurityException(OfficialSignature.DENIED);
        OfficialSignature.require(base);
    }
}
