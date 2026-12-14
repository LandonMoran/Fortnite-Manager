package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The match-state line has three states, and only one of them says
 * `Not in a match`.
 *
 * Before the first read the app has not read a match, so it says so. A failed
 * read says it does not know. Only a read that answered may say the match state.
 */
class PresencePlaceTest {

    @Test
    fun before_a_read_it_says_not_read_yet() {
        val line = presencePlaceLine(checked = false, inMatch = false, failure = null)
        assertEquals("Not read yet.", line)
        assertFalse("a match state was said before a read: $line", line.contains("Not in a match"))
        assertFalse(line, line.contains("In a match"))
    }

    @Test
    fun a_read_that_answered_says_the_match_state() {
        assertEquals("In a match", presencePlaceLine(checked = true, inMatch = true, failure = null))
        assertEquals("Not in a match", presencePlaceLine(checked = true, inMatch = false, failure = null))
    }

    @Test
    fun a_failed_read_says_the_read_failed() {
        val line = presencePlaceLine(checked = true, inMatch = false, failure = "Presence read failed.")
        assertEquals("Not known, because the presence read failed.", line)
        assertFalse(line, line.contains("Not in a match"))
    }
}
