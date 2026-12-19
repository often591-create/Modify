package com.often591.modify

/** Newly clipped samples in the selected channel. */
internal class ClipMap(before: IntArray, after: IntArray, channel: Int) {
    @JvmField val overlay: IntArray
    @JvmField var low = 0
    @JvmField var high = 0
    @JvmField var valid = 0

    init {
        require(before.size == after.size && channel in 0..3)
        overlay = IntArray(after.size) { i ->
            if (!opaque(before[i]) || !opaque(after[i])) return@IntArray 0
            valid++
            val old = value(before[i], channel)
            val new = value(after[i], channel)
            when {
                new == 0 && old > 0 -> { low++; LOW }
                new == 255 && old < 255 -> { high++; HIGH }
                else -> 0xff000000.toInt() or ((24 + value(after[i], 0) * 2 / 3) * 0x010101)
            }
        }
    }

    companion object {
        const val LOW = 0xff00bfff.toInt()
        const val HIGH = 0xffff453a.toInt()
        fun opaque(color: Int) = color ushr 24 == 255
        @JvmStatic fun value(color: Int, channel: Int): Int {
            if (channel != 0) return (color ushr ((3 - channel) * 8)) and 255
            val r = (color ushr 16) and 255
            val g = (color ushr 8) and 255
            return (54 * r + 183 * g + 19 * (color and 255) + 128) ushr 8
        }
    }
}
