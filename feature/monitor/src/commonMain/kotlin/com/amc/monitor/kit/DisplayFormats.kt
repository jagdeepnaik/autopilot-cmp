package com.amc.monitor.kit

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

// How the app writes dates, durations, counts and sizes, matching the website: Indian/British date order, no needless
// decimals, and nothing shown for a value the server did not send.

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** `2026-12-01` or `2026-12-01T00:00:00.000Z` ➜ `1 Dec 2026`. Null when the text is not a date. */
fun formatDate(iso: String?): String? {
    val match = iso?.trim()?.let { Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(it) } ?: return null
    val (year, month, day) = match.destructured
    val monthName = MONTHS.getOrNull(month.toInt() - 1) ?: return null
    return "${day.toInt()} $monthName $year"
}

/** `2026-12-01` ➜ `1 Dec`: a day on a chart axis. Null when the text is not a date. */
fun formatShortDay(iso: String?): String? = formatDate(iso)?.substringBeforeLast(' ')

/**
 * A server timestamp (`2026-11-24T08:35:00.000Z`) in [zone], the device's by default: `24 Nov 2026, 2:05 pm`.
 * Null when the text is not a timestamp.
 */
fun formatDateTime(iso: String?, zone: TimeZone = TimeZone.currentSystemDefault()): String? {
    val instant = iso?.trim()?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val local = instant.toLocalDateTime(zone)
    val hour = local.hour % 12
    val minute = local.minute.toString().padStart(2, '0')
    val half = if (local.hour < 12) "am" else "pm"
    return "${local.day} ${MONTHS[local.month.ordinal]} ${local.year}, ${if (hour == 0) 12 else hour}:$minute $half"
}

/**
 * A server timestamp as a time of day in [zone]: `2:05 pm`, or `tomorrow, 2:05 pm` when it falls on the day after
 * [nowMillis]'s (a start set for later is at most a day ahead). Null when the text is not a timestamp.
 */
fun formatClockTime(iso: String?, nowMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String? {
    val local = iso?.trim()?.let { runCatching { Instant.parse(it) }.getOrNull() }?.toLocalDateTime(zone) ?: return null
    val hour = local.hour % 12
    val time = "${if (hour == 0) 12 else hour}:${local.minute.toString().padStart(
        2,
        '0',
    )} ${if (local.hour < 12) "am" else "pm"}"
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone).date
    return if (local.date > today) "tomorrow, $time" else time
}

/** `2530000` ms ➜ `42 min 10 s`; `3_700_000` ➜ `1 h 1 min`; under a second ➜ `0 s`. Null for no value. */
fun formatDurationMillis(millis: Long?): String? {
    if (millis == null || millis < 0) return null
    val seconds = millis / 1000
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return when {
        hours > 0 -> "$hours h $minutes min"
        minutes > 0 -> "$minutes min $rest s"
        else -> "$rest s"
    }
}

/** `1234567` ➜ `12,34,567` (Indian digit grouping, as the website shows counts). */
fun formatCount(value: Long): String {
    val negative = value < 0
    val whole = kotlin.math.abs(value).toString()
    val grouped = if (whole.length <= 3) {
        whole
    } else {
        val last = whole.takeLast(3)
        val rest = whole.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
        "$rest,$last"
    }
    return if (negative) "-$grouped" else grouped
}
