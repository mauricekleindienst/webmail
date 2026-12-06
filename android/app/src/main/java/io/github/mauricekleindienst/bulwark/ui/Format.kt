package io.github.mauricekleindienst.bulwark.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
private val longFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** Time for today's mail, a date otherwise (like the web list). */
fun shortDate(iso: String, zone: ZoneId = ZoneId.systemDefault()): String = runCatching {
    val dt = Instant.parse(iso).atZone(zone)
    if (dt.toLocalDate() == LocalDate.now(zone)) dt.format(timeFormat) else dt.format(dateFormat)
}.getOrDefault("")

fun longDate(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(longFormat)
}.getOrDefault(iso)

fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
}
