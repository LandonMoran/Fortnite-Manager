package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The party heading says a count only from a read that finished.
 *
 * 1.0.59: "Players in your party, none" was said before any read, so a blind
 * user heard a fact the app had not read.
 */
class PartyHeadingTruthTest {

    @Test
    fun a_heading_before_a_read_says_it_was_not_read() {
        assertEquals(
            "Players in your party, not read yet",
            PartySpeechTruth.membersHeading(count = 0, loaded = false)
        )
        assertEquals(
            "Players in your party, not read yet",
            PartySpeechTruth.membersHeading(count = 3, loaded = false)
        )
    }

    @Test
    fun a_heading_after_a_read_says_the_count_in_words() {
        assertEquals("Players in your party, none", PartySpeechTruth.membersHeading(0, true))
        assertEquals("Players in your party, 1 player", PartySpeechTruth.membersHeading(1, true))
        assertEquals("Players in your party, 4 players", PartySpeechTruth.membersHeading(4, true))
    }
}
