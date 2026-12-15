package com.often591.modify;

import android.app.Application;
import android.content.Context;

/** Runs before content providers, activities and Android services in each app process. */
public final class ModifyApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        S.init(this);
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        S.init(base);
        if (!OfficialSignature.PACKAGE.equals(base.getPackageName()))
            throw new SecurityException(OfficialSignature.DENIED);
        OfficialSignature.require(base);
    }
}
