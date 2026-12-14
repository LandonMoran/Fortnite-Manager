package com.fortnitecloudsync.ui

import com.fortnitecloudsync.eosparties.Friends
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Ask-to-join window's friends line.
 *
 * A failed read is never drawn or said as an empty friends list: that is a fact
 * about his account the app did not read. He is blind, so the drawn sentence is
 * the sentence he hears.
 */
class PartyExtrasFriendsTest {

    private val emptySentence = "Your friends list is empty. Epic sent no friends."

    @Test
    fun a_failed_first_read_says_the_read_failed() {
        val line = askToJoinLine(
            busy = false, failed = true, loaded = false, count = 0, found = 0, query = ""
        )
        assertEquals(Friends.READ_FAILED, line)
        assertNotEquals(emptySentence, line)
    }

    @Test
    fun a_failed_read_after_a_good_one_keeps_the_list_and_says_the_failure() {
        // The two friends he already saw stay, so the line below them is the
        // failure, not a count of none.
        val line = askToJoinLine(
            busy = false, failed = true, loaded = true, count = 2, found = 2, query = ""
        )
        assertEquals(Friends.READ_FAILED, line)
        assertNotEquals(emptySentence, line)
    }

    @Test
    fun an_empty_list_is_said_only_after_a_read_worked() {
        assertEquals(
            emptySentence,
            askToJoinLine(busy = false, failed = false, loaded = true, count = 0, found = 0, query = "")
        )
    }

    @Test
    fun a_window_that_was_never_read_says_so() {
        val line = askToJoinLine(
            busy = false, failed = false, loaded = false, count = 0, found = 0, query = ""
        )
        assertEquals("The friends list is not read yet. Choose Refresh the friends list.", line)
        assertNotEquals(emptySentence, line)
    }

    @Test
    fun reading_and_a_filtered_list_say_their_own_line() {
        assertEquals(
            "Reading your friends.",
            askToJoinLine(busy = true, failed = false, loaded = true, count = 3, found = 3, query = "")
        )
        assertNull(
            "the list itself is drawn",
            askToJoinLine(busy = false, failed = false, loaded = true, count = 3, found = 3, query = "")
        )
        assertEquals(
            "No friend is named \"bob\".",
            askToJoinLine(busy = false, failed = false, loaded = true, count = 3, found = 0, query = "bob")
        )
    }
}
