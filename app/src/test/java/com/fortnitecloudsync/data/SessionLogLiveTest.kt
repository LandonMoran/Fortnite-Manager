package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The log is one live list, so a line written after the Log screen opened is
 * drawn and copied like every other line.
 *
 * 1.0.59: the screen promised every line and showed a snapshot taken when it
 * opened.
 */
class SessionLogLiveTest {

    @Test
    fun a_line_written_after_a_read_is_in_the_next_read() {
        SessionLog.clear()
        SessionLog.add("First")
        val first = SessionLog.lines.value
        assertEquals(1, first.size)
        SessionLog.add("Second")
        assertEquals("the live value must grow", 2, SessionLog.lines.value.size)
        assertEquals("the first read is a value, not a view", 1, first.size)
        assertNotEquals("the live value must change", first, SessionLog.lines.value)
        assertEquals("Second", SessionLog.lines.value.last().substringAfter("] "))
        SessionLog.clear()
    }

    @Test
    fun the_copy_carries_every_line_written_so_far() {
        SessionLog.clear()
        SessionLog.add("One")
        assertEquals(1, SessionLog.text().lines().size)
        SessionLog.add("Two")
        assertEquals("the copied text must carry the new line", 2, SessionLog.text().lines().size)
        SessionLog.clear()
    }
}
