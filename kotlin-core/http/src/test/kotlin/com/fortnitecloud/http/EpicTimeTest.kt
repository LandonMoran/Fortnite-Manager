package com.fortnitecloud.http

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.TimeZone

class EpicTimeTest {

    @Test
    fun an_epoch_millis_is_formatted_in_the_phones_zone() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val millis = 1_700_000_000_000L
            assertEquals("22:13:20", EpicTime.formatHourMinuteSecond(millis))
            assertEquals("20231114-221320", EpicTime.formatBackupStamp(millis))
            assertEquals("2023-11-14 22:13:20", EpicTime.formatReadable(millis))
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun a_cloud_listing_date_is_read_with_its_fractional_seconds() {
        val previous = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            assertEquals(
                "2023-11-14 22:13:20",
                EpicTime.formatCloudDate("2023-11-14T22:13:20.123456Z")
            )
            assertEquals(
                "2023-11-14 22:13:20",
                EpicTime.formatCloudDate("2023-11-14T22:13:20.123456")
            )
            assertEquals("not a date", EpicTime.formatCloudDate("not a date"))
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}
