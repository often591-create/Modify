package com.often591.modify.wifi.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import com.often591.modify.wifi.data.Prefs;

/** Restarts the lag monitor after a reboot or an app update, if the user had it on. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(a)) return;
        if (!Prefs.monitorOn(c) || MonitorService.running) return;
        try {
            MonitorService.start(c);
        } catch (RuntimeException ignored) {
            // The system may refuse a background start; the monitor resumes when the app is opened.
        }
    }
}
