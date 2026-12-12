package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyStateParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

// Fake ids. They are not real accounts: every test builds its own.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val SAM = "b1c60df4f45a4b51b763eac539326664"
private const val ALEX = "5f38c3127c8f44f9b59ae33b095d60b0"
private const val PARTY = "47ccf96757ab4ce3a37c83e0a53ba7b9"

/**
 * The member records are written as the game writes them in the party read:
 * `account_dn` for the name, and `Default:MatchmakingInfo_j` with its own JSON
 * string for the ready state. [ready] is that inner word, ready or not ready.
 */
private fun member(
    id: String,
    name: String? = null,
    ready: String? = null,
    role: String = "MEMBER"
): String {
    val parts = mutableListOf("\"account_id\":\"$id\"", "\"role\":\"$role\"")
    if (name != null) parts += "\"account_dn\":\"$name\""
    if (ready != null) {
        parts += "\"meta\":{\"Default:MatchmakingInfo_j\":" +
            "\"{\\\"MatchmakingInfo\\\":{\\\"readyStatus\\\":\\\"$ready\\\"}}\"}"
    }
    return "{" + parts.joinToString(",") + "}"
}

/** One party read, in the shape the app's own party call answers. */
private fun reading(leader: String, vararg members: String): String =
    "{\"current\":{\"id\":\"$PARTY\",\"party_lead\":\"$leader\",\"members\":[" +
        members.joinToString(",") + "]}}"

/**
 * The party watch, from recorded party reads.
 *
 * Each test seeds the watch with the party it already had and then hands it the
 * next read, as the poll does. The clock is a variable, so the one-minute quiet
 * window is tested without waiting.
 */
class PartyChangesTest {

    private var now = 1_000L
    private val watch = PartyChanges(quietMs = 60_000L, clock = { now })

    private fun observe(json: String): List<String> =
        watch.observe(PartyChanges.snapshot(PartyStateParser.parseState(json), ME))

    @Test
    fun the_first_read_says_nothing_because_it_is_the_party_he_has() {
        assertEquals(
            emptyList<String>(),
            observe(reading(ME, member(ME, "Landon", role = "CAPTAIN")))
        )
    }

    @Test
    fun one_member_then_two_says_one_join() {
        observe(reading(ME, member(ME, "Landon", role = "CAPTAIN")))
        val second = reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam"))

        assertEquals(listOf("Sam joined your party."), observe(second))
        assertFalse(observe(second).any { it.contains(SAM) })
    }

    @Test
    fun the_same_party_read_twice_says_nothing_the_second_time() {
        observe(reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam")))
        val same = reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam"))

        assertEquals(emptyList<String>(), observe(same))
        assertEquals(emptyList<String>(), observe(same))
    }

    @Test
    fun a_member_who_leaves_is_said_once() {
        observe(
            reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam"))
        )
        val gone = reading(ME, member(ME, "Landon", role = "CAPTAIN"))

        assertEquals(listOf("Sam left your party."), observe(gone))
        assertEquals(emptyList<String>(), observe(gone))
    }

    @Test
    fun a_leader_change_names_the_new_leader() {
        observe(
            reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam"))
        )

        assertEquals(
            listOf("Sam is now the party leader."),
            observe(reading(SAM, member(ME, "Landon"), member(SAM, "Sam", role = "CAPTAIN")))
        )
    }

    @Test
    fun a_ready_change_is_said_both_ways() {
        observe(
            reading(
                ME,
                member(ME, "Landon", role = "CAPTAIN"),
                member(SAM, "Sam", ready = "NotReady")
            )
        )

        assertEquals(
            listOf("Sam is ready."),
            observe(
                reading(
                    ME,
                    member(ME, "Landon", role = "CAPTAIN"),
                    member(SAM, "Sam", ready = "Ready")
                )
            )
        )

        now += 61_000L
        assertEquals(
            listOf("Sam is not ready."),
            observe(
                reading(
                    ME,
                    member(ME, "Landon", role = "CAPTAIN"),
                    member(SAM, "Sam", ready = "NotReady")
                )
            )
        )
    }

    @Test
    fun a_member_with_no_display_name_is_a_player() {
        observe(reading(ME, member(ME, "Landon", role = "CAPTAIN")))

        assertEquals(
            listOf("A player joined your party."),
            observe(reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(ALEX)))
        )
    }

    @Test
    fun his_own_join_is_not_said() {
        observe(reading(SAM, member(SAM, "Sam", role = "CAPTAIN")))
        val joined = reading(SAM, member(SAM, "Sam", role = "CAPTAIN"), member(ME, "Landon"))

        assertEquals(emptyList<String>(), observe(joined))
    }

    @Test
    fun a_member_is_said_at_most_once_a_minute() {
        observe(reading(ME, member(ME, "Landon", role = "CAPTAIN")))
        assertEquals(
            listOf("Sam joined your party."),
            observe(reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam")))
        )

        // Sam leaves twenty seconds later: the same member is still quiet.
        now += 20_000L
        assertEquals(
            emptyList<String>(),
            observe(reading(ME, member(ME, "Landon", role = "CAPTAIN")))
        )

        // A minute later, Sam can be heard again.
        now += 41_000L
        assertEquals(
            listOf("Sam joined your party."),
            observe(reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam")))
        )
    }

    @Test
    fun a_different_party_is_not_read_out_as_joins_and_leaves() {
        observe(reading(ME, member(ME, "Landon", role = "CAPTAIN"), member(SAM, "Sam")))
        val anotherParty = "{\"current\":{\"id\":\"0000ffff0000ffff0000ffff0000ffff\"," +
            "\"party_lead\":\"$ME\",\"members\":[" + member(ME, "Landon", role = "CAPTAIN") + "]}}"

        assertEquals(emptyList<String>(), observe(anotherParty))
    }

    @Test
    fun no_sentence_carries_an_account_id() {
        observe(reading(ME, member(ME, "Landon", role = "CAPTAIN")))
        val said = observe(
            reading(
                ME,
                member(ME, "Landon", role = "CAPTAIN"),
                member(SAM, "Sam", ready = "Ready"),
                member(ALEX)
            )
        )

        assertEquals(
            listOf("A player joined your party.", "Sam joined your party."),
            said.sorted()
        )
        said.forEach { line ->
            assertFalse(line, line.contains(ME) || line.contains(SAM) || line.contains(ALEX))
        }
    }
}
