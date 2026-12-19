package com.often591.modify

internal object FileWindow {
    const val DAY = 86_400_000L
    @JvmStatic fun matches(timestamp: Long, now: Long, window: Int): Boolean {
        if (window == 0) return true
        if (timestamp !in 1..now) return window == 5
        val age = now - timestamp
        return when (window) {
            1 -> age < DAY
            2 -> age < 7 * DAY
            3 -> age < 30 * DAY
            4 -> age >= 30 * DAY
            else -> false
        }
    }

    @JvmStatic fun compare(a: Long, b: Long, now: Long, newest: Boolean): Int {
        val x = a in 1..now
        val y = b in 1..now
        if (!x || !y) return y.compareTo(x)
        return if (newest) b.compareTo(a) else a.compareTo(b)
    }
}
