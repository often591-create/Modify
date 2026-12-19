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
                prefs.edit().putString(KEY, draft.joinToString(",") { it.name }).apply()
                changed.run()
            }
    }

    private fun draw() {
        rows.removeAllViews()
        Ui.text(rows, a.getString(R.string.start_which), 14)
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
            row.setOnClickListener { pick(index) }
            Motion.press(row)
            rows.addView(row, lp(-1, -2))
        }
        secondary(Ui.button(rows, a.getString(R.string.start_restore)) {
            draft.clear()
            draft.addAll(Welcome.DAILY)
            draw()
        })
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
        const val KEY = "daily22"
        @JvmStatic fun read(prefs: SharedPreferences): MutableList<Module> {
            val slots = prefs.getString(KEY, "").orEmpty().splitToSequence(',')
                .mapNotNull { Module.byName(it) }.filterNot { it.advanced }.distinct()
                .take(Welcome.DAILY.size).toMutableList()
            return if (slots.size == Welcome.DAILY.size) slots else Welcome.DAILY.toMutableList()
        }
    }
}
