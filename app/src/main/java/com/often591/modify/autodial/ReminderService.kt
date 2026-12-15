package com.often591.modify.autodial

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings

/**
 * Runs while this app is the default phone app.
 * Shows the "restore original phone app" notification and, when the app is
 * swiped away from recents, pops the full-screen reminder.
 */
class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val checker = object : Runnable {
        override fun run() {
            if (!DialerRole.isDefault(this@ReminderService)) {
                stopSelf()
                return
            }
            handler.postDelayed(this, 30_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notif.ensureChannels(this)
        val n = Notif.restoreReminder(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notif.ID_SERVICE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notif.ID_SERVICE, n)
        }
        handler.removeCallbacks(checker)
        handler.postDelayed(checker, 30_000)
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (rootIntent?.component?.className == MainActivity::class.java.name && DialerRole.isDefault(this)) {
            showFullReminder(this)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(checker)
        super.onDestroy()
    }

    companion object {
        fun showFullReminder(ctx: Context) {
            if (Settings.canDrawOverlays(ctx)) {
                try {
                    ctx.startActivity(
                        Intent(ctx, ReminderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    return
                } catch (_: Exception) {
                }
            }
            Notif.postFullScreenReminder(ctx)
        }
    }
}
