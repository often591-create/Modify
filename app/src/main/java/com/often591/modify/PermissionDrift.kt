package com.often591.modify

import java.util.EnumMap

internal class PermissionDrift {
    class Entry(@JvmField val before: AccessPolicy.Row?, @JvmField val now: AccessPolicy.Row?) {
        @JvmField val indices = mutableListOf<Int>()
        fun identity() = now ?: before
    }
    @JvmField val groups = EnumMap<AccessPolicy.Delta, MutableList<Entry>>(AccessPolicy.Delta::class.java)

    fun add(before: AccessPolicy.Row?, now: AccessPolicy.Row?, tracking: Boolean, filter: Int) {
        if (!tracking) return
        val entries = EnumMap<AccessPolicy.Delta, Entry>(AccessPolicy.Delta::class.java)
        for (i in AccessPolicy.NAMES.indices) {
            if (filter >= 0 && filter != i) continue
            val kind = AccessPolicy.delta(before, now, i, true)
            if (kind == AccessPolicy.Delta.NONE) continue
            entries.getOrPut(kind) {
                Entry(before, now).also { groups.getOrPut(kind) { mutableListOf() }.add(it) }
            }.indices.add(i)
        }
    }
}
