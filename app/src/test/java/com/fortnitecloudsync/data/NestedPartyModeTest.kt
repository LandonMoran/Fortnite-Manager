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

    // The exact shape captured from his account at 19:54 on 2026-12-15:
    // the two matchmaking data records still name the stale Blitz Royale Solo
    // code, and MatchmakingInfo has the newer LEGO Fortnite island selection.
    private val capturedData1 = """
        {"MatchmakingData1":{"islandSelection":{"island":"{\"LinkId\":\"playlist_forbiddenfruitoldnobuildbrsolo\",
        \"MatchmakingSettingsV1\":{\"privacy\":\"Fill\"}}","timestamp":1797382981}}}
    """.trimIndent()

    private val capturedData2 = """
        {"MatchmakingData2":{"islandSelection":{"island":"{\"LinkId\":\"playlist_forbiddenfruitoldnobuildbrsolo\",
        \"MatchmakingSettingsV1\":{\"privacy\":\"Fill\"}}","timestamp":1797382608}}}
    """.trimIndent()

    private val capturedInfo = """
        {"MatchmakingInfo":{"islandSelection":{"island":"{\"LinkId\":\"playlist_juno\",
        \"MatchmakingSettingsV2\":{\"/Fortnite.com/Matchmaking:SquadFill\":\"NoFill\"}}",
        "timestamp":1797385895,"matchmakingId":"11111111111111111111111111111111"}}}
    """.trimIndent()

    private fun islandData(wrapper: String, code: String, timestamp: Long?): String {
        val time = timestamp?.let { ",\"timestamp\":$it" }.orEmpty()
        return """{"$wrapper":{"islandSelection":{"island":"{\"LinkId\":\"$code\"}"$time}}}"""
    }

    private fun islandInfo(code: String, timestamp: Long?): String {
        val time = timestamp?.let { ",\"timestamp\":$it" }.orEmpty()
        return """{"MatchmakingInfo":{"islandSelection":{"island":"{\"LinkId\":\"$code\"}"$time}}}"""
    }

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
    fun a_real_game_level_experience_code_alone_is_read_as_the_mode_code() {
        rememberModeNamesFixture()
        val record = party(mapOf("Default:MatchmakingInfo_j" to matchmakingInfo))
        assertEquals("experience_br", PartyStatusLine.playlistCode(record, me))
    }

    @Test
    fun an_unknown_experience_code_alone_is_not_taken_as_a_playlist() {
        rememberModeNamesFixture()
        val record = party(mapOf("Default:MatchmakingInfo_j" to islandInfo("experience_creative_xyz", null)))
        assertEquals(null, PartyStatusLine.playlistCode(record, me))
    }

    @Test
    fun the_newest_real_island_selection_wins_over_the_stale_blitz_records() {
        rememberModeNamesFixture()
        val record = party(
            mapOf(
                "Default:MatchmakingData2_j" to capturedData2,
                "Default:MatchmakingData1_j" to capturedData1,
                "Default:MatchmakingInfo_j" to capturedInfo
            )
        )
        assertEquals("playlist_juno", PartyStatusLine.playlistCode(record, me))
    }

    @Test
    fun an_older_matchmaking_info_does_not_beat_a_newer_data_selection() {
        rememberModeNamesFixture()
        val record = party(
            mapOf(
                "Default:MatchmakingData2_j" to
                    islandData("MatchmakingData2", "playlist_nobuildbr_duo", 1797385895),
                "Default:MatchmakingInfo_j" to islandInfo("playlist_juno", 1797382608)
            )
        )
        assertEquals("playlist_nobuildbr_duo", PartyStatusLine.playlistCode(record, me))
    }

    @Test
    fun a_generic_experience_code_is_ignored_even_when_it_is_newest() {
        rememberModeNamesFixture()
        val record = party(
            mapOf(
                "Default:MatchmakingData2_j" to
                    islandData("MatchmakingData2", "playlist_nobuildbr_solo", 1797382608),
                "Default:MatchmakingInfo_j" to islandInfo("experience_br", 1797385895)
            )
        )
        assertEquals("playlist_nobuildbr_solo", PartyStatusLine.playlistCode(record, me))
    }

    @Test
    fun conflicting_selections_with_the_same_timestamp_are_not_guessed() {
        rememberModeNamesFixture()
        val record = party(
            mapOf(
                "Default:MatchmakingData2_j" to
                    islandData("MatchmakingData2", "playlist_nobuildbr_solo", 1797385895),
                "Default:MatchmakingInfo_j" to islandInfo("playlist_juno", 1797385895)
            )
        )
        assertEquals(null, PartyStatusLine.playlistCode(record, me))
    }

    @Test
    fun conflicting_selections_with_a_missing_timestamp_are_not_guessed() {
        rememberModeNamesFixture()
        val record = party(
            mapOf(
                "Default:MatchmakingData2_j" to islandData("MatchmakingData2", "playlist_nobuildbr_solo", null),
                "Default:MatchmakingInfo_j" to islandInfo("playlist_juno", 1797385895)
            )
        )
        assertEquals(null, PartyStatusLine.playlistCode(record, me))
    }
}
