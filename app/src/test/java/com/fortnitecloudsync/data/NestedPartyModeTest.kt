package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live party record of 2026-12-15 carries the mode inside the member's
 * matchmaking record, not on a top-level meta key. These tests use the exact
 * shape captured from his account: `Default:MatchmakingData2_j` holds a JSON
 * string whose `islandSelection.island` is another JSON string whose `LinkId`
 * is `playlist_nobuildbr_solo`, and `Default:MatchmakingInfo_j` names Fill as
 * `NoFill`.
 */
class NestedPartyModeTest {

    private val me = "eb996fd7339542dbb00ffc511a8ba7fd"

    private val matchmakingData2 = """
        {"MatchmakingData2":{"groupMemberData":{"playlistVersion":2},
        "islandSelection":{"island":"{\"LinkId\":\"playlist_nobuildbr_solo\",
        \"Session\":{},\"MatchmakingSettingsV1\":{\"privacy\":\"NoFill\"}}","timestamp":1797099830}}}
    """.trimIndent()

    private val matchmakingInfo = """
        {"MatchmakingInfo":{"islandSelection":{"island":"{\"LinkId\":\"experience_br\",
        \"Session\":{},\"MatchmakingSettingsV2\":{\"/Fortnite.com/Matchmaking:SquadFill\":\"NoFill\",
        \"/Fortnite.com/BattleRoyale/Matchmaking:BuildMode\":\"Zero\",
        \"/Fortnite.com/BattleRoyale/Matchmaking:TeamSize\":\"Solo\"}}"}}}
    """.trimIndent()

    private fun party(meta: Map<String, Any?> = emptyMap()): PartyInfo = PartyInfo(
        id = "party-1",
        leaderId = me,
        memberIds = listOf(me),
        chatConversationId = "chat-1",
        members = listOf(
            PartyMember(
                accountId = me,
                displayName = "Blind_Banditttt",
                connections = emptyList(),
                role = "CAPTAIN",
                meta = meta
            )
        )
    )

    @Test
    fun the_playlist_code_is_read_from_the_member_matchmaking_record() {
        rememberModeNamesFixture()
        val code = PartyStatusLine.playlistCode(
            party(mapOf("Default:MatchmakingData2_j" to matchmakingData2)),
            me
        )
        assertEquals("playlist_nobuildbr_solo", code)
    }

    @Test
    fun the_mode_line_names_the_live_mode_and_team_size() {
        rememberModeNamesFixture()
        val record = party(
            mapOf(
                "Default:MatchmakingData2_j" to matchmakingData2,
                "Default:MatchmakingInfo_j" to matchmakingInfo
            )
        )
        val line = PartyStatusLine.text(PartyState(record, emptyList(), emptyList()), me, UsualMode())
        assertTrue(line, line.startsWith("Mode, Zero Build Solos. No fill."))
    }

    @Test
    fun fill_is_read_from_the_matchmaking_info_when_no_top_level_key_says_it() {
        rememberModeNamesFixture()
        val record = party(mapOf("Default:MatchmakingInfo_j" to matchmakingInfo))
        assertEquals(false, PartyStatusLine.fillSetting(record, me))
    }

    @Test
    fun an_experience_code_alone_is_not_taken_as_a_playlist() {
        rememberModeNamesFixture()
        val record = party(mapOf("Default:MatchmakingInfo_j" to matchmakingInfo))
        assertEquals(null, PartyStatusLine.playlistCode(record, me))
    }
}
