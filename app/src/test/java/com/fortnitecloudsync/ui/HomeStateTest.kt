package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.PartyTeamMemory
import com.fortnitecloudsync.data.rememberModeNamesFixture
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ME = "0123456789abcdef0123456789abcdef"

/**
 * The Home lines for 1.0.42.
 *
 * The mode line comes from the live party and nowhere else: no saved value may
 * stand in for it, a Solo match says no fill, and a party that names no mode says
 * so instead of guessing.
 */
class HomeStateTest {

    @Before
    fun rememberTheNames() {
        PartyTeamMemory.clear()
        rememberModeNamesFixture()
    }

    private fun party(
        code: String?,
        fill: String?,
        members: Int = 3,
        teamField: String? = null
    ): PartyState {
        val meta = LinkedHashMap<String, Any?>()
        if (code != null) meta["Default:PlaylistName_s"] = code
        if (fill != null) meta["Default:PreferredPrivacy_s"] = fill
        val memberList = if (teamField == null) emptyList() else listOf(
            PartyMember(
                accountId = "player0",
                displayName = "Player",
                connections = emptyList(),
                role = "CAPTAIN",
                meta = mapOf(
                    "Default:MatchmakingInfo_j" to
                        """{"MatchmakingInfo":{"islandSelection":{"island":"{\"LinkId\":\"experience_br\",\"MatchmakingSettingsV2\":{\"/Fortnite.com/BattleRoyale/Matchmaking:TeamSize\":\"$teamField\"}}"}}}"""
                )
            )
        )
        return PartyState(
            party = PartyInfo(
                id = "party-id-1234",
                leaderId = ME,
                memberIds = List(members) { "player$it" },
                chatConversationId = "chat-1",
                members = memberList,
                meta = meta
            ),
            invites = emptyList(),
            joinRequests = emptyList()
        )
    }

    @Test
    fun no_party_says_not_in_a_party() {
        val state = AppState(partyId = "")
        assertEquals("Mode, not in a party.", state.modeLine)
    }

    @Test
    fun the_line_names_the_playlist_the_team_size_and_fill() {
        val state = AppState(
            partyId = "party-id-1234",
            partyPlaylist = "Zero Build",
            partyTeam = "Duo",
            partyModeKnown = true,
            partyFill = Fill.ON
        )
        assertEquals("Mode, Zero Build Duos, fill.", state.modeLine)
    }

    @Test
    fun no_fill_is_said_as_no_fill() {
        val state = AppState(
            partyId = "party-id-1234",
            partyPlaylist = "Battle Royale",
            partyTeam = "Squad",
            partyModeKnown = true,
            partyFill = Fill.OFF
        )
        assertEquals("Mode, Battle Royale Squads, no fill.", state.modeLine)
    }

    @Test
    fun a_solo_match_never_says_fill() {
        val state = AppState(
            partyId = "party-id-1234",
            partyPlaylist = "Zero Build",
            partyTeam = "Solo",
            partyModeKnown = true,
            partyFill = Fill.ON
        )
        assertEquals("Mode, Zero Build Solo.", state.modeLine)
        assertFalse(state.modeLine.contains("fill"))
    }

    @Test
    fun a_party_that_names_no_mode_is_not_guessed() {
        val state = AppState(partyId = "party-id-1234", partyModeKnown = false)
        assertTrue(state.modeLine.startsWith("Mode, the party does not name a mode"))
        assertFalse("a saved mode was used", state.modeLine.contains("Zero Build"))
        assertFalse(state.modeLine.contains("Battle Royale"))
    }

    @Test
    fun the_party_record_gives_the_playlist_the_team_and_fill() {
        val facts = PartyFactsReader.of(party("playlist_nobuildbr_duo", "NoFill", members = 2), ME)
        assertEquals("Zero Build", facts?.playlist)
        assertEquals("Duo", facts?.team)
        assertEquals(Fill.OFF, facts?.fill)
    }

    @Test
    fun plain_battle_royale_reads_its_team_from_the_party_team_field() {
        val facts = PartyFactsReader.of(
            party("experience_br", "Fill", members = 4, teamField = "Squad"),
            ME
        )
        assertEquals("Battle Royale", facts?.playlist)
        assertEquals("Squads", facts?.team)
        assertEquals(Fill.ON, facts?.fill)
    }

    @Test
    fun plain_battle_royale_does_not_take_its_team_from_the_party_size() {
        val facts = PartyFactsReader.of(party("experience_br", "Fill", members = 4), ME)
        assertEquals("Battle Royale", facts?.playlist)
        assertEquals("", facts?.team)
    }

    @Test
    fun a_record_with_no_playlist_answers_nothing() {
        assertNull(PartyFactsReader.of(party(null, "Fill"), ME))
        assertNull(PartyFactsReader.of(null, ME))
    }

    @Test
    fun a_team_change_with_no_fill_at_all_is_not_sent() {
        assertNull(FillForChange.of(null, null, null))
    }

    @Test
    fun the_chosen_fill_wins_then_the_live_party_then_the_saved_value() {
        assertEquals(Fill.OFF, FillForChange.of(Fill.OFF, Fill.ON, true))
        assertEquals(Fill.ON, FillForChange.of(null, Fill.ON, false))
        assertEquals(Fill.OFF, FillForChange.of(null, null, false))
        assertEquals(Fill.ON, FillForChange.of(null, null, true))
    }

    @Test
    fun the_missing_fill_sentence_is_full_and_says_nothing_was_sent() {
        assertTrue(FillForChange.MISSING.endsWith("."))
        assertTrue(FillForChange.MISSING.contains("nothing was sent"))
    }
}
