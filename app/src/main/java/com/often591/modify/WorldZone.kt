package com.often591.modify

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

internal class WorldZone(zone: TimeZone, instant: Long, display: SimpleDateFormat) {
    @JvmField val id: String = zone.id
    @JvmField val offset = zone.getOffset(instant)
    @JvmField val label: String

    init {
        display.timeZone = zone
        label = "${id.replace('_', ' ')} · ${offsetText(offset)}\n${display.format(Date(instant))}"
    }

    companion object {
        @JvmStatic fun offsetText(millis: Int): String {
            val minutes = abs(millis / 60_000)
            return String.format(Locale.ROOT, "UTC%s%02d:%02d", if (millis < 0) "-" else "+", minutes / 60, minutes % 60)
        }

        @JvmStatic fun list(instant: Long, locale: Locale, use24: Boolean): List<WorldZone> {
            val display = SimpleDateFormat(if (use24) "EEE HH:mm" else "EEE hh:mm a", locale)
            return TimeZone.getAvailableIDs().map { WorldZone(TimeZone.getTimeZone(it), instant, display) }
                .sortedWith(compareBy({ it.offset }, { it.id }))
        }
    }
}
