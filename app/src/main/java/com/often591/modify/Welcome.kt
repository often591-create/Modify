package com.often591.modify

import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.widget.ScrollView
import com.often591.modify.Desk.*
import java.util.function.Consumer

internal class Welcome(private val a: Activity, title: Int) {
    private val body = line(a, false)
    private val scroll = ScrollView(a).apply { addView(body) }

    init {
        pad(body, 20, 20)
        val heading = label(a, a.getString(title), 23, ink(a), true)
        if (Build.VERSION.SDK_INT >= 28) heading.isAccessibilityHeading = true
        body.addView(heading)
        gap(body, 8)
    }

    private fun choice(title: Int, image: Int, tag: String, tip: Int = 0, select: () -> Unit) {
        gap(body, 10)
        val row = line(a, true)
        row.tag = tag
        surface(row, tint(a), 18, false)
        pad(row, 14, 14)
        row.minimumHeight = dp(a, 58)
        row.addView(icon(a, image, blue(a)), lp(dp(a, 26), dp(a, 26)))
        gap(row, 12)
        val copy = line(a, false)
        copy.addView(label(a, a.getString(title), 17, ink(a), true))
        if (tip != 0) {
            gap(copy, 4)
            copy.addView(label(a, a.getString(tip), 14, Ui.muted(a), false))
        }
        row.addView(copy, flex())
        gap(row, 6)
        row.addView(label(a, "›", 21, blue(a), true))
        Motion.press(row)
        row.setOnClickListener { Motion.tap(it); select() }
        body.addView(row, lp(-1, -2))
    }

    fun mode(select: Consumer<Boolean>): AlertDialog.Builder {
        body.addView(label(a, a.getString(R.string.start_pick), 14, Ui.muted(a), false))
        choice(R.string.desk_std, R.drawable.desk_workbench, "start.normal", R.string.start_normal) { select.accept(false) }
        choice(R.string.desk_pro, R.drawable.desk_monitor, "start.pro", R.string.start_pro) { select.accept(true) }
        gap(body,12)
        Ui.text(body,a.getString(R.string.trust_intro),14)
        secondary(Ui.button(body,a.getString(R.string.trust_title)){ Trust.privacy(a) }.apply{ tag="start.privacy" })
        return AlertDialog.Builder(a).setView(scroll).setOnCancelListener { a.finish() }
    }

    fun intent(pro: Boolean, open: Consumer<Module>, guide: Runnable, back: Runnable, skip: Runnable): AlertDialog.Builder {
        for (tool in if (pro) PROFESSIONAL else DAILY) {
            choice(tool.title, tool.icon, "start.${tool.name}") { open.accept(tool) }
        }
        secondary(Ui.button(body, a.getString(R.string.start_steps)) { guide.run() })
        return AlertDialog.Builder(a).setView(scroll)
            .setNegativeButton(R.string.start_back) { _, _ -> back.run() }
            .setPositiveButton(R.string.start_later) { _, _ -> skip.run() }
            .setOnCancelListener { skip.run() }
    }

    companion object {
        @JvmField val DAILY = arrayOf(Module.CONVERT, Module.INSTALL, Module.NETWORK, Module.DOWNLOAD, Module.TV_REMOTE, Module.WORKBENCH)
        private val PROFESSIONAL = arrayOf(Module.CAPABILITIES, Module.MONITOR, Module.ADB_HOST, Module.WORKBENCH)
    }
}
