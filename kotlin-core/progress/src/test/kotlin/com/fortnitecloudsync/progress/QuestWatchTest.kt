package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live rule, without waiting: the caller passes the time.
 *
 * While the section is open and the app is in front, the profile may be read
 * once a minute, and the first read is due at once. A read made outside the
 * watch counts too. Nothing is due while the app is behind another app or the
 * section is closed.
 */
class QuestWatchTest {

    private val t = 1_000_000L

    @Test
    fun the_first_read_is_due_at_once_when_the_section_opens() {
        val gate = QuestWatchGate()
        gate.onOpen()

        assertTrue(gate.mayRead(t))
        assertEquals(0L, gate.delayUntilRead(t))
        assertTrue(gate.beginRead(t))
        // One read at a time.
        assertFalse("a second caller waits", gate.beginRead(t))
    }

    @Test
    fun a_second_read_waits_the_full_sixty_seconds() {
        val gate = QuestWatchGate()
        gate.onOpen()
        gate.beginRead(t)
        gate.endRead(t)

        assertFalse(gate.mayRead(t + 1L))
        assertFalse(gate.mayRead(t + 59_999L))
        assertEquals(60_000L, gate.delayUntilRead(t))
        assertEquals(1L, gate.delayUntilRead(t + 59_999L))
        assertEquals(0L, gate.delayUntilRead(t + 60_000L))
        assertTrue(gate.mayRead(t + 60_000L))
    }

    @Test
    fun a_failed_read_still_counts_as_the_minutes_one_read() {
        val gate = QuestWatchGate()
        gate.onOpen()
        gate.beginRead(t)
        gate.failRead(t)

        assertFalse("a failure does not retry at once", gate.mayRead(t + 41_000L))
        assertTrue(gate.mayRead(t + 60_000L))
    }

    @Test
    fun no_read_is_due_while_the_app_is_behind_another_app() {
        val gate = QuestWatchGate()
        gate.onOpen()
        gate.beginRead(t)
        gate.endRead(t)

        gate.onPause()

        assertFalse(gate.mayRead(t + 61_000L))
        assertNull("no timer runs in the background", gate.delayUntilRead(t + 61_000L))
        assertFalse("nothing starts in the background", gate.beginRead(t + 61_000L))

        // Back in front: a read is due at once when a minute has passed.
        gate.onResume()
        assertTrue(gate.mayRead(t + 61_000L))
        assertEquals(0L, gate.delayUntilRead(t + 61_000L))
    }

    @Test
    fun a_short_trip_to_another_app_does_not_earn_an_early_read() {
        val gate = QuestWatchGate()
        gate.onOpen()
        gate.beginRead(t)
        gate.endRead(t)
        gate.onPause()
        gate.onResume()

        assertFalse(gate.mayRead(t + 10_000L))
        assertEquals(50_000L, gate.delayUntilRead(t + 10_000L))
    }

    @Test
    fun no_read_is_due_after_the_section_closes() {
        val gate = QuestWatchGate()
        gate.onOpen()
        gate.beginRead(t)
        gate.endRead(t)
        gate.onClose()

        assertFalse(gate.mayRead(t + 120_000L))
        assertNull(gate.delayUntilRead(t + 120_000L))

        // A resume of the app does not reopen the section.
        gate.onResume()
        assertFalse(gate.mayRead(t + 120_000L))
        assertNull(gate.delayUntilRead(t + 120_000L))
    }

    @Test
    fun a_read_from_the_refresh_button_delays_the_watch_by_a_minute() {
        val gate = QuestWatchGate()
        gate.onOpen()
        gate.markRead(t)

        assertFalse(gate.mayRead(t + 30_000L))
        assertEquals(30_000L, gate.delayUntilRead(t + 30_000L))
        assertTrue(gate.mayRead(t + 60_000L))
    }
}
