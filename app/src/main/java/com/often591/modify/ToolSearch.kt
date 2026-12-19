package com.often591.modify

import java.text.Normalizer
import java.util.Locale

internal object ToolSearch {
    private val whitespace = Regex("\\s+")
    private fun normalized(value: String?) = Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)

    @JvmStatic fun key(value: String?) = buildString {
        val text = normalized(value).lowercase(Locale.ROOT)
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            if (Character.isLetterOrDigit(code)) appendCodePoint(code)
            i += Character.charCount(code)
        }
    }

    @JvmStatic fun terms(query: String?) = normalized(query).split(whitespace)
        .map(::key).filter(String::isNotEmpty).toTypedArray()

    @JvmStatic fun matches(text: String, terms: Array<String>) =
        terms.isNotEmpty() && terms.all { it in text }

    @JvmStatic fun priority(query: String, title: String, alias: String, id: String, terms: Array<String>) = when {
        query.isEmpty() -> 0
        query == alias -> 6
        query == title || query == id -> 5
        alias.startsWith(query) || title.startsWith(query) -> 4
        matches(title, terms) || matches(alias, terms) -> 3
        matches(id, terms) -> 2
        else -> 1
    }

    @JvmStatic fun promote(all: String?, item: String?, limit: Int): String {
        if (limit < 1 || item.isNullOrEmpty()) return ""
        return (sequenceOf(item) + all.orEmpty().splitToSequence(','))
            .filter(String::isNotEmpty).distinct().take(limit).joinToString(",")
    }
}
