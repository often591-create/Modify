package com.often591.modify

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.widget.ScrollView
import com.often591.modify.Desk.*
import java.util.Collections

/** Edits stay in memory until the user confirms them. */
internal class HomeShortcuts(private val a: Activity, prefs: SharedPreferences) {
    private val draft = read(prefs)
    private var count = prefs.getInt("dailyCount",draft.size).coerceIn(1,draft.size)
    private val rows = line(a, false)
    private var picker: AlertDialog? = null

    fun edit(prefs: SharedPreferences, changed: Runnable): AlertDialog.Builder {
        val scroll = ScrollView(a).apply { addView(rows) }
        pad(rows, 18, 6)
        draw()
        return AlertDialog.Builder(a).setTitle(R.string.start_shortcuts).setView(scroll)
            .setOnDismissListener { picker?.dismiss() }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.edit().putInt("dailyCount",count).putString(KEY, draft.joinToString(",") { it.name }).apply()
                changed.run()
            }
    }

    private fun draw() {
        rows.removeAllViews()
        Ui.text(rows, a.getString(R.string.start_which), 14)
        secondary(Ui.button(rows,a.getString(R.string.home_layouts)) {
            val labels=intArrayOf(R.string.home_files,R.string.home_devices,R.string.home_media)
            picker=AlertDialog.Builder(a).setTitle(R.string.home_layouts)
                .setItems(labels.map{a.getString(it)}.toTypedArray()){_,i->
                    draft.clear()
                    draft.addAll(layout(i))
                    count=draft.size
                    draw()
                }.setNegativeButton(android.R.string.cancel,null).show()
        })
        val countLabel = Ui.text(rows, a.getString(R.string.daily_count,count), 15)
        rows.addView(android.widget.SeekBar(a).apply {
            contentDescription = a.getString(R.string.start_shortcuts)
            max = draft.size-1
            progress = count-1
            setOnSeekBarChangeListener(object: android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(v:android.widget.SeekBar,n:Int,user:Boolean) {
                    count=n+1
                    countLabel.text=a.getString(R.string.daily_count,count)
                    draft.indices.forEach { n->rows.findViewWithTag<android.view.View>("daily.$n")?.let { mark(it,n) } }
                }
                override fun onStartTrackingTouch(v:android.widget.SeekBar) {}
                override fun onStopTrackingTouch(v:android.widget.SeekBar) {}
            })
        })
        draft.forEachIndexed { index, tool ->
            gap(rows, 7)
            val row = line(a, true)
            surface(row, paper(a), 14, true)
            pad(row, 10, 9)
            row.addView(ToolArtwork.badge(a, tool, 34), lp(dp(a, 34), dp(a, 34)))
            gap(row, 10)
            row.addView(label(a, a.getString(tool.title), 15, ink(a), true), flex())
            row.addView(label(a, "›", 21, blue(a), true))
            row.tag = "daily.$index"
            mark(row,index)
            if(index>0){
                val up=android.widget.Button(a)
                up.text="↑"
                up.minWidth=0
                up.contentDescription=a.getString(R.string.hud_up)+" "+a.getString(tool.title)
                up.setOnClickListener { Collections.swap(draft,index,index-1);draw() }
                row.addView(up,lp(dp(a,48),dp(a,48)))
            }
            row.setOnClickListener { pick(index) }
            Motion.press(row)
            rows.addView(row, lp(-1, -2))
        }
        secondary(Ui.button(rows, a.getString(R.string.start_restore)) {
            draft.clear()
            draft.addAll(Welcome.DAILY)
            count=draft.size
            draw()
        })
    }

    private fun mark(row:android.view.View,index:Int) {
        row.alpha=if(index<count)1f else .6f
        row.contentDescription=a.getString(draft[index].title)+if(index<count)"" else " · "+a.getString(R.string.home_hidden)
    }
    private fun pick(index: Int) {
        val tools = Module.ALL.filterNot { it.advanced || it == draft[index] }
        val labels = tools.map {
            val slot = draft.indexOf(it)
            a.getString(it.title) + if (slot < 0) "" else "   ⇄  ${slot + 1}"
        }
        picker = AlertDialog.Builder(a).setTitle(R.string.start_replace)
            .setItems(labels.toTypedArray()) { _, i ->
                val other = draft.indexOf(tools[i])
                if (other < 0) draft[index] = tools[i] else Collections.swap(draft, index, other)
                draw()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    companion object {
        @JvmStatic fun visible(prefs:SharedPreferences):List<Module> =
            read(prefs).take(prefs.getInt("dailyCount",Welcome.DAILY.size).coerceIn(1,Welcome.DAILY.size))
        @JvmStatic fun layout(i:Int):List<Module> {
            val priority=when(i){
                0->listOf(Module.WORKBENCH,Module.CONVERT,Module.INTEGRITY,Module.DOWNLOAD,Module.INSTALL)
                1->listOf(Module.NETWORK,Module.BLUETOOTH,Module.TV_REMOTE,Module.CLOCK)
                else->listOf(Module.PHOTO_GRADE,Module.CONVERT,Module.WORKBENCH,Module.CLOCK)
            }
            return (priority+Welcome.DAILY).distinct().filterNot { it.advanced }.take(Welcome.DAILY.size)
        }
        const val KEY = "daily22"
        @JvmStatic fun read(prefs: SharedPreferences): MutableList<Module> {
            val slots = prefs.getString(KEY, "").orEmpty().splitToSequence(',')
                .mapNotNull { Module.byName(it) }.filterNot { it.advanced }.distinct()
                .take(Welcome.DAILY.size).toMutableList()
            return if (slots.size == Welcome.DAILY.size) slots else Welcome.DAILY.toMutableList()
        }
    }
}
