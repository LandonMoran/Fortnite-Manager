package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A failed presence read is said as a failure. It is never said or drawn as
 * `Not in a match`, which is a fact about a match the app did not read.
 */
class PresenceFailureSpeechTest {

    private val failed = "The presence read failed. Epic's answer was 429."

    private fun failedState(failure: String?) = PresenceUiState(
        busy = false,
        checked = true,
        playersLeft = null,
        sentence = null,
        inMatch = false,
        failure = failure
    )

    @Test
    fun a_failed_read_says_the_read_failed_with_epics_own_answer() {
        assertEquals(failed, PresenceWords.failed("429"))
    }

    @Test
    fun a_failure_with_no_reason_still_says_it_is_a_failure() {
        val line = PresenceWords.failed(null)
        assertEquals("The presence read failed. Nothing was read about your match.", line)
        assertTrue(line.endsWith("."))
    }

    @Test
    fun the_presence_line_is_the_failure_and_never_not_in_a_match() {
        val line = TabSpeech.presence(failedState(failed))

        assertEquals(failed, line)
        assertFalse("a failed read was said as a match state", line.contains("Not in a match"))
    }

    @Test
    fun a_good_read_still_says_the_count_and_the_match() {
        val state = PresenceUiState(
            checked = true,
            playersLeft = 12,
            sentence = "12 players left.",
            mode = "Battle Royale",
            inMatch = true
        )

        val line = TabSpeech.presence(state)

        assertTrue(line.contains("12 players left"))
        assertTrue(line.contains("In a match"))
    }

    @Test
    fun an_unread_tab_still_says_there_is_no_reading() {
        assertEquals("No reading yet.", TabSpeech.presence(PresenceUiState()))
    }
}
