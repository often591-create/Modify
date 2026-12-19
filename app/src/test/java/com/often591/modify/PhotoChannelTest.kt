package com.often591.modify

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoChannelTest {
    @Test fun percentileUsesWideArithmetic() {
        val bins = ToneBins(intArrayOf())
        bins.pixels = 30_000_000
        bins.values[0][20] = 28_500_000
        bins.values[0][220] = 1_500_000
        assertEquals(20, bins.percentile(0, 95))
        assertEquals(220, bins.percentile(0, 96))
        assertEquals(220, bins.percentile(0, 100))
    }

    @Test fun luminanceUsesTheSameRoundingAsClipMap() {
        val bins = ToneBins(intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), 0))
        assertEquals(3, bins.pixels)
        for (level in intArrayOf(54, 182, 19)) assertEquals(1, bins.values[0][level])
    }
}
