package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeEpicTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** A transport that never answers, as on a lost connection. */
private class UnreachableEpicTransport : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse =
        throw java.io.IOException("no route to host")
}

private class FakePartyTransport(vararg answers: Pair<Int, String>) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return PartyResponse(answer.first, answer.second)
    }
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"

private const val REFRESHED_EPIC =
    """{"access_token":"eg1~new","refresh_token":"rt-2","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

class SessionKeeperTest {

    private var clock = 1_700_000_000_000L
    private val store = MemoryTokenStore()

    private fun keeper(
        epic: EpicTransport = FakeEpicTransport(),
        party: PartyTransport = FakePartyTransport()
    ) = SessionKeeper(
        store = store,
        epicTransport = epic,
        partyTransport = party,
        clientId = "id",
        clientSecret = "secret",
        deploymentId = DEPLOYMENT,
        now = { clock }
    )

    private fun signedIn() {
        SessionKeeper(store, now = { clock }).saveSignIn(
            accessToken = "eg1~old",
            refreshToken = "rt-1",
            accountId = ACCOUNT,
            expiresInSeconds = 7200,
            refreshExpiresInSeconds = 86400
        )
    }

    @Test
    fun a_saved_sign_in_is_used_without_a_request() {
        signedIn()
        val epic = FakeEpicTransport()
        assertEquals("eg1~old", keeper(epic = epic).epicToken())
        assertTrue(epic.requests.isEmpty())
    }

    @Test
    fun a_first_run_with_no_saved_sign_in_says_nothing() {
        // Python starts on "Ready. Please login with your Epic Games account." and never says a
        // sign-in ended, so an empty store is a first launch, not an ended session.
        val epic = FakeEpicTransport()
        val keeper = keeper(epic = epic)
        assertNull(keeper.epicToken())
        assertNull(keeper.lastFailure)
        assertTrue(epic.requests.isEmpty())
        assertTrue(!keeper.hasSignIn())
    }

    @Test
    fun a_sign_out_says_nothing_on_the_next_launch() {
        signedIn()
        keeper().signOut()
        val epic = FakeEpicTransport()
        val keeper = keeper(epic = epic)
        assertNull(keeper.epicToken())
        assertNull(keeper.lastFailure)
        assertTrue(epic.requests.isEmpty())
    }

    @Test
    fun the_refresh_request_is_the_python_requests_request() {
        // `app/src/test/resources/token/refresh_request_*.txt` holds the request `requests`
        // builds with the same fields, made by `kotlin-core/epic-auth/tools/generate_token_cases.py`.
        val cases = listOf(
            "rt-1" to "refresh_request_plain_token.txt",
            "rt+1/= x" to "refresh_request_escaped_token.txt",
        )
        for ((token, file) in cases) {
            val store = MemoryTokenStore()
            SessionKeeper(store, now = { clock }).saveSignIn(
                accessToken = "eg1~old",
                refreshToken = token,
                accountId = ACCOUNT,
                expiresInSeconds = 7200,
                refreshExpiresInSeconds = 86400
            )
            clock += 7_200_000L
            val epic = FakeEpicTransport(200 to REFRESHED_EPIC)
            val keeper = SessionKeeper(
                store = store,
                epicTransport = epic,
                partyTransport = FakePartyTransport(),
                clientId = "ec684b8c687f479fadea3cb2ad83f5c6",
                clientSecret = "e1f31c211f28413186262d37a13fc84d",
                deploymentId = DEPLOYMENT,
                now = { clock }
            )
            assertEquals("eg1~new", keeper.epicToken())
            assertEquals(file, readResource("/token/$file"), epic.requests.single().render())
        }
    }

    private fun readResource(path: String): String =
        javaClass.getResourceAsStream(path)?.bufferedReader(Charsets.UTF_8)?.readText()
            ?: error("missing resource $path")

    @Test
    fun the_refresh_token_and_its_expiry_are_saved() {
        signedIn()
        val saved = store.read()!!
        assertEquals("rt-1", saved.epicRefreshToken)
        assertEquals(ACCOUNT, saved.accountId)
        assertTrue(saved.epicRefreshExpiresAtMs > clock)
        assertTrue(saved.epicExpiresAtMs > clock)
    }

    @Test
    fun an_expiring_token_is_renewed_and_the_new_refresh_token_is_kept() {
        signedIn()
        val epic = FakeEpicTransport(200 to REFRESHED_EPIC)
        clock += 7_200_000L

        val keeper = keeper(epic = epic)
        assertEquals("eg1~new", keeper.epicToken())

        val request = epic.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token",
            request.url
        )
        assertEquals("grant_type=refresh_token&refresh_token=rt-1&token_type=eg1", request.body!!)
        assertTrue(request.headers.first { it.first == "Authorization" }.second.startsWith("basic "))
        assertEquals("rt-2", store.read()!!.epicRefreshToken)
        assertTrue(store.read()!!.epicExpiresAtMs > clock)
    }

    @Test
    fun a_second_renewal_uses_the_new_single_use_refresh_token() {
        signedIn()
        val epic = FakeEpicTransport(
            200 to REFRESHED_EPIC,
            200 to REFRESHED_EPIC.replace("rt-2", "rt-3").replace("eg1~new", "eg1~newer")
        )
        val keeper = keeper(epic = epic)
        clock += 7_200_000L
        keeper.epicToken()
        clock += 7_200_000L
        assertEquals("eg1~newer", keeper.epicToken())
        assertEquals("rt-3", store.read()!!.epicRefreshToken)
        assertTrue(epic.requests[1].body!!.contains("grant_type=refresh_token&refresh_token=rt-2"))
    }

    @Test
    fun renew_now_gets_a_fresh_token_even_before_the_saved_date() {
        signedIn()
        val epic = FakeEpicTransport(200 to REFRESHED_EPIC)
        val keeper = keeper(epic = epic)

        assertTrue("renew now did not get a fresh token", keeper.renewNow())

        assertEquals("one refresh request", 1, epic.requests.size)
        assertEquals("eg1~new", keeper.epicToken())
        assertEquals("rt-2", store.read()!!.epicRefreshToken)
    }

    @Test
    fun a_failed_renewal_is_one_sentence_and_does_not_spin() {
        signedIn()
        val epic = FakeEpicTransport(401 to """{"errorCode":"invalid_grant"}""")
        val keeper = keeper(epic = epic)
        clock += 7_200_000L

        assertNull(keeper.epicToken())
        assertEquals(SessionKeeper.SIGN_IN_AGAIN, keeper.lastFailure)
        assertNull(keeper.epicToken())
        assertEquals("one request only", 1, epic.requests.size)
    }

    @Test
    fun an_expired_refresh_token_is_still_sent_and_only_epic_ends_the_sign_in() {
        SessionKeeper(store, now = { clock }).saveSignIn(
            accessToken = "eg1~old",
            refreshToken = "rt-1",
            accountId = ACCOUNT,
            expiresInSeconds = 10,
            refreshExpiresInSeconds = 10
        )
        // Epic's own refusal is what ends a sign-in, so the token is sent first.
        val epic = FakeEpicTransport(401 to """{"errorCode":"invalid_grant"}""")
        clock += 60_000L
        val keeper = keeper(epic = epic)
        assertNull(keeper.epicToken())
        assertEquals("the saved date does not decide; Epic does", 1, epic.requests.size)
        assertEquals(SessionKeeper.SIGN_IN_AGAIN, keeper.lastFailure)
    }

    // The party-token tests live in SessionKeeperPartyTest, next to the tests for a
    // dead saved party token, one mint for two callers and the log line.

    @Test
    fun a_first_run_with_no_saved_sign_in_says_nothing_about_an_ended_session() {
        val epic = FakeEpicTransport()
        val keeper = keeper(epic = epic)

        assertNull(keeper.epicToken())
        assertNull(keeper.lastFailure)
        assertTrue(!keeper.hasSignIn())
        assertTrue(epic.requests.isEmpty())
        assertEquals(SignInProof.NO_SIGN_IN, keeper.prove())
        assertNull(keeper.lastFailure)
    }

    @Test
    fun a_signed_out_store_is_a_first_run_again_and_says_nothing() {
        signedIn()
        val keeper = keeper()
        keeper.signOut()

        assertNull(keeper.epicToken())
        assertNull(keeper.lastFailure)
        assertEquals(SignInProof.NO_SIGN_IN, keeper.prove())
    }

    @Test
    fun a_saved_sign_in_is_proved_with_one_cheap_call() {
        signedIn()
        val epic = FakeEpicTransport(200 to """{"token":"eg1~old"}""")
        val keeper = keeper(epic = epic)

        assertEquals(SignInProof.WORKING, keeper.prove())

        val request = epic.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/verify",
            request.url
        )
        assertEquals("bearer eg1~old", request.headers.first { it.first == "Authorization" }.second)
        assertNull(keeper.lastFailure)
    }

    @Test
    fun a_saved_sign_in_epic_rejects_is_cleared_and_named_as_ended() {
        signedIn()
        val epic = FakeEpicTransport(401 to """{"errorCode":"invalid_token"}""")
        val keeper = keeper(epic = epic)

        assertEquals(SignInProof.REJECTED, keeper.prove())
        assertTrue(!keeper.hasSignIn())
        assertNull(keeper.lastFailure)
        assertNull(store.read()!!.epicRefreshToken)
    }

    @Test
    fun a_saved_sign_in_that_cannot_be_checked_is_kept_but_not_proved() {
        signedIn()
        val keeper = keeper(epic = UnreachableEpicTransport())

        assertEquals(SignInProof.UNREACHABLE, keeper.prove())
        assertTrue(keeper.hasSignIn())
        assertEquals("rt-1", store.read()!!.epicRefreshToken)
    }

    @Test
    fun a_renewal_that_gets_no_answer_does_not_blame_the_sign_in() {
        signedIn()
        val keeper = keeper(epic = UnreachableEpicTransport())
        clock += 7_200_000L

        assertNull(keeper.epicToken())
        assertEquals(SessionKeeper.SIGN_IN_UNPROVED, keeper.lastFailure)
    }

    @Test
    fun signing_out_forgets_every_token() {
        signedIn()
        val keeper = keeper()
        keeper.signOut()
        val saved = store.read()!!
        assertNull(saved.epicAccessToken)
        assertNull(saved.epicRefreshToken)
        assertNull(saved.accountId)
        assertNotNull(saved)
        assertTrue(!keeper.hasSignIn())
    }
}
