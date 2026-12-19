package com.often591.modify

class PulseTrain(intervals: IntArray) {
    @JvmField val total: Long
    @JvmField val on: Long
    @JvmField val shortest: Int
    @JvmField val longest: Int

    init {
        require(intervals.isNotEmpty())
        var sum = 0L
        var marks = 0L
        var low = Int.MAX_VALUE
        var high = 0
        intervals.forEachIndexed { i, us ->
            require(us > 0)
            sum += us
            if (i % 2 == 0) marks += us
            low = minOf(low, us)
            high = maxOf(high, us)
        }
        total = sum
        on = marks
        shortest = low
        longest = high
    }

    companion object {
        @JvmStatic fun supported(hz: Int, min: Int, max: Int) = hz > 0 && hz in min..max
    }
}
