package com.often591.modify

import android.app.Application
import android.content.Context
import android.os.Build
import com.often591.modify.wifi.WifiApp

class ModifyApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        S.init(base)
        if (base.packageName != OfficialSignature.PACKAGE) throw SecurityException(OfficialSignature.DENIED)
        OfficialSignature.require(base)
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(Motion())
        S.init(this)
        if (Build.VERSION.SDK_INT < 28 || packageName == Application.getProcessName()) WifiApp.init(this)
    }
}
