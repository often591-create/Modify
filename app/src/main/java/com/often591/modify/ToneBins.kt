package com.often591.modify

internal class ToneBins(colors: IntArray) {
    @JvmField val values = Array(4) { IntArray(256) }
    @JvmField var pixels = 0

    init {
        for (color in colors) {
            if (!ClipMap.opaque(color)) continue
            for (channel in values.indices) values[channel][ClipMap.value(color, channel)]++
            pixels++
        }
    }

    fun percentile(channel: Int, p: Int): Int {
        var remaining = kotlin.math.ceil(pixels.toDouble() * p / 100).toLong()
        if (remaining <= 0L) return -1
        for ((index, count) in values[channel].withIndex()) {
            remaining -= count
            if (remaining <= 0L) return index
        }
        return -1
    }

    fun edge(channel: Int, begin: Int): Float {
        if (pixels == 0) return Float.NaN
        val total = (begin until begin + 6).sumOf { values[channel][it] }
        return 100f * total / pixels
    }
}
