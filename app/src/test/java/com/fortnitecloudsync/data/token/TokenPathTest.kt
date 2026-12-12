package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The whole token path, in the shapes the phone really meets.
 *
 * Every test here starts from what is saved and asks for a token the way a
 * signed-in screen does. None of them may throw: a failure is one sentence, and
 * the sentence must say whether Epic refused the sign-in or could not be asked.
 */

/** A transport that answers in order and keeps every request it was given. */
private class AnsweringEpic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** A transport that never answers, as on a lost connection. */
private class DeadEpic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = throw java.io.IOException("no route to host")
}

/** The party half is never asked for in these tests, so it answers nothing. */
private class QuietParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val HOUR_MS = 3_600_000L

private const val RENEWED =
    """{"access_token":"eg1~new","refresh_token":"rt-2","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

class TokenPathTest {

    private var clock = 1_700_000_000_000L
    private val store = MemoryTokenStore()

    private fun keeper(epic: EpicTransport) = SessionKeeper(
        store = store,
        epicTransport = epic,
        partyTransport = QuietParty(),
        clientId = "id",
        clientSecret = "secret",
        now = { clock }
    )

    private fun saved(
        access: String?,
        refresh: String? = "rt-1",
        accessLeftMs: Long = HOUR_MS,
        refreshLeftMs: Long = 24 * HOUR_MS
    ) {
        store.write(
            SavedTokens(
                accountId = ACCOUNT,
                epicAccessToken = access,
                epicRefreshToken = refresh,
                epicExpiresAtMs = if (accessLeftMs > 0) clock + accessLeftMs else 0L,
                epicRefreshExpiresAtMs = if (refreshLeftMs > 0) clock + refreshLeftMs else 0L
            )
        )
    }

    @Test
    fun a_first_launch_sends_nothing_and_says_nothing() {
        val epic = AnsweringEpic()
        assertNull(keeper(epic).epicToken())
        assertNull(keeper(epic).lastFailure)
        assertTrue("no request is made with no saved sign-in", epic.requests.isEmpty())
    }

    @Test
    fun an_empty_saved_token_is_never_sent_as_a_bearer() {
        saved(access = "")
        val epic = AnsweringEpic(200 to RENEWED)
        val token = keeper(epic).epicToken()

        assertEquals("eg1~new", token)
        val request = epic.requests.single()
        assertEquals("POST", request.method)
        assertEquals(SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH, request.url)
        // The proved body, field for field.
        assertTrue(request.body.orEmpty().contains("grant_type=refresh_token"))
        assertTrue(request.body.orEmpty().contains("refresh_token=rt-1"))
        assertTrue(request.body.orEmpty().contains("token_type=eg1"))
        // No header was sent with an empty token after `bearer`.
        assertFalse(
            "an empty bearer was sent",
            request.headers.any { it.second.trim().lowercase() in setOf("bearer", "bearer ") }
        )
    }

    @Test
    fun a_null_saved_token_with_no_refresh_is_not_signed_in() {
        saved(access = null, refresh = null)
        val epic = AnsweringEpic()
        assertNull(keeper(epic).epicToken())
        assertNull(keeper(epic).lastFailure)
        assertTrue(epic.requests.isEmpty())
    }

    @Test
    fun an_expired_token_is_renewed_with_the_eg1_type() {
        saved(access = "eg1~old", accessLeftMs = -1)
        val epic = AnsweringEpic(200 to RENEWED)
        assertEquals("eg1~new", keeper(epic).epicToken())
        val request = epic.requests.single()
        assertEquals("POST", request.method)
        assertTrue(request.body.orEmpty().contains("token_type=eg1"))
        // The new refresh token is kept, because the old one is single use.
        assertEquals("rt-2", store.read()?.epicRefreshToken)
        assertEquals("eg1~new", store.read()?.epicAccessToken)
    }

    @Test
    fun a_400_from_the_token_request_says_sign_in_again() {
        saved(access = "eg1~old", accessLeftMs = -1)
        val keeper = keeper(
            AnsweringEpic(
                400 to """{"errorCode":"errors.com.epicgames.account.auth_token.invalid_refresh_token"}"""
            )
        )
        assertNull(keeper.epicToken())
        assertEquals(SessionKeeper.SIGN_IN_AGAIN, keeper.lastFailure)
        assertEquals(SignInProof.REJECTED, keeper.prove())
        assertEquals(SessionKeeper.SIGN_IN_AGAIN, keeper.endedSentence)
    }

    @Test
    fun a_401_on_the_token_check_is_refused_and_cleared() {
        saved(access = "eg1~old")
        val epic = AnsweringEpic(401 to "")
        val keeper = keeper(epic)

        assertEquals(SignInProof.REJECTED, keeper.prove())
        val request = epic.requests.single()
        assertEquals("GET", request.method)
        assertEquals(SessionKeeper.ACCOUNT_HOST + SessionKeeper.VERIFY_PATH, request.url)
        assertTrue(request.headers.any { it.first == "Authorization" && it.second == "bearer eg1~old" })
        assertFalse("a refused sign-in is cleared", keeper.hasSignIn())
    }

    @Test
    fun a_valid_token_is_proved_with_no_refresh_spent() {
        saved(access = "eg1~old")
        val epic = AnsweringEpic(200 to """{"token":"eg1~old"}""")
        val keeper = keeper(epic)

        assertEquals(SignInProof.WORKING, keeper.prove())
        assertEquals(1, epic.requests.size)
        assertEquals("GET", epic.requests.single().method)
        assertEquals("eg1~old", keeper.epicToken())
    }

    @Test
    fun a_dropped_connection_keeps_the_sign_in() {
        saved(access = "eg1~old")
        val keeper = keeper(DeadEpic())

        assertEquals(SignInProof.UNREACHABLE, keeper.prove())
        assertTrue("Epic could not be asked, so the sign-in is kept", keeper.hasSignIn())
        assertEquals("eg1~old", keeper.epicToken())
    }
}
