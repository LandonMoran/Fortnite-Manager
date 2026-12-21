package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import com.fortnitecloudsync.eosparties.PartyStateParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val LIVE_SELF = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

/**
 * The live party shape Landon reported on 2026-12-18: Blitz Royale on Xbox,
 * one player, no playlist key anywhere on the party, and `experience_blitz` as
 * the island LinkId in all three matchmaking records.
 */
class BlitzPartyLiveShapeTest {

    @Before
    fun rememberTheNames() {
        PartyTeamMemory.clear()
        rememberModeNamesFixture()
    }

    private fun island(link: String, team: String = "Solo", fill: String = "NoFill"): String =
        """{"LinkId":"$link","MatchmakingSettingsV2":{""" +
            """"/Fortnite.com/BattleRoyale/Matchmaking:TeamSize":"$team",""" +
            """"/Fortnite.com/Matchmaking:MatchFill":"Public",""" +
            """"/Fortnite.com/Matchmaking:SquadFill":"$fill"}}"""

    private fun matchmakingRecord(
        wrapper: String,
        link: String,
        team: String = "Solo",
        timestamp: String? = null
    ): String {
        val stamp = if (timestamp == null) "" else ""","timestamp":$timestamp"""
        return """{"$wrapper":{"islandSelection":{"island":${quote(island(link, team))}$stamp}}}"""
    }

    private fun quote(text: String): String =
        "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun livePartyState(
        records: Map<String, Map<String, Any?>> = mapOf(
            "Default:MatchmakingInfo_j" to mapOf(
                "Default:MatchmakingInfo_j" to matchmakingRecord("MatchmakingInfo", "experience_blitz")
            ),
            "Default:MatchmakingData1_j" to mapOf(
                "Default:MatchmakingData1_j" to matchmakingRecord("MatchmakingData1", "experience_blitz")
            ),
            "Default:MatchmakingData2_j" to mapOf(
                "Default:MatchmakingData2_j" to matchmakingRecord("MatchmakingData2", "experience_blitz")
            )
        ),
        partyMeta: Map<String, Any?> = mapOf(
            "Default:PartyMatchmakingInfo_j" to
                """{"PartyMatchmakingInfo":{"buildId":-1,"hotfixVersion":-1,"regionId":"",""" +
                """"playlistName":"None","playlistRevision":0,"tournamentId":"",""" +
                """"eventWindowId":"","linkCode":""}}""",
            "Default:PreferredPrivacy_s" to "Fill"
        ),
        memberMeta: Map<String, Any?> = records.values.fold(emptyMap()) { acc, record ->
            acc + record
        }
    ): PartyState = PartyState(
        party = PartyInfo(
            id = "e5ebb42431c649b68887369cb5b3c3d4-60067245-default",
            leaderId = LIVE_SELF,
            memberIds = listOf(LIVE_SELF),
            chatConversationId = "",
            members = listOf(
                PartyMember(
                    accountId = LIVE_SELF,
                    displayName = "Landon",
                    connections = emptyList(),
                    role = "CAPTAIN",
                    meta = memberMeta
                )
            ),
            meta = partyMeta
        ),
        invites = emptyList(),
        joinRequests = emptyList()
    )

    @Test
    fun hisLiveBlitzPartyReadsTheModeTeamFillAndOnePlayer() {
        val state = livePartyState()
        val party = state.party!!

        assertEquals("experience_blitz", PartyStatusLine.playlistCode(party, LIVE_SELF))
        assertEquals("Blitz Royale" to null, PartyStatusLine.describe("experience_blitz"))
        assertEquals("solo", PartyStatusLine.teamFor(party, "experience_blitz"))
        assertEquals(true, PartyStatusLine.fillSetting(party, LIVE_SELF))

        val line = PartyStatusLine.text(state, LIVE_SELF, UsualMode())
        assertEquals(
            "Mode, Blitz Royale Solos. Fill on. Party of one. You are the leader.",
            line
        )
        assertFalse("the mode was said as not known: $line", line.contains("not known"))
    }

    @Test
    fun homeAndPartyLinesDoNotSayNotReadAfterHisPartyRead() {
        val state = livePartyState()
        val facts = com.fortnitecloudsync.ui.PartyScreenFacts.of(
            state,
            LIVE_SELF,
            UsualMode(),
            Wording.SHORT
        )

        assertEquals("Mode, Blitz Royale Solos.", HomeLines.mode(facts.statusLine, inParty = true, partyRead = true))
        assertFalse(
            HomeLines.mode(facts.statusLine, inParty = true, partyRead = true)
                .contains("not read")
        )
        assertEquals("Mode, Blitz Royale Solos.", HomeLines.mode(facts.statusLine, inParty = true, partyRead = true))
        assertEquals(
            "Party, 1 player. You are the leader.",
            HomeLines.party(facts.partyCount, leader = facts.isLeader, read = true, hasParty = true)
        )
        assertFalse(
            HomeLines.party(facts.partyCount, leader = facts.isLeader, read = true, hasParty = true)
                .contains("not read")
        )

        val header = PartySpeechTruth.partyLine(
            facts.partyCount,
            facts.leaderKnown,
            facts.isLeader,
            hasParty = facts.partyId.isNotBlank()
        )
        assertEquals("Party of 1. You are the leader.", header)
        assertFalse(header.contains("not read"))
        assertEquals(
            "Players in your party, 1 player",
            PartySpeechTruth.membersHeading(facts.partyCount, loaded = true, hasParty = true)
        )
        assertFalse(
            PartySpeechTruth.emptyMembersLine(loaded = true, hasParty = true, failure = null)
                .contains("not read")
        )
    }

    @Test
    fun hisRawPartyReplyParsesAndReadsBlitz() {
        val raw = """{"current":{"id":"party-live","party_lead":"$LIVE_SELF",""" +
            """"members":[{"account_id":"$LIVE_SELF","display_name":"Landon","role":"CAPTAIN",""" +
            """"meta":{"Default:MatchmakingInfo_j":${quote(matchmakingRecord("MatchmakingInfo", "experience_blitz"))},""" +
            """"Default:MatchmakingData1_j":${quote(matchmakingRecord("MatchmakingData1", "experience_blitz"))},""" +
            """"Default:MatchmakingData2_j":${quote(matchmakingRecord("MatchmakingData2", "experience_blitz"))}}}],""" +
            """"meta":{"Default:PreferredPrivacy_s":"Fill",""" +
            """"Default:PartyMatchmakingInfo_j":${quote("""{"PartyMatchmakingInfo":{"buildId":-1,"hotfixVersion":-1,"regionId":"","playlistName":"None","playlistRevision":0,"tournamentId":"","eventWindowId":"","linkCode":""}}""")}}}}"""
        val state = PartyStateParser.parseState(raw)
        val line = PartyStatusLine.text(state, LIVE_SELF, UsualMode())
        assertEquals(
            "Mode, Blitz Royale Solos. Fill on. Party of one. You are the leader.",
            line
        )
    }

    @Test
    fun theOtherRealGameCodesAreReadWhenNoPlaylistCodeIsNamed() {
        val expected = listOf(
            Triple("experience_br", "Battle Royale", "Duo"),
            Triple("experience_reload", "Reload", "Trio"),
            Triple("experience_blitz", "Blitz Royale", "Squad")
        )
        for ((code, modeName, teamWord) in expected) {
            val state = livePartyState(
                records = mapOf(
                    "Default:MatchmakingInfo_j" to mapOf(
                        "Default:MatchmakingInfo_j" to
                            matchmakingRecord("MatchmakingInfo", code, team = teamWord)
                    )
                )
            )
            val line = PartyStatusLine.text(state, LIVE_SELF, UsualMode())
            assertEquals(code, PartyStatusLine.playlistCode(state.party!!, LIVE_SELF))
            assertEquals(modeName to null, PartyStatusLine.describe(code))
            assertEquals(
                "Mode, $modeName ${PartyStatusLine.teamPlural(teamWord)}. Fill on. Party of one. You are the leader.",
                line
            )
        }
    }

    @Test
    fun aSpecificPlaylistCodeWinsOverAGameLevelCode() {
        val state = livePartyState(
            records = mapOf(
                "Default:MatchmakingData1_j" to mapOf(
                    "Default:MatchmakingData1_j" to
                        matchmakingRecord("MatchmakingData1", "playlist_nobuildbr_solo")
                ),
                "Default:MatchmakingData2_j" to mapOf(
                    "Default:MatchmakingData2_j" to
                        matchmakingRecord("MatchmakingData2", "experience_blitz")
                )
            )
        )
        assertEquals("playlist_nobuildbr_solo", PartyStatusLine.playlistCode(state.party!!, LIVE_SELF))
    }

    @Test
    fun disagreeingGameLevelCodesAreStillSaidAsNotKnown() {
        val state = livePartyState(
            records = mapOf(
                "Default:MatchmakingData1_j" to mapOf(
                    "Default:MatchmakingData1_j" to
                        matchmakingRecord("MatchmakingData1", "experience_blitz")
                ),
                "Default:MatchmakingData2_j" to mapOf(
                    "Default:MatchmakingData2_j" to
                        matchmakingRecord("MatchmakingData2", "experience_br")
                )
            )
        )
        assertNull(PartyStatusLine.playlistCode(state.party!!, LIVE_SELF))
        val line = PartyStatusLine.text(state, LIVE_SELF, UsualMode())
        assertTrue(line, line.startsWith("Mode, not known from the party."))
    }

    @Test
    fun anUnknownExperienceCodeIsStillSkipped() {
        val state = livePartyState(
            records = mapOf(
                "Default:MatchmakingInfo_j" to mapOf(
                    "Default:MatchmakingInfo_j" to
                        matchmakingRecord("MatchmakingInfo", "experience_creative_xyz")
                )
            )
        )
        assertNull(PartyStatusLine.playlistCode(state.party!!, LIVE_SELF))
        val line = PartyStatusLine.text(state, LIVE_SELF, UsualMode())
        assertTrue(line, line.startsWith("Mode, not known from the party."))
    }
}
