package com.often591.modify

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.BatteryManager
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.often591.modify.Desk.*
import java.util.function.BiConsumer

internal object HomeStrip {
    @JvmStatic fun suggest(prefs: SharedPreferences, pro: Boolean, battery: Int, free: Long, total: Long): Module {
        Module.byName(prefs.getString("pin2", null))?.takeIf { pro || !it.advanced }?.let { return it }
        if (pro && battery in 0..17) return Module.MONITOR
        if (total > 0 && free < total / 10) return Module.WORKBENCH

        fun names(key: String) = prefs.getString(key, null).orEmpty().splitToSequence(',')
        val stars = prefs.getStringSet("stars", null).orEmpty()
        val recent = if (prefs.getBoolean("remember", true)) names("recent") else emptySequence()
        return (names("pinOrder").filter { it in stars } + recent)
            .mapNotNull { Module.byName(it) }.firstOrNull { pro || !it.advanced } ?: Module.CONVERT
    }

    @JvmStatic fun next(prefs:SharedPreferences):Module? {
        if(!prefs.getBoolean("remember",true))return null
        val last=Module.byName(prefs.getString("recent","").orEmpty().substringBefore(','))
        return when(last){
            Module.DOWNLOAD->Module.INTEGRITY
            Module.PHOTO_GRADE->Module.CONVERT
            Module.CONVERT, Module.INSTALL->Module.WORKBENCH
            Module.NETWORK->Module.DOWNLOAD
            else->null
        }
    }

    @JvmStatic fun fill(a: MainActivity, box: LinearLayout, prefs: SharedPreferences, pro: Boolean, simple:Boolean,
                        launch: BiConsumer<Module, View>) {
        if (box.getChildAt(0)?.hasTransientState() == true) return
        var hint=R.string.studio_smart
        val tool = Module.byName(prefs.getString("pin2", null))?.takeIf { pro || !it.advanced } ?: run {
            val battery = if (pro) a.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 else -1
            val disk = StatFs(a.filesDir.path)
            val free=disk.availableBytes
            val total=disk.totalBytes
            val candidate=if(simple)next(prefs) else null
            when {
                pro && battery in 0..17 -> Module.MONITOR
                total>0 && free<total/10 -> {
                    hint=R.string.home_space
                    Module.WORKBENCH
                }
                candidate!=null -> {
                    hint=R.string.home_next
                    candidate
                }
                else -> suggest(prefs,pro,battery,free,total)
            }
        }
        val pinned = prefs.getString("pin2", null) == tool.name
        if(pinned)hint=R.string.studio_pinned
        val key = tool.name + hint + pro + simple
        if (box.childCount > 0 && box.tag == key) return
        box.removeAllViews()
        box.tag = key
        val row = line(a, true)
        box.addView(row, lp(-1, -2))
        gap(box, 10)
        val quick = line(a, true)
        surface(quick, tint(a), 17, false)
        pad(quick, 10, 10)
        quick.tag = "suggest.${tool.name}"
        quick.setOnClickListener { launch.accept(tool, it) }
        Motion.press(quick)
        quick.addView(ToolArtwork.badge(a, tool, 32), lp(dp(a, 32), dp(a, 32)))
        gap(quick, 9)
        val labels = line(a, false)
        labels.addView(label(a, if(hint==R.string.home_space)a.getString(R.string.home_space,10) else a.getString(hint), 12, blue(a), false))
        labels.addView(single(label(a, a.getString(tool.title), 15, ink(a), true)))
        quick.addView(labels, flex())
        row.addView(quick, flex())
        if (simple) return
        gap(row, 8)
        val hub = label(a, a.getString(R.string.studio_studio) + "  ›", 15, Color.WHITE, true)
        surface(hub, bright(a), 17, false)
        hub.tag = "studio.open"
        hub.gravity = Gravity.CENTER
        hub.minHeight = dp(a, 58)
        pad(hub, 8, 10)
        Motion.press(hub)
        hub.setOnClickListener { a.startActivityForResult(Intent(a, StudioActivity::class.java), 2000) }
        row.addView(hub, LinearLayout.LayoutParams(0, -1, .8f))
    }
}
