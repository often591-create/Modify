package com.often591.modify

internal class AudioSnapshot(@JvmField val time: String, @JvmField val text: String) {
    private val blocks = if (text.isEmpty()) listOf("") else text.split("\n\n").dropLastWhile { it.isEmpty() }.sorted()
    fun same(other: AudioSnapshot?) = blocks == other?.blocks
    fun difference(other: AudioSnapshot): String {
        // Preserve duplicate devices. Set subtraction would discard every matching block.
        val remaining = blocks.toMutableList()
        other.blocks.forEach { remaining.remove(it) }
        return remaining.joinToString("\n\n")
    }
    override fun toString() = "$time\n$text"
}
