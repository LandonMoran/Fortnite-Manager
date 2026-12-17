package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SELF = "0f0e0d0c0b0a09080706050403020100"
private const val OTHER = "0123456789abcdef0123456789abcdef"

private fun member(account: String, meta: Map<String, Any?>) =
    PartyMember(accountId = account, displayName = "Player", connections = emptyList(), meta = meta)

private fun party(meta: Map<String, Any?>, vararg members: PartyMember) = PartyInfo(
    id = "party-1",
    leaderId = SELF,
    memberIds = members.map { it.accountId },
    chatConversationId = "",
    members = members.toList(),
    meta = meta
)

class StatusLineFillTest {

    @Test
    fun an_invalid_party_value_falls_through_to_the_member_value() {
        val info = party(
            meta = mapOf("Default:PreferredPrivacy_s" to "NotAValue"),
            member(SELF, mapOf("Default:PreferredPrivacy_s" to "NoFill"))
        )
        assertEquals(false, PartyStatusLine.fillSetting(info, SELF))
    }

    @Test
    fun a_member_disagreement_is_unknown_and_does_not_fall_through_to_nested() {
        val nested = """{"MatchmakingInfo":{"islandSelection":{"island":{"MatchmakingSettingsV2":{"/Fortnite.com/Matchmaking:SquadFill":"Fill"}}}}}"""
        val info = party(
            meta = emptyMap(),
            member(SELF, mapOf("Default:PreferredPrivacy_s" to "Fill")),
            member(OTHER, mapOf(
                "Default:PreferredPrivacy_s" to "NoFill",
                "Default:MatchmakingInfo_j" to nested
            ))
        )
        assertNull(PartyStatusLine.fillSetting(info, SELF))
    }

    @Test
    fun an_invalid_member_value_does_not_hide_a_valid_member_value() {
        val info = party(
            meta = emptyMap(),
            member(SELF, mapOf("Default:PreferredPrivacy_s" to "NotAValue")),
            member(OTHER, mapOf("Default:PreferredPrivacy_s" to "NoFill"))
        )
        assertEquals(false, PartyStatusLine.fillSetting(info, SELF))
    }

    @Test
    fun invalid_direct_values_fall_through_to_the_nested_record() {
        val nested = """{"MatchmakingInfo":{"islandSelection":{"island":{"MatchmakingSettingsV2":{"/Fortnite.com/Matchmaking:SquadFill":"Fill"}}}}}""".trimIndent()
        val info = party(
            meta = emptyMap(),
            member(SELF, mapOf(
                "Default:PreferredPrivacy_s" to "NotAValue",
                "Default:MatchmakingInfo_j" to nested
            ))
        )
        assertEquals(true, PartyStatusLine.fillSetting(info, SELF))
    }

    @Test
    fun nested_fill_reads_every_matchmaking_key_and_its_own_wrapper() {
        for ((key, wrapper) in listOf(
            "Default:MatchmakingData1_j" to "MatchmakingData1",
            "Default:MatchmakingData2_j" to "MatchmakingData2"
        )) {
            val nested = """{"$wrapper":{"islandSelection":{"island":{"MatchmakingSettingsV2":{"/Fortnite.com/Matchmaking:SquadFill":"Fill"}}}}}"""
            val info = party(
                meta = emptyMap(),
                member(SELF, mapOf(key to nested))
            )
            assertEquals(
                "nested Fill in $key was not read",
                true,
                PartyStatusLine.fillSetting(info, SELF)
            )
        }
    }

    @Test
    fun agreed_member_values_are_used_before_the_nested_record() {
        val nested = """{"MatchmakingInfo":{"islandSelection":{"island":{"MatchmakingSettingsV2":{"/Fortnite.com/Matchmaking:SquadFill":"NoFill"}}}}}"""
        val info = party(
            meta = emptyMap(),
            member(SELF, mapOf(
                "Default:PreferredPrivacy_s" to "Fill",
                "Default:MatchmakingInfo_j" to nested
            ))
        )
        assertEquals(true, PartyStatusLine.fillSetting(info, SELF))
    }
}
