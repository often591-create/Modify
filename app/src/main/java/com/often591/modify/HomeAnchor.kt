package com.often591.modify

import kotlin.math.abs
import kotlin.math.roundToInt

/** Restore a visible card even when the column count or font scale changes. */
internal class HomeAnchor {
    private var score = Int.MAX_VALUE
    @JvmField var tool: String? = null
    @JvmField var fraction = 0f

    fun consider(name: String, top: Int, bottom: Int, height: Int) {
        if (height <= 0 || bottom <= 0 || top >= height || bottom <= top) return
        val distance = abs(top) + if (top < 0 || bottom > height) height else 0
        if (distance >= score) return
        score = distance
        tool = name
        fraction = top.toFloat() / height
    }

    companion object {
        @JvmStatic fun target(top: Int, height: Int, viewport: Int, fraction: Float, fallback: Int): Int {
            if (top < 0 || height <= 0 || viewport <= 0 || !fraction.isFinite()) return fallback.coerceAtLeast(0)
            val offset = (fraction * viewport).roundToInt().coerceIn(1 - height, (viewport - height).coerceAtLeast(0))
            return (top - offset).coerceAtLeast(0)
        }

        @JvmStatic fun cursor(text: String, index: Int) = when {
            index !in 0..text.length -> text.length
            index in 1 until text.length && Character.isSurrogatePair(text[index - 1], text[index]) -> index - 1
            else -> index
        }
    }
}
