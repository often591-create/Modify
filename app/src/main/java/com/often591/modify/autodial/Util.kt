package com.often591.modify.autodial

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.provider.Settings
import android.telecom.Call
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object DialerRole {
    fun isDefault(ctx: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 29) return false
        val rm = ctx.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleAvailable(RoleManager.ROLE_DIALER) && rm.isRoleHeld(RoleManager.ROLE_DIALER)
    }

    fun requestIntent(ctx: Context): Intent? {
        if (android.os.Build.VERSION.SDK_INT < 29) return null
        val rm = ctx.getSystemService(RoleManager::class.java) ?: return null
        if (!rm.isRoleAvailable(RoleManager.ROLE_DIALER)) return null
        return rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)
    }

    /** Opens the system "default apps" page so the user can pick the original phone app again. */
    fun openDefaultAppsSettings(ctx: Context) {
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in intents) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
    }
}

object CallRegistry {
    val calls = mutableListOf<Call>()
    var service: CallService? = null
    /** Calls where the user switched speaker/earpiece by hand; don't override them. */
    val manualRoute = mutableSetOf<Call>()
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun notifyChanged() { listeners.toList().forEach { it() } }

    @Suppress("DEPRECATION")
    val primary: Call?
        get() = calls.lastOrNull { it.state != Call.STATE_DISCONNECTED } ?: calls.lastOrNull()
}

object Notif {
    const val CH_INCOMING = "incoming"
    const val CH_REMINDER = "reminder"
    const val CH_ONGOING = "ongoing"
    const val ID_SERVICE = 1
    const val ID_CALL = 2
    const val ID_ALERT = 3

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val incoming = NotificationChannel(CH_INCOMING, "来电", NotificationManager.IMPORTANCE_HIGH)
        incoming.setSound(null, null) // the system plays the ringtone itself
        nm.createNotificationChannel(incoming)
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDER, "恢复原厂电话提醒", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ONGOING, "常驻状态", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun pi(ctx: Context, cls: Class<*>, req: Int): PendingIntent =
        PendingIntent.getActivity(
            ctx, req,
            Intent(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    fun restoreReminder(ctx: Context): Notification =
        Notification.Builder(ctx, CH_ONGOING)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("默认电话目前是「自动重拨」")
            .setContentText("用完了？点这里切换回原厂电话")
            .setContentIntent(pi(ctx, ReminderActivity::class.java, 10))
            .setOngoing(true)
            .build()

    fun postFullScreenReminder(ctx: Context) {
        ensureChannels(ctx)
        val p = pi(ctx, ReminderActivity::class.java, 11)
        val n = Notification.Builder(ctx, CH_REMINDER)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("⚠️ 别忘了切换回原厂电话")
            .setContentText("默认电话还是「自动重拨」，点这里恢复")
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(p)
            .setFullScreenIntent(p, true)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_ALERT, n)
    }

    fun cancelAlert(ctx: Context) =
        ctx.getSystemService(NotificationManager::class.java).cancel(ID_ALERT)

    fun showCall(ctx: Context, number: String, incoming: Boolean) {
        ensureChannels(ctx)
        val p = pi(ctx, InCallActivity::class.java, 20)
        val b = Notification.Builder(ctx, if (incoming) CH_INCOMING else CH_ONGOING)
            .setSmallIcon(
                if (incoming) android.R.drawable.sym_call_incoming
                else android.R.drawable.sym_call_outgoing
            )
            .setContentTitle(if (incoming) "来电" else "通话中")
            .setContentText(number)
            .setCategory(Notification.CATEGORY_CALL)
            .setContentIntent(p)
            .setOngoing(true)
        if (incoming) b.setFullScreenIntent(p, true)
        ctx.getSystemService(NotificationManager::class.java).notify(ID_CALL, b.build())
    }

    fun cancelCall(ctx: Context) =
        ctx.getSystemService(NotificationManager::class.java).cancel(ID_CALL)
}

object Ui {
    fun dp(ctx: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun text(ctx: Context, s: String, sp: Float = 16f, bold: Boolean = false, color: Int = Color.BLACK): TextView =
        TextView(ctx).apply {
            text = s
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 6))
        }

    fun button(ctx: Context, s: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = s
            textSize = 17f
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    fun vertical(ctx: Context, padDp: Int = 20): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(ctx, padDp)
            setPadding(p, p, p, p)
        }

    fun row(ctx: Context, vararg views: View): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            views.forEach {
                addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
}
