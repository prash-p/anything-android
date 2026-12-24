package io.github.prashp.anything.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** How things are written for a person: sizes, dates, numbers, marked text. */
object Format {
    /** "3.4 MB": in steps of 1000, as the Files app of the system counts. */
    fun size(bytes: Long, locale: Locale = Locale.getDefault()): String {
        val units = listOf("B", "kB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 999.5 && unit < units.lastIndex) {
            value /= 1000
            unit++
        }
        val digits = if (unit == 0 || value >= 99.95) 0 else 1
        return String.format(locale, "%.${digits}f %s", value, units[unit])
    }

    fun count(number: Long, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(number)

    fun count(number: Int, locale: Locale = Locale.getDefault()): String = count(number.toLong(), locale)

    /** The time for today, the day for this year, the day and the year before that. */
    fun date(seconds: Long, now: Date = Date(), locale: Locale = Locale.getDefault()): String {
        val then = Calendar.getInstance().apply { timeInMillis = seconds * 1000 }
        val today = Calendar.getInstance().apply { time = now }
        val sameYear = then[Calendar.YEAR] == today[Calendar.YEAR]
        return when {
            sameYear && then[Calendar.DAY_OF_YEAR] == today[Calendar.DAY_OF_YEAR] ->
                DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(then.time)
            else -> DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(then.time)
        }
    }

    /** "3 ms", "0.4 ms": how long a search took. */
    fun elapsed(micros: Long, locale: Locale = Locale.getDefault()): String = when {
        micros < 1000 -> String.format(locale, "%.1f ms", micros / 1000.0)
        micros < 1_000_000 -> String.format(locale, "%d ms", micros / 1000)
        else -> String.format(locale, "%.1f s", micros / 1_000_000.0)
    }

    /** The extension of a name, for the tile next to it: at most four letters, or nothing. */
    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        // No dot, or a name that begins with its only one (".nomedia").
        if (dot <= 0) return ""
        val extension = name.substring(dot + 1)
        return if (extension.isEmpty() || extension.length > 4) "" else extension.uppercase(Locale.ROOT)
    }

    /** [text] with [ranges] of it (start and end, ascending) in [style]. */
    fun marked(text: String, ranges: List<List<Int>>, style: SpanStyle): AnnotatedString = buildAnnotatedString {
        append(text)
        for (range in ranges) {
            val start = range.getOrNull(0)?.coerceIn(0, text.length) ?: continue
            val end = range.getOrNull(1)?.coerceIn(start, text.length) ?: continue
            if (end > start) addStyle(style, start, end)
        }
    }

    /** The colour a kind of file is known by. */
    fun categoryColor(category: String, dark: Boolean): Color {
        val color = when (category) {
            "folder" -> 0xFFE3A008
            "document" -> 0xFF3B6FE0
            "pdf" -> 0xFFD93F3F
            "spreadsheet" -> 0xFF1F9D57
            "presentation" -> 0xFFE8702A
            "text" -> 0xFF5F6F85
            "code" -> 0xFF0E9AA7
            "image" -> 0xFF9150E0
            "audio" -> 0xFFD6478A
            "video" -> 0xFF5B4BE0
            "archive" -> 0xFF9A6B3A
            "ebook" -> 0xFFB7791F
            else -> 0xFF737784
        }
        val base = Color(color)
        // On a dark ground the same hue, lighter, so that it can be read.
        return if (dark) Color(
            red = base.red + (1 - base.red) * 0.45f,
            green = base.green + (1 - base.green) * 0.45f,
            blue = base.blue + (1 - base.blue) * 0.45f,
        ) else base
    }
}
