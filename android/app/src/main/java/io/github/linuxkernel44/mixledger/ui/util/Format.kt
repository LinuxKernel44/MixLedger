package io.github.linuxkernel44.mixledger.ui.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "5 min ago", "3 h ago", "2 days ago", then a plain date. Mirrors the web's `ago()`. */
fun relativeTime(iso: String?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val then = parseInstant(iso) ?: return "never"
    val seconds = now.epochSecond - then.epochSecond
    return when {
        seconds < 45 -> "just now"
        seconds < 90 -> "1 min ago"
        seconds < 3_600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3_600} h ago"
        seconds < 86_400 * 2 -> "yesterday"
        seconds < 86_400 * 30 -> "${seconds / 86_400} days ago"
        else -> DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(zone).format(then)
    }
}

/** Like [relativeTime] but without "ago", for "since 3 h". */
fun shortAge(iso: String?, now: Instant = Instant.now()): String = relativeTime(iso, now).removeSuffix(" ago")

fun parseInstant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }

fun dateLabel(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String =
    parseInstant(iso)?.let { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(zone).format(it) } ?: ""

fun sizeLabel(bytes: Long?): String = when {
    bytes == null -> ""
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
    bytes >= 1_000_000 -> "${Math.round(bytes / 1e6)} MB"
    else -> "${maxOf(1, Math.round(bytes / 1e3))} KB"
}

/** 72.4 -> "1:12". */
fun clock(seconds: Double): String {
    val s = seconds.toInt().coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

fun plural(n: Int, one: String, many: String = one + "s") = if (n == 1) "$n $one" else "$n $many"
