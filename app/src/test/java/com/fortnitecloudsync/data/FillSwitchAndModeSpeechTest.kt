package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val SELF = "0123456789abcdef0123456789abcdef"

/** A party with one member (him, the leader) and the meta the test gives it. */
private fun party(meta: Map<String, Any?>): PartyState = PartyState(
    party = PartyInfo(
        id = "e5ebb42431c649b68887369cb5b3c3d4-60067245-default",
        leaderId = SELF,
        memberIds = listOf(SELF),
        chatConversationId = "",
        members = listOf(
            PartyMember(
                accountId = SELF,
                displayName = "Landon",
                connections = emptyList(),
                role = "CAPTAIN"
            )
        ),
        meta = meta
    ),
    invites = emptyList(),
    joinRequests = emptyList()
)

/**
 * The one Fill switch, the team-size words, and the live mode line.
 *
 * Each test is about a sentence a blind player hears. A value that was not read
 * is never spoken as if it were, and a saved mode is never spoken as the live
 * party.
 */
class FillSwitchAndModeSpeechTest {

    /**
     * The names the app may say are the ones Fortnite's reply gave. The party
     * record carries a code and no name, so the read that lists the modes keeps
     * each code with its own name.
     */
    @Before
    fun remember_the_names_epic_sent() {
        DiscoverNames.reset()
        DiscoverNames.remember(
            listOf(
                DiscoverPanel(
                    "Battle Royale",
                    listOf(DiscoverRow("playlist_nobuildbr_solo", "Zero Build", 12_000, teamSize = 1))
                )
            )
        )
    }

    @Test
    fun the_fill_switch_says_what_on_does_and_what_off_does() {
        val words = FillSwitch.DESCRIPTION
        assertTrue(words, words.contains("On lets other players join your squad"))
        assertTrue(words, words.contains("Creative island public"))
        assertTrue(words, words.contains("Off keeps the squad to your party"))
        assertTrue(words, words.contains("island private"))
        assertTrue("the description is one full sentence", words.trim().endsWith("."))
    }

    @Test
    fun fill_is_hidden_in_solo_and_offered_from_a_duo_up() {
        assertFalse(FillSwitch.visible("solo"))
        assertFalse(FillSwitch.visible("SOLO"))
        assertFalse("no team size means no fill", FillSwitch.visible(null))
        assertTrue(FillSwitch.visible("duo"))
        assertTrue(FillSwitch.visible("trio"))
        assertTrue(FillSwitch.visible("squad"))
        assertEquals("Fill does not apply to a Solo match.", FillSwitch.line(Fill.ON, "solo"))
    }

    @Test
    fun the_switch_never_shows_a_fill_that_was_not_read() {
        assertEquals("Fill is not read yet.", FillSwitch.state(null))
        assertEquals("Fill, not known", FillSwitch.label(null))
        assertEquals("Fill is on.", FillSwitch.state(Fill.ON))
        assertEquals("Fill, off", FillSwitch.label(Fill.OFF))
    }

    @Test
    fun every_team_size_is_a_full_word_he_can_hear() {
        assertEquals(
            listOf("Solo", "Duo", "Trio", "Squads", "Six Stack"),
            TeamSize.values().map { it.label }
        )
        assertEquals("Solo, one player", TeamSize.SOLO.spoken)
        assertEquals("Duo, two players", TeamSize.DUO.spoken)
        assertEquals("Trio, three players", TeamSize.TRIO.spoken)
        assertEquals("Squads, four players", TeamSize.SQUAD.spoken)
        assertEquals("Six Stack, six players", TeamSize.SIX_STACK.spoken)
    }

    @Test
    fun a_party_code_no_reply_named_is_said_as_not_known() {
        assertEquals(
            "Mode, not known from the party.",
            PartyStatusLine.modeLabel(PartyStatusLine.describe("playlist_unknown_code")?.first, null)
        )
        assertNull(PartyStatusLine.describe("playlist_unknown_code"))
        assertEquals("Zero Build" to null, PartyStatusLine.describe("playlist_nobuildbr_solo"))
    }

    @Test
    fun the_team_word_in_a_change_sentence_is_a_word() {
        assertEquals("Solo", ChangeVoice.teamWord("solo"))
        assertEquals("Duo", ChangeVoice.teamWord("duo"))
        assertEquals("Trio", ChangeVoice.teamWord("trio"))
        assertEquals("Squads", ChangeVoice.teamWord("squad"))
    }

    @Test
    fun a_party_that_names_no_mode_is_not_given_his_saved_one() {
        val saved = UsualMode(
            code = "playlist_nobuildbr_squad",
            name = "Zero Build",
            teamKey = "squad",
            fill = true
        )
        val now = PartyNowReader.of(party(emptyMap()), saved, SELF)
        assertEquals("a saved mode stood in for the live party", "", now.modeName)
        assertEquals("", now.teamWord)
        assertNull("a saved fill stood in for the live party", now.fill)

        val none = PartyNowReader.of(null, saved, SELF)
        assertEquals("", none.modeName)
        assertNull(none.fill)
        assertEquals("Now: the party does not name a mode.", ChangeVoice.now(none))
    }

    @Test
    fun the_live_mode_line_says_fill_not_known_when_the_party_does_not_say() {
        val state = party(mapOf("Default:PlaylistName_s" to "playlist_nobuildbr_solo"))
        val line = PartyStatusLine.text(state, SELF, UsualMode(fill = true))
        assertTrue(line, line.startsWith("Mode, Zero Build Solos."))
        assertTrue("a saved fill was spoken as live: $line", line.contains("Fill not known"))
        assertFalse(line, line.contains("Fill on"))
    }

    @Test
    fun the_live_mode_line_reads_fill_from_the_party() {
        val state = party(
            mapOf(
                "Default:PlaylistName_s" to "playlist_nobuildbr_solo",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        val line = PartyStatusLine.text(state, SELF, UsualMode(fill = true))
        assertTrue(line, line.contains("No fill"))
        assertFalse(line, line.contains("Fill not known"))
    }
}
