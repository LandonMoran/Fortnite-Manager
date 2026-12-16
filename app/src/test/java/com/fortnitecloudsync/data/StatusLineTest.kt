package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyConnection
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ME = "0f0e0d0c0b0a09080706050403020100"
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

    @Before
    fun rememberTheNames() {
        PartyTeamMemory.clear()
        rememberModeNamesFixture()
    }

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
            usual = UsualMode(teamKey = "solo", fill = false)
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
        val line = PartyStatusLine.text(state, ME, UsualMode(teamKey = "solo", fill = false))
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
        val line = PartyStatusLine.text(PartyState.NONE, ME, UsualMode(teamKey = "squad", fill = true))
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
                ),
                member(FRIEND, "Friend")
            ),
            leader = ME
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line.startsWith("Mode, Blitz Royale Duos. No fill."))
    }

    @Test
    fun battle_royale_reads_the_team_from_the_party_team_field() {
        val matchmaking =
            """{"MatchmakingInfo":{"islandSelection":{"island":"{\"LinkId\":\"experience_br\",\"MatchmakingSettingsV2\":{\"/Fortnite.com/BattleRoyale/Matchmaking:TeamSize\":\"Duo\"}}"}}}"""
        val state = party(
            members = listOf(
                member(
                    ME,
                    "Owner",
                    "CAPTAIN",
                    meta = mapOf("Default:MatchmakingInfo_j" to matchmaking)
                ),
                member(FRIEND, "Friend")
            ),
            leader = ME,
            meta = mapOf(
                "Default:PlaylistName_s" to "experience_br",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        assertTrue(PartyStatusLine.text(state, ME, UsualMode()).startsWith("Mode, Battle Royale Duos. No fill."))
    }

    @Test
    fun battle_royale_does_not_guess_the_team_from_the_party_size() {
        val state = party(
            members = listOf(member(ME, "Owner", "CAPTAIN"), member(FRIEND, "Friend")),
            leader = ME,
            meta = mapOf(
                "Default:PlaylistName_s" to "experience_br",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line, line.startsWith("Mode, Battle Royale. No fill."))
        assertFalse("the party size was used as the team: $line", line.contains("Duos"))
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

    /**
     * A record that names no leader says so. It is never spoken as "you are not
     * the leader", which is a fact the record did not give.
     */
    @Test
    fun a_party_that_names_no_leader_says_the_leader_is_not_known() {
        val state = party(
            members = listOf(member(ME, "Owner", "MEMBER"), member(FRIEND, "Friend")),
            leader = "",
            meta = mapOf(
                "Default:PlaylistName_s" to "playlist_nobuildbr_duo",
                "Default:PreferredPrivacy_s" to "NoFill"
            )
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line, line.contains("The party leader is not known."))
        assertTrue("an unknown leader was said as a fact: $line", !line.contains("not the leader"))
    }

    /** The same account twice is one player, so the party size stays right. */
    @Test
    fun a_repeated_member_is_counted_once() {
        val owner = member(ME, "Owner", "CAPTAIN")
        val state = party(
            members = listOf(owner, member(FRIEND, "Friend"), owner),
            leader = ME,
            meta = mapOf("Default:PlaylistName_s" to "playlist_nobuildbr_duo")
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line, line.contains("Party of two."))
    }

    /** The game may keep the playlist on the member who set the mode, not on him. */
    @Test
    fun a_mode_named_on_another_member_is_still_read() {
        val state = party(
            members = listOf(
                member(ME, "Owner", "MEMBER"),
                member(
                    FRIEND,
                    "Friend",
                    "CAPTAIN",
                    meta = mapOf("Default:PlaylistName_s" to "playlist_nobuildbr_duo")
                )
            ),
            leader = FRIEND
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line, line.startsWith("Mode, Zero Build Duos."))
    }

    /** Two records that name different modes are not guessed at. */
    @Test
    fun two_records_that_disagree_are_said_as_not_known() {
        val state = party(
            members = listOf(
                member(
                    ME,
                    "Owner",
                    "MEMBER",
                    meta = mapOf("Default:PlaylistName_s" to "playlist_nobuildbr_solo")
                ),
                member(
                    FRIEND,
                    "Friend",
                    "CAPTAIN",
                    meta = mapOf("Default:PlaylistName_s" to "playlist_nobuildbr_duo")
                )
            ),
            leader = FRIEND
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line, line.startsWith("Mode, not known from the party."))
    }

    /** A fill value on another member's record is read when every record agrees. */
    @Test
    fun a_fill_named_on_another_member_is_still_read() {
        val state = party(
            members = listOf(
                member(ME, "Owner", "MEMBER"),
                member(
                    FRIEND,
                    "Friend",
                    "CAPTAIN",
                    meta = mapOf("Default:PreferredPrivacy_s" to "Fill")
                )
            ),
            leader = FRIEND
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertTrue(line, line.contains("Fill on."))
    }

    /**
     * A party with an id and no member record is not a party of one: nobody was
     * read. It used to be counted as 1, so the line said a size the reply never
     * gave.
     */
    @Test
    fun a_party_with_no_member_record_says_the_size_is_not_known() {
        val state = PartyState(
            party = PartyInfo(
                id = "0aefa610574d4af3a7584b3cdd533182-60067245-default",
                leaderId = ME,
                memberIds = emptyList(),
                chatConversationId = "",
                members = emptyList(),
                meta = mapOf("Default:PlaylistName_s" to "experience_br")
            ),
            invites = emptyList(),
            joinRequests = emptyList()
        )
        val line = PartyStatusLine.text(state, ME, UsualMode())
        assertNull("a party with no member record must not have a size", PartyStatusLine.partySize(state.party!!))
        assertTrue(line, line.contains("The party size is not known."))
        assertFalse("a size the reply never gave was spoken: $line", line.contains("Party of one"))
        assertFalse("a team size was taken from a size that was never read: $line", line.contains("Solos"))
    }

    @Test
    fun an_unknown_playlist_says_it_is_not_known_from_the_party() {
        val state = party(
            members = listOf(member(ME, "Owner", "CAPTAIN")),
            leader = ME,
            meta = mapOf("Default:PlaylistName_s" to "playlist_something_new")
        )
        val line = PartyStatusLine.text(state, ME, UsualMode(teamKey = "solo", fill = false))
        assertTrue(line.startsWith("Mode, not known from the party."))
    }
}
