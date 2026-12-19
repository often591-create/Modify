package com.often591.modify

import java.util.ArrayDeque

internal class AudioTimeline {
    class Point(@JvmField val at: Long, @JvmField val sample: AudioSnapshot?, @JvmField val session: Int)
    class Span(@JvmField val first: Point) {
        @JvmField var end = first.at
        @JvmField var count = 0
    }
    private val history = ArrayDeque<Point>()
    private var session = 0

    fun pause() { session++ }
    fun clear() = history.clear()
    fun add(at: Long, value: AudioSnapshot?) {
        if (history.size == 60) history.removeFirst()
        history.addLast(Point(at, value, session))
    }

    fun spans(): List<Span> {
        val result = mutableListOf<Span>()
        for (point in history) {
            val span = result.lastOrNull()?.takeIf {
                it.first.session == point.session && point.at >= it.end && point.sample?.same(it.first.sample) == true
            } ?: Span(point).also { result.add(it) }
            span.end = point.at
            span.count++
        }
        return result.asReversed()
    }
}
