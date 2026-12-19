package com.often591.modify

internal object RowComparison {
    private const val LIMIT = 8192

    @JvmStatic fun report(labels: List<String>, a: Int, b: Int, same: String, limit: String): String {
        val left = labels[a]
        val right = labels[b]
        val header = "A #${a + 1}   ·   B #${b + 1}\n\n"
        if (left == right) return header + same
        if (left.length > LIMIT || right.length > LIMIT) return header + limit
        val x = left.split('\n')
        val y = right.split('\n')
        if (x.size > 300 || y.size > 300) return header + limit
        val diff = OrderedDiff(x.toTypedArray(), y.toTypedArray())
        return buildString {
            append(header).append("− ${diff.removed}   + ${diff.added}\n")
            for (row in diff.edits) append('\n').append(row)
        }
    }
}
