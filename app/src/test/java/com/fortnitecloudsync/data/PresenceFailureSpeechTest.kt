package com.fortnitecloudsync.data

import com.fortnitecloudsync.presence.PresenceReading
import com.fortnitecloudsync.presence.PresenceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun a_lobby_record_is_a_reading_and_not_a_failed_read() {
        // Epic sent his own record and that record holds no players-left number.
        val state = PresenceUiState(
            checked = true,
            playersLeft = null,
            sentence = PresenceWords.NOT_IN_MATCH,
            mode = "not in a party",
            inMatch = false,
            failure = null
        )

        assertEquals("You are not in a match.", TabSpeech.presence(state))
        assertNull(state.failure)
    }

    @Test
    fun a_record_in_a_match_with_no_number_never_says_he_is_not_in_one() {
        val state = PresenceUiState(
            checked = true,
            playersLeft = null,
            sentence = PresenceWords.NO_NUMBER_IN_MATCH,
            mode = "Battle Royale",
            inMatch = true
        )

        val line = TabSpeech.presence(state)

        assertEquals(PresenceWords.NO_NUMBER_IN_MATCH, line)
        assertFalse(line.contains("not in a match"))
    }

    @Test
    fun a_developer_note_in_the_reading_is_never_spoken_as_epics_answer() {
        // The note is a log line: it names a record or a prop, not a reason he can use.
        val missing = PresenceReading("me", null, PresenceSource.REST, "the answer has no self record")
        assertNull(missing.refusedStatus)
        assertEquals(
            "The presence read failed. Nothing was read about your match.",
            PresenceWords.failed(missing.refusedStatus)
        )

        val refused = PresenceReading("me", null, PresenceSource.REST, "REST refused with 429")
        assertEquals("429", refused.refusedStatus)
        assertEquals("The presence read failed. Epic's answer was 429.", PresenceWords.failed(refused.refusedStatus))
    }
}
