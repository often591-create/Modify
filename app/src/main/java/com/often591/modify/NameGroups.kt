package com.often591.modify

import java.text.Normalizer
import java.util.Locale

internal object NameGroups {
    @JvmStatic fun conflicts(names: List<String?>): List<List<Int>> {
        val groups = linkedMapOf<String, MutableList<Int>>()
        names.forEachIndexed { i, name ->
            if (name != null && name.any { it > ' ' }) {
                val key = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase(Locale.ROOT)
                groups.getOrPut(key) { mutableListOf() }.add(i)
            }
        }
        return groups.values.filter { it.size > 1 }
    }

    @JvmStatic fun outcome(indices: List<Int>, hashes: List<FileIntegrity.Result?>): Int {
        var last: FileIntegrity.Result? = null
        var missing = false
        for (index in indices) {
            val digest = hashes[index]
            if (digest == null) {
                missing = true
                continue
            }
            if (last != null && !last.sameContent(digest)) return 0
            last = digest
        }
        return if (missing || last == null) 2 else 1
    }
}
