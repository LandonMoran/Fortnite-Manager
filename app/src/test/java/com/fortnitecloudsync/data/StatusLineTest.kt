package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyConnection
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ME = "eb996fd7339542dbb00ffc511a8ba7fd"
private const val FRIEND = "0123456789abcdef0123456789abcdef"

private fun member(
    account: String,
    name: String,
    role: String = "MEMBER",
    meta: Map<String, Any?> = emptyMap(),
    connections: List<PartyConnection> = emptyList()
) = PartyMember(
    accountId = account,
    displayName = name,
    connections = connections,
    role = role,
    meta = meta
)

private fun party(
    members: List<PartyMember>,
    leader: String,
    meta: Map<String, Any?> = emptyMap()
) = PartyState(
    party = PartyInfo(
        id = "0aefa610574d4af3a7584b3cdd533182-60067245-default",
        leaderId = leader,
        memberIds = members.map { it.accountId },
        chatConversationId = "",
        members = members,
        meta = meta
    ),
    invites = emptyList(),
    joinRequests = emptyList()
)

class StatusLineTest {

    @Test
    fun the_wording_is_the_agreed_one() {
        val state = party(
            members = listOf(member(ME, "Owner", "CAPTAIN")),
            leader = ME,
            meta = mapOf(
                "Default:PlaylistName_s" to "playlist_nobuildbr_solo",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        val line = PartyStatusLine.text(
            state = state,
            selfAccountId = ME,
            usual = UsualMode("zero-build", "solo", false)
        )
        assertEquals("Mode, Zero Build Solos. No fill. Party of one. You are the leader.", line)
    }

    @Test
    fun a_party_that_does_not_say_fill_says_it_is_not_known() {
        // The record carries no fill key, so the line must not invent `No fill`.
        val state = party(
            members = listOf(member(ME, "Owner", "CAPTAIN")),
            leader = ME,
            meta = mapOf("Default:PlaylistName_s" to "playlist_nobuildbr_solo")
        )
        val line = PartyStatusLine.text(state, ME, UsualMode("zero-build", "solo", false))
        assertTrue(line, line.startsWith("Mode, Zero Build Solos. Fill not known."))
    }

    @Test
    fun a_full_party_with_a_friend_says_duo_and_not_the_leader() {
        val state = party(
            members = listOf(
                member(ME, "Owner", "MEMBER"),
                member(FRIEND, "Friend")
            ),
            leader = FRIEND,
            meta = mapOf(
                "Default:PlaylistName_s" to "playlist_nobuildbr_duo",
                "Default:PreferredPrivacy_s" to "Fill"
            )
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertEquals("Mode, Zero Build Duos. Fill on. Party of two. You are not the leader.", line)
    }

    @Test
    fun a_squad_is_said_in_words() {
        val state = party(
            members = listOf(
                member(ME, "Owner", "CAPTAIN"),
                member(FRIEND, "One"),
                member("b", "Two"),
                member("c", "Three")
            ),
            leader = ME,
            meta = mapOf(
                "Default:PlaylistName_s" to "playlist_nobuildbr_squad",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line.startsWith("Mode, Zero Build Squads. No fill."))
        assertTrue(line.contains("Party of four. You are the leader."))
    }

    @Test
    fun no_party_says_so_and_never_names_a_mode() {
        val line = PartyStatusLine.text(PartyState.NONE, ME, UsualMode("blitz", "squad", true))
        assertEquals("Mode, not in a party.", line)
    }

    @Test
    fun a_mode_named_only_on_his_own_member_record_is_still_read() {
        val state = party(
            members = listOf(
                member(
                    ME,
                    "Owner",
                    "CAPTAIN",
                    meta = mapOf(
                        "Default:PlaylistName_s" to "playlist_forbiddenfruitnobuildbrduo",
                        "Default:PreferredPrivacy_s" to "NoFill"
                    )
                )
            ),
            leader = ME
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line.startsWith("Mode, Blitz Royale Duos. No fill."))
    }

    @Test
    fun battle_royale_takes_the_team_size_from_the_party() {
        val state = party(
            members = listOf(member(ME, "Owner", "CAPTAIN"), member(FRIEND, "Friend")),
            leader = ME,
            meta = mapOf(
                "Default:PlaylistName_s" to "experience_br",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        assertTrue(PartyStatusLine.text(state, ME, UsualMode()).startsWith("Mode, Battle Royale Duos. No fill."))
    }

    @Test
    fun the_platform_comes_from_the_game_connection() {
        val xbox = member(
            ME, "Owner", "CAPTAIN",
            connections = listOf(
                PartyConnection(
                    id = "01234#sub-eas-XSX",
                    deploymentId = "62a9473a2dca46b29ccf17577fcf42d7",
                    meta = mapOf("urn:epic:conn:platform_s" to "XSX")
                )
            )
        )
        assertEquals("Xbox", PartyStatusLine.platform(xbox))
        assertEquals("PC", PartyStatusLine.platform(
            member(ME, "Owner", connections = listOf(PartyConnection("win", "d", emptyMap())))
        ))
        assertEquals("Unknown platform", PartyStatusLine.platform(member(ME, "Owner")))
    }

    @Test
    fun an_unknown_playlist_says_it_is_not_known_from_the_party() {
        val state = party(
            members = listOf(member(ME, "Owner", "CAPTAIN")),
            leader = ME,
            meta = mapOf("Default:PlaylistName_s" to "playlist_something_new")
        )
        val line = PartyStatusLine.text(state, ME, UsualMode("reload", "solo", false))
        assertTrue(line.startsWith("Mode, not known from the party."))
    }
}
