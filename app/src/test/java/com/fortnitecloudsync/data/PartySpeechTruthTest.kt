package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.ui.PartyScreenFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Party tab and the players-left section must say only what was read.
 *
 * Each test fails on the old lines: an empty list after a failed read, a leader
 * that was never named, and "this match" with no match.
 */
// Fake ids. They are not real accounts: every test builds its own.
private const val ME_ACCOUNT = "eb996fd7339542dbb00ffc511a8ba7fd"
private const val FRIEND_ACCOUNT = "0123456789abcdef0123456789abcdef"

class PartySpeechTruthTest {

    @Before
    fun rememberTheNames() {
        rememberDiscoverNamesFixture()
    }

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
            PartySpeechTruth.partyLine(
                memberCount = 0,
                leaderKnown = true,
                isLeader = false,
                hasParty = true
            )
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
    /** No party at all is not a party whose players are all gone. */
    @Test
    fun no_party_at_all_is_never_no_players_in_the_party() {
        val line = PartySpeechTruth.partyLine(
            memberCount = 0,
            leaderKnown = false,
            isLeader = false,
            hasParty = false
        )
        assertEquals("You are not in a party.", line)
        assertFalse("no party was said as a party with no players", line.contains("No players"))
    }

    /** The four empty-member facts have four different sentences. */
    @Test
    fun the_empty_members_line_separates_four_facts() {
        assertEquals(
            "The party is not read yet. Choose Refresh the party.",
            PartySpeechTruth.emptyMembersLine(loaded = false, hasParty = false, failure = null)
        )
        assertEquals(
            "You are not in a party.",
            PartySpeechTruth.emptyMembersLine(loaded = true, hasParty = false, failure = null)
        )
        assertEquals(
            "No players in the party.",
            PartySpeechTruth.emptyMembersLine(loaded = true, hasParty = true, failure = null)
        )
        val failure = "The party service is busy for reading your party. Wait a moment and try again."
        assertEquals(
            failure,
            PartySpeechTruth.emptyMembersLine(loaded = false, hasParty = false, failure = failure)
        )
    }

    /** A 404 on a decline means the invite was gone, not that he declined it. */
    @Test
    fun a_decline_that_was_already_gone_is_not_said_as_a_decline() {
        val gone = PartySpeechTruth.declinedInvite(404)
        assertEquals("That invitation was already gone. Nothing was declined.", gone)
        assertFalse("a 404 was spoken as a decline: $gone", gone.contains("You declined"))

        val declined = PartySpeechTruth.declinedInvite(204)
        assertTrue("a real decline is said: $declined", declined.startsWith("You declined the party invite."))
    }

    /**
     * The watch puts the same facts on screen as the tab read, the status line
     * included, so the line can not go stale while the party changes.
     */
    @Test
    fun the_watch_refreshes_the_status_line() {
        val source = java.io.File(
            "src/main/java/com/fortnitecloudsync/ui/MainViewModelParty.kt"
        ).readText()
        val watch = source
            .substringAfter("private suspend fun watchPartyOnce()")
            .substringBefore("sayPartyChanges(changes)")
        assertTrue("the watch does not use the shared facts", watch.contains("PartyScreenFacts.of("))
        assertTrue("the watch does not set the status line", watch.contains("statusLine = facts.statusLine"))
        assertTrue("the watch does not set the leader", watch.contains("leaderKnown = facts.leaderKnown"))
    }

    /** A failed read has no party left on screen to stand as the current one. */
    @Test
    fun a_failed_read_clears_the_status_line() {
        val source = java.io.File(
            "src/main/java/com/fortnitecloudsync/ui/MainViewModelParty.kt"
        ).readText()
        val cleared = source
            .substringAfter("private fun clearPartyAfterFailedRead()")
            .substringBefore("// The party watch")
        assertTrue("the old line is kept as the current one", cleared.contains("statusLine = \"\""))
        assertTrue("an unknown leader is claimed after a failed read", cleared.contains("leaderKnown = false"))
    }

    /** One builder gives the read and the watch the same facts. */
    @Test
    fun one_builder_gives_the_read_and_the_watch_the_same_facts() {
        val state = com.fortnitecloudsync.eosparties.PartyStateParser.parseState(
            """{"current":{"id":"party-1","party_lead":"$ME_ACCOUNT","members":[
               {"account_id":"$ME_ACCOUNT","display_name":"Owner"},
               {"account_id":"$FRIEND_ACCOUNT","display_name":"Friend"}],
               "meta":{"Default:PlaylistName_s":"playlist_nobuildbr_duo",
                       "Default:PreferredPrivacy_s":"Fill"}}}"""
        )
        val facts = PartyScreenFacts.of(state, ME_ACCOUNT, UsualMode(), Wording.SHORT)

        assertEquals("Mode, Zero Build Duos. Fill on. Party of two. You are the leader.", facts.statusLine)
        assertEquals(2, facts.members.size)
        assertEquals("leader", facts.members.first().role)
        assertEquals(true, facts.leaderKnown)
        assertEquals(true, facts.isLeader)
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
