package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friends
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Party tab and the players-left section must say only what was read.
 *
 * Each test fails on the old lines: an empty list after a failed read, a leader
 * that was never named, and "this match" with no match.
 */
class PartySpeechTruthTest {

    @Test
    fun a_failed_friends_read_is_never_an_empty_list() {
        val line = PartySpeechTruth.friendsLine(
            count = 0,
            busy = false,
            loaded = false,
            failed = true
        )
        assertEquals(Friends.READ_FAILED, line)
        assertFalse("a failed read was called empty", line.contains("empty"))
        assertFalse("a failed read was called none", line.contains("no friends", ignoreCase = true))
    }

    @Test
    fun an_empty_list_is_only_said_after_a_read_that_finished() {
        assertEquals(
            "Your friends list is empty. Epic sent no friends.",
            PartySpeechTruth.friendsLine(count = 0, busy = false, loaded = true, failed = false)
        )
        assertEquals(
            "3 friends.",
            PartySpeechTruth.friendsLine(count = 3, busy = false, loaded = true, failed = false)
        )
    }

    @Test
    fun a_leader_the_record_did_not_name_is_not_known() {
        val line = PartySpeechTruth.partyLine(memberCount = 2, leaderKnown = false, isLeader = false)
        assertEquals("Party of 2. The party leader is not known.", line)
        assertFalse("an unknown leader was read as a fact", line.contains("not the leader"))
    }

    @Test
    fun a_named_leader_is_said_both_ways() {
        assertEquals(
            "Party of 2. You are the leader.",
            PartySpeechTruth.partyLine(memberCount = 2, leaderKnown = true, isLeader = true)
        )
        assertEquals(
            "Party of 2. You are not the leader.",
            PartySpeechTruth.partyLine(memberCount = 2, leaderKnown = true, isLeader = false)
        )
        assertEquals(
            "No players in the party.",
            PartySpeechTruth.partyLine(memberCount = 0, leaderKnown = true, isLeader = false)
        )
    }

    @Test
    fun this_match_is_only_said_when_there_is_a_match() {
        assertEquals("Players left", PartySpeechTruth.playersLeftHeading(inMatch = false))
        assertEquals("Players left in your match", PartySpeechTruth.playersLeftHeading(inMatch = true))
        val noMatch = PartySpeechTruth.playersLeftNote(inMatch = false, numberRead = false)
        assertFalse("a match was claimed with no match", noMatch.contains("this match"))
        assertTrue(noMatch.contains("Not in a match"))
        assertTrue(
            PartySpeechTruth.playersLeftNote(inMatch = true, numberRead = false)
                .contains("for this match")
        )
    }

    @Test
    fun a_failed_presence_read_is_said_as_failed_and_never_as_not_in_a_match() {
        val failure = "The presence read failed. Epic's answer was 429."
        val note = PartySpeechTruth.playersLeftNote(
            inMatch = false,
            numberRead = false,
            failure = failure
        )
        assertEquals(failure, note)
        assertFalse(note.contains("Not in a match"))
        assertFalse(note.contains("Players left,"))
    }
    /**
     * A failed party read is drawn on the tab, not only spoken, and the drawn
     * reason keeps 429 and 500 apart.
     */
    @Test
    fun aFailedPartyReadIsDrawnWithItsOwnReason() {
        val busy = PartySpeechTruth.readFailureLine(
            com.fortnitecloudsync.eosparties.PartyException.sentenceFor("reading your party", 429)
        )
        val broken = PartySpeechTruth.readFailureLine(
            com.fortnitecloudsync.eosparties.PartyException.sentenceFor("reading your party", 500)
        )
        assertEquals(
            "The party service is busy for reading your party. Wait a moment and try again.",
            busy
        )
        assertEquals(
            "The party service had a problem with reading your party. Try again in a moment.",
            broken
        )
        assertTrue("a busy service and a broken one read the same", busy != broken)
        assertNull("a blank reason is drawn", PartySpeechTruth.readFailureLine("  "))
        assertNull("an old reason is kept after a good read", PartySpeechTruth.readFailureLine(null))
    }

    /** The tab must use that line, or the reason is never on screen. */
    @Test
    fun thePartyTabDrawsTheReason() {
        val source = java.io.File(
            "src/main/java/com/fortnitecloudsync/ui/PartyTabScreen.kt"
        ).readText()
        assertTrue(
            "the tab does not draw the read failure",
            source.contains("PartySpeechTruth.readFailureLine(state.partyFailure)")
        )
    }
}
