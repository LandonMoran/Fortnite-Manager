package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.presence.PresenceAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A transport that never opens a socket: these tests make no call. */
private class NoCallTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse =
        throw IllegalStateException("no call is expected in this test")
}

/**
 * The presence read's own bookkeeping: the token, the poll loop and the words a
 * failed read uses.
 *
 * None of it touches the network, a key or an account id: the fake account and
 * the fake token below are built by the test.
 */
class PresenceControllerTest {

    // Two fake sign-ins. Nothing here is a real token or a real account.
    private val accountOne = "0123456789abcdef0123456789abcdef"
    private val accountTwo = "fedcba9876543210fedcba9876543210"

    @Test
    fun the_presence_token_belongs_to_one_sign_in() {
        var made = 0
        val cache = PresenceAuthCache {
            made += 1
            PresenceAuth(NoCallTransport())
        }

        val first = cache.of(accountOne, "epic-token-one")
        assertEquals("the same sign-in made a second token", 1, made)
        assertTrue(first === cache.of(accountOne, "epic-token-one"))

        // A new sign-in has a new Epic token, so it gets a new presence token.
        val second = cache.of(accountOne, "epic-token-two")
        assertEquals("the old token survived a sign-in", 2, made)
        assertFalse(second === first)
    }

    @Test
    fun clearing_the_presence_cache_drops_the_old_token() {
        var made = 0
        val cache = PresenceAuthCache {
            made += 1
            PresenceAuth(NoCallTransport())
        }

        val first = cache.of(accountOne, "epic-token")
        cache.clear()
        val afterClear = cache.of(accountOne, "epic-token")

        assertEquals(2, made)
        assertFalse(afterClear === first)
    }

    @Test
    fun another_account_gets_its_own_presence_token() {
        var made = 0
        val cache = PresenceAuthCache {
            made += 1
            PresenceAuth(NoCallTransport())
        }

        val first = cache.of(accountOne, "epic-token")
        val other = cache.of(accountTwo, "epic-token")

        assertEquals(2, made)
        assertFalse(other === first)
    }

    @Test
    fun a_second_start_does_not_make_a_second_loop() {
        val gate = PollGate()

        val first = gate.start()
        assertTrue(first != null)
        assertNull("a second loop was allowed", gate.start())
        assertTrue(gate.runs(first!!))
    }

    @Test
    fun a_stopped_loop_can_never_read_again() {
        val gate = PollGate()
        val old = gate.start()!!

        gate.stop()
        assertFalse("the stopped loop kept running", gate.runs(old))

        // A start right after a stop is a new loop, and the old one stays dead.
        val fresh = gate.start()!!
        assertTrue(gate.runs(fresh))
        assertFalse("two loops ran at once", gate.runs(old))
    }

    @Test
    fun a_failure_with_no_epic_code_says_what_stopped_it() {
        val line = PresenceWords.failed(null, "Epic sent no presence record for your account.")

        assertEquals(
            "The presence read failed. Epic sent no presence record for your account.",
            line
        )
    }

    @Test
    fun epics_own_answer_is_the_reason_when_it_gave_one() {
        val line = PresenceWords.failed("429", "Epic sent no presence record for your account.")

        assertEquals("The presence read failed. Epic's answer was 429.", line)
        assertFalse("the detail stood in for Epic's answer", line.contains("no presence record"))
    }

    /** A playlist the app does not know is never said as `Unknown mode`. */
    @Test
    fun an_unknown_playlist_is_said_as_not_known() {
        val state = PresenceUiState(
            checked = true,
            playersLeft = 12,
            sentence = "12 players left",
            mode = null,
            inMatch = true
        )

        val line = TabSpeech.presence(state)

        assertFalse("an unknown mode was named: $line", line.contains("Unknown mode"))
        assertTrue(line, line.contains("Mode, not known"))
    }

    @Test
    fun the_blank_account_branch_checks_generation_before_writing_state() {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/data/PresenceController.kt"),
            File("app/src/main/java/com/fortnitecloudsync/data/PresenceController.kt")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("PresenceController.kt was not found", file != null)
        val presence = file!!.readText()
        val branch = presence
            .substringAfterLast("if (account.isNullOrBlank() || epic.isNullOrBlank()) {")
            .substringBefore("try {")
        assertTrue("the blank-account branch must check the generation", branch.contains("if (!current()) return"))
        assertTrue(
            "the generation check must come before the state write",
            branch.indexOf("if (!current()) return") in 0 until branch.indexOf("_state.value =")
        )
    }

    @Test
    fun a_failed_read_is_still_said_as_failed() {
        val state = PresenceUiState(
            checked = true,
            failure = "The presence read failed. Epic's answer was 500."
        )

        assertEquals(state.failure, TabSpeech.presence(state))
    }
}
