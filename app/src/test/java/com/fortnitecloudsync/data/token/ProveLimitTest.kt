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

/**
 * The launch check cannot hold the app for ever.
 *
 * The check used to be three blocking calls with no limit of its own, and a stalled
 * connection meant `prove()` never returned. The view model then kept `isLoading`
 * true, the Sign in button stayed disabled, and he could not sign in at all.
 *
 * These tests pin the fix: a stalled check ends as "not checked", the saved sign-in
 * is kept, and nothing is named ended.
 */

private const val SAFE_ACCOUNT_ID = "0123456789abcdef0123456789abcdef"
private const val SAFE_ACCESS = "eg1~saved"
private const val SAFE_REFRESH = "rt-saved"

/** A transport that sleeps before it answers, as a stalled connection does. */
private class StalledTransport(private val sleepMs: Long) : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse {
        Thread.sleep(sleepMs)
        return EpicResponse(200, """{"account_id":"$SAFE_ACCOUNT_ID"}""")
    }
}

/** The party half is not part of the launch check. */
private class SilentParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(500, "")
}

private fun liveSaved(now: Long) = SavedTokens(
    accountId = SAFE_ACCOUNT_ID,
    epicAccessToken = SAFE_ACCESS,
    epicRefreshToken = SAFE_REFRESH,
    epicExpiresAtMs = now + 3_600_000L,
    epicRefreshExpiresAtMs = now + 7_200_000L
)

/** A store whose clear blocks while holding the token lock, as a slow disk write does. */
private class BlockingClearStore(initial: SavedTokens) : TokenStore {
    @Volatile
    private var held: SavedTokens? = initial
    val inClear = java.util.concurrent.CountDownLatch(1)
    val releaseClear = java.util.concurrent.CountDownLatch(1)

    override fun read(): SavedTokens? = held

    override fun write(tokens: SavedTokens) {
        if (tokens.accountId.isNullOrBlank() && tokens.epicRefreshToken.isNullOrBlank()) {
            inClear.countDown()
            releaseClear.await(2, java.util.concurrent.TimeUnit.SECONDS)
        }
        held = tokens
    }
}

class ProveLimitTest {

    @Test
    fun aStalledCheckGivesUpAsNotChecked() {
        val now = 1_000_000L
        val store = MemoryTokenStore(liveSaved(now))
        val session = SessionKeeper(
            store = store,
            epicTransport = StalledTransport(sleepMs = 3_000L),
            partyTransport = SilentParty(),
            now = { now },
            log = {},
            proveLimitMs = 150L
        )

        val startedAt = System.currentTimeMillis()
        val proof = session.prove()
        val took = System.currentTimeMillis() - startedAt

        // "Not checked" is not a refusal: the sign-in is kept, and nothing is ended.
        assertEquals(SignInProof.UNREACHABLE, proof)
        assertTrue("the check waited $took ms", took < 1_500L)
        assertTrue("the saved sign-in must be kept", session.hasSignIn())
        assertNotNull("the saved token must still be there", store.read()?.epicAccessToken)
        assertNull("nothing may be named ended", session.endedSentence)
    }

    @Test
    fun aCheckThatClearedJustBeforeTheTimeoutIsRejectedNotUnreachable() {
        val now = 1_000_000L
        val store = BlockingClearStore(liveSaved(now))
        val refused = object : EpicTransport {
            override fun send(request: EpicRequest): EpicResponse = EpicResponse(401, "{}")
        }
        val session = SessionKeeper(
            store = store,
            epicTransport = refused,
            partyTransport = SilentParty(),
            now = { now },
            log = {},
            proveLimitMs = 50L
        )
        var answer: SignInProof? = null
        val caller = Thread { answer = session.prove() }
        caller.start()
        assertTrue("the worker did not reach the clear", store.inClear.await(2, java.util.concurrent.TimeUnit.SECONDS))
        // Let the 50 ms prove limit pass while the worker holds the token lock
        // inside the clear. The prove caller now waits for that same lock.
        Thread.sleep(150L)
        store.releaseClear.countDown()
        caller.join(3_000)

        assertEquals("a clear that succeeded before the timeout is REJECTED", SignInProof.REJECTED, answer)
        assertEquals("the sentence that explains the ended sign-in is kept", SessionKeeper.SIGN_IN_AGAIN, session.endedSentence)
        assertTrue("the saved tokens are cleared", store.read()?.accountId.isNullOrBlank())
    }

    @Test
    fun theAppGivesUpAfterFifteenSeconds() {
        assertEquals(15_000L, SessionKeeper.PROVE_LIMIT_MS)
    }

    @Test
    fun aCheckThatAnswersInTimeIsUnchanged() {
        val now = 1_000_000L
        val session = SessionKeeper(
            store = MemoryTokenStore(liveSaved(now)),
            epicTransport = StalledTransport(sleepMs = 0L),
            partyTransport = SilentParty(),
            now = { now },
            log = {},
            proveLimitMs = 5_000L
        )
        assertEquals(SignInProof.WORKING, session.prove())
    }
}
