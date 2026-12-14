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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private class ScriptedEpic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()

    override fun send(request: EpicRequest): EpicResponse {
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private class ScriptedParty(vararg answers: Pair<Int, String>) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return PartyResponse(answer.first, answer.second)
    }
}

/** Holds the first request until the test lets it go, so a second caller waits on the lock. */
private class HoldingParty(vararg answers: Pair<Int, String>) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()
    private var held = false
    private val inside = CountDownLatch(1)
    private val release = CountDownLatch(1)

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (!held) {
            held = true
            inside.countDown()
            release.await(5, TimeUnit.SECONDS)
        }
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return PartyResponse(answer.first, answer.second)
    }

    fun awaitFirstRequest() = inside.await(5, TimeUnit.SECONDS)

    fun releaseFirstRequest() = release.countDown()
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"

private const val EOS_BODY =
    """{"access_token":"eas-1","account_id":"$ACCOUNT","expires_in":3599}"""

private const val REFRESHED_EPIC =
    """{"access_token":"eg1~new","refresh_token":"rt-2","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

private const val REFUSED =
    """{"errorCode":"errors.com.epicgames.eos.auth.external.invalid_token",""" +
        """"errorMessage":"Could not parse JWT token"}"""

class SessionKeeperPartyTest {

    private var clock = 1_700_000_000_000L
    private val store = MemoryTokenStore()
    private val logs = mutableListOf<String>()

    private fun keeper(
        party: PartyTransport = ScriptedParty(),
        epic: EpicTransport = ScriptedEpic()
    ) = SessionKeeper(
        store = store,
        epicTransport = epic,
        partyTransport = party,
        clientId = "id",
        clientSecret = "secret",
        deploymentId = DEPLOYMENT,
        now = { clock },
        log = { logs.add(it) }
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
    fun the_party_token_is_minted_with_one_external_auth_request() {
        signedIn()
        val party = ScriptedParty(200 to EOS_BODY)
        val keeper = keeper(party = party)

        assertEquals("eas-1", keeper.partyToken())
        assertEquals("eas-1", keeper.partyToken())
        assertEquals("one request, kept for its life", 1, party.requests.size)

        val request = party.requests[0]
        assertEquals("POST", request.method)
        assertEquals("https://api.epicgames.dev/auth/v1/oauth/token", request.url)
        assertEquals(
            "grant_type=external_auth" +
                "&external_auth_type=epicgames_access_token" +
                "&external_auth_token=eg1~old" +
                "&deployment_id=$DEPLOYMENT" +
                "&nonce=_",
            request.body
        )
        // The launcher client signs this call: the game client was refused live.
        val basic = java.util.Base64.getEncoder().encodeToString(
            "34a02cf8f4414e29b15921876da36f9a:daafbccc737745039dfe53949c76ccf".toByteArray()
        )
        assertEquals("Basic $basic", request.headers["Authorization"])
        assertEquals("eas-1", store.read()!!.easAccessToken)
        // This route sends no refresh token.
        assertNull(store.read()!!.easRefreshToken)
    }

    @Test
    fun an_expired_party_token_is_minted_again_not_refreshed() {
        signedIn()
        val second = EOS_BODY.replace("eas-1", "eas-2")
        val party = ScriptedParty(200 to EOS_BODY, 200 to second)
        val keeper = keeper(party = party, epic = ScriptedEpic(200 to REFRESHED_EPIC))
        assertEquals("eas-1", keeper.partyToken())

        clock += 3_600_000L
        assertEquals("eas-2", keeper.partyToken())

        val renewal = party.requests[1]
        assertTrue(renewal.body!!.startsWith("grant_type=external_auth"))
        assertEquals("eas-2", store.read()!!.easAccessToken)
    }

    @Test
    fun a_saved_party_token_is_reused_after_a_new_launch() {
        signedIn()
        keeper(party = ScriptedParty(200 to EOS_BODY)).partyToken()

        val second = ScriptedParty()
        assertEquals("eas-1", keeper(party = second).partyToken())
        assertTrue(second.requests.isEmpty())
    }

    @Test
    fun a_dead_saved_party_token_still_mints_a_fresh_one() {
        // What the phone had: a party token from an earlier build, already spent.
        store.write(
            SavedTokens(
                accountId = ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-1",
                epicExpiresAtMs = clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L,
                easAccessToken = "eas-dead",
                easRefreshToken = "eas-rt-dead",
                easExpiresAtMs = clock - 1
            )
        )
        val party = ScriptedParty(200 to EOS_BODY)
        val keeper = keeper(party = party)

        assertEquals("eas-1", keeper.partyToken())
        assertNull(keeper.lastFailure)
        assertEquals("one fresh request, with no spent refresh", 1, party.requests.size)
        assertTrue(party.requests[0].body!!.startsWith("grant_type=external_auth"))
        assertEquals("eas-1", store.read()!!.easAccessToken)
        assertNull(store.read()!!.easRefreshToken)
    }

    @Test
    fun a_new_sign_in_throws_the_old_party_tokens_away() {
        store.write(
            SavedTokens(
                accountId = ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-1",
                epicExpiresAtMs = clock + 1,
                easAccessToken = "eas-old",
                easRefreshToken = "eas-rt-old",
                easExpiresAtMs = clock + 7_200_000L
            )
        )
        keeper().saveSignIn(
            accessToken = "eg1~new",
            refreshToken = "rt-9",
            accountId = ACCOUNT,
            expiresInSeconds = 7200,
            refreshExpiresInSeconds = 86400
        )

        val saved = store.read()!!
        assertNull(saved.easAccessToken)
        assertNull(saved.easRefreshToken)
        assertEquals(0L, saved.easExpiresAtMs)
    }

    @Test
    fun two_callers_mint_one_party_token() {
        signedIn()
        val party = HoldingParty(200 to EOS_BODY)
        val keeper = keeper(party = party)
        val answers = arrayOfNulls<String>(2)

        val first = Thread { answers[0] = keeper.partyToken() }
        val second = Thread { answers[1] = keeper.partyToken() }
        first.start()
        assertTrue("the first caller reached the network", party.awaitFirstRequest())
        second.start()
        // The second caller now waits on the one lock, so it spends nothing.
        Thread.sleep(100)
        party.releaseFirstRequest()
        first.join(5000)
        second.join(5000)

        assertEquals("one token, not two", 1, party.requests.size)
        assertEquals("eas-1", answers[0])
        assertEquals("eas-1", answers[1])
    }

    @Test
    fun a_party_mint_failure_says_the_party_part_and_keeps_the_sign_in() {
        signedIn()
        val party = ScriptedParty(500 to "{}")
        val keeper = keeper(party = party)

        assertNull(keeper.partyToken())
        assertEquals(SessionKeeper.PARTY_REFUSED, keeper.partyFailure)
        // A party failure is not a sign-in failure.
        assertNull("a party failure must not read as a sign-in failure", keeper.lastFailure)
        assertFalse(
            "a party failure must not tell him to sign in again: " + keeper.partyFailure,
            keeper.partyFailure!!.contains("sign in again", ignoreCase = true)
        )
        assertTrue(keeper.partyFailure!!.contains("party"))
        // The Epic sign-in is a separate thing, and it still answers without a request.
        assertEquals("eg1~old", keeper.epicToken())
        assertNull(store.read()!!.easAccessToken)
        // Do not spin: the next call inside the wait sends nothing.
        assertNull(keeper.partyToken())
        assertEquals(1, party.requests.size)
    }

    @Test
    fun a_party_failure_is_tried_again_after_the_short_wait() {
        signedIn()
        val party = ScriptedParty(500 to "{}", 200 to EOS_BODY)
        val keeper = keeper(party = party)

        assertNull(keeper.partyToken())
        assertEquals(1, party.requests.size)
        assertNull(keeper.partyToken())
        assertEquals(1, party.requests.size)

        clock += SessionKeeper.PARTY_RETRY_AFTER_MS
        assertEquals("a later call mints again", "eas-1", keeper.partyToken())
        assertNull(keeper.partyFailure)
        assertEquals(2, party.requests.size)
    }

    @Test
    fun opening_the_party_tab_forgets_the_failure_at_once() {
        signedIn()
        val party = ScriptedParty(500 to "{}", 200 to EOS_BODY)
        val keeper = keeper(party = party)

        assertNull(keeper.partyToken())
        assertNull(keeper.partyToken())
        assertEquals(1, party.requests.size)

        keeper.retryParty()
        assertEquals("eas-1", keeper.partyToken())
        assertNull(keeper.partyFailure)
        assertEquals(2, party.requests.size)
    }

    @Test
    fun a_refused_party_call_mints_one_fresh_party_token() {
        signedIn()
        val second = EOS_BODY.replace("eas-1", "eas-2")
        val party = ScriptedParty(200 to EOS_BODY, 200 to second)
        val keeper = keeper(party = party)

        assertEquals("eas-1", keeper.partyToken())
        assertEquals("eas-2", keeper.renewPartyToken())
        assertEquals(2, party.requests.size)
        assertEquals("eas-2", store.read()!!.easAccessToken)
    }

    @Test
    fun a_party_refusal_does_not_block_quests_profile_locker_and_shop() {
        signedIn()
        val party = ScriptedParty(401 to REFUSED)
        val keeper = keeper(party = party, epic = ScriptedEpic(200 to REFRESHED_EPIC))

        assertNull(keeper.partyToken())
        assertEquals(SessionKeeper.PARTY_REFUSED, keeper.partyFailure)
        assertNull("the party refusal must not reach the other tabs", keeper.lastFailure)

        assertEquals("eg1~old", keeper.epicToken())
        clock += 7_200_000L
        assertEquals("the Epic renewal still works", "eg1~new", keeper.epicToken())
        assertNull(keeper.lastFailure)
    }

    @Test
    fun the_log_line_names_the_step_the_status_and_epic_code() {
        signedIn()
        val party = ScriptedParty(403 to REFUSED)
        val keeper = keeper(party = party)

        assertNull(keeper.partyToken())

        val line = logs.first { it.contains("the party token") }
        assertTrue("the status: $line", line.contains("HTTP 403"))
        assertTrue(
            "Epic's own code: $line",
            line.contains("errors.com.epicgames.eos.auth.external.invalid_token")
        )
    }
}
