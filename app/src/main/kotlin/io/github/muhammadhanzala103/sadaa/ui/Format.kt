package io.github.muhammadhanzala103.sadaa.ui

import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Numbers and dates look the same in both languages, so they are always written the English way. */
object Format {
    /** 0:07, 12:34 or 1:02:03. */
    fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.ENGLISH, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.ENGLISH, "%d:%02d", s / 60, s % 60)
    }

    /** With tenths, for cutting. */
    fun exactTime(ms: Long): String = time(ms) + "." + ms / 100 % 10

    fun size(bytes: Long): String = when {
        bytes >= 100_000_000 -> String.format(Locale.ENGLISH, "%.0f MB", bytes / 1e6)
        bytes >= 1_000_000 -> String.format(Locale.ENGLISH, "%.1f MB", bytes / 1e6)
        else -> "${(bytes / 1000).coerceAtLeast(if (bytes > 0) 1 else 0)} KB"
    }

    fun bitrate(bits: Int): String = if (bits % 1000 == 0 || bits >= 100_000) "${(bits / 1000f).roundToInt()} kbit/s" else String.format(Locale.ENGLISH, "%.1f kbit/s", bits / 1000f)

    fun day(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.ENGLISH).format(Date(ms))

    fun date(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.ENGLISH).format(Date(ms))

    fun value(value: Float, unit: String): String {
        val number = when {
            value == value.roundToInt().toFloat() -> value.roundToInt().toString()
            else -> String.format(Locale.ENGLISH, "%.2f", value).trimEnd('0').trimEnd('.')
        }
        return if (unit.startsWith(":")) number + unit else "$number $unit".trim()
    }
}
