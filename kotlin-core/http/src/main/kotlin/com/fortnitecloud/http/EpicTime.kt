package com.fortnitecloud.http

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** All dates and times in the app come from kotlinx-datetime through here. */
object EpicTime {

    /** Milliseconds since the epoch. The old code called System.currentTimeMillis(). */
    fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

    /** Seconds since the epoch, for the rotation clock. */
    fun nowSeconds(): Long = Clock.System.now().epochSeconds

    /** `HH:mm:ss`, for a session log line. */
    fun formatHourMinuteSecond(millis: Long): String {
        val local = Instant.fromEpochMilliseconds(millis)
            .toLocalDateTime(TimeZone.currentSystemDefault())
        return two(local.hour) + ":" + two(local.minute) + ":" + two(local.second)
    }

    /** `yyyyMMdd-HHmmss`, for a settings backup name. */
    fun formatBackupStamp(millis: Long): String {
        val local = Instant.fromEpochMilliseconds(millis)
            .toLocalDateTime(TimeZone.currentSystemDefault())
        return four(local.year) + two(local.monthNumber) + two(local.dayOfMonth) +
            "-" + two(local.hour) + two(local.minute) + two(local.second)
    }

    /** `yyyy-MM-dd HH:mm:ss` in the phone's own zone. */
    fun formatReadable(millis: Long): String {
        val local = Instant.fromEpochMilliseconds(millis)
            .toLocalDateTime(TimeZone.currentSystemDefault())
        return four(local.year) + "-" + two(local.monthNumber) + "-" + two(local.dayOfMonth) +
            " " + two(local.hour) + ":" + two(local.minute) + ":" + two(local.second)
    }

    /**
     * Reads one of the cloud listing's ISO date strings and renders it readably.
     * Returns the input unchanged when no known form matches.
     */
    fun formatCloudDate(text: String): String {
        val trimmed = text.trim()
        parseCloudInstant(trimmed)?.let { return formatReadable(it.toEpochMilliseconds()) }
        return text
    }

    private fun parseCloudInstant(text: String): Instant? {
        runCatching { return Instant.parse(text) }
        // The cloud listing also sends a time without the trailing Z, read in
        // the phone's own zone as the old formatter did.
        runCatching {
            val local = LocalDateTime.parse(text)
            return local.toInstant(TimeZone.currentSystemDefault())
        }
        // Older answers carry six fractional digits; Instant.parse handles up to nine.
        return null
    }

    private fun two(value: Int): String = if (value < 10) "0$value" else value.toString()

    private fun four(value: Int): String = value.toString().padStart(4, '0')
}
