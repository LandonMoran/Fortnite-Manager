package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * The saved sign-in survives a slow start.
 *
 * A saved sign-in whose check times out is kept and checked again. Epic's real
 * refusal is still the only thing that clears it.
 */

private const val PERSIST_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val PERSIST_ACCESS = "eg1~saved"
private const val PERSIST_REFRESH = "rt-saved"
private const val PERSIST_BODY = """{"account_id":"$PERSIST_ACCOUNT"}"""

private class PersistSilentPartyTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(500, "")
}

private fun persistSaved(now: Long) = SavedTokens(
    accountId = PERSIST_ACCOUNT,
    epicAccessToken = PERSIST_ACCESS,
    epicRefreshToken = PERSIST_REFRESH,
    epicExpiresAtMs = now + 3_600_000L,
    epicRefreshExpiresAtMs = now + 7_200_000L
)

/** The first verify call hangs; later calls answer at once. */
private class HangingFirstVerifyTransport(private val sleepMs: Long) : EpicTransport {
    val calls = AtomicInteger(0)

    override fun send(request: EpicRequest): EpicResponse {
        if (calls.incrementAndGet() == 1) {
            Thread.sleep(sleepMs)
        }
        return EpicResponse(200, PERSIST_BODY)
    }
}

/** Every verify call hangs past the proof limit. */
private class HangingVerifyTransport(private val sleepMs: Long) : EpicTransport {
    val calls = AtomicInteger(0)

    override fun send(request: EpicRequest): EpicResponse {
        calls.incrementAndGet()
        Thread.sleep(sleepMs)
        return EpicResponse(200, PERSIST_BODY)
    }
}

/** Every verify call answers one fixed HTTP status at once. */
private class StatusVerifyTransport(private val status: Int) : EpicTransport {
    val calls = AtomicInteger(0)

    override fun send(request: EpicRequest): EpicResponse {
        calls.incrementAndGet()
        return EpicResponse(status, PERSIST_BODY)
    }
}

class SignInPersistenceTest {

    @Test
    fun a_timed_out_startup_check_retries_and_then_shows_working() = runBlocking {
        val now = 1_000_000L
        val store = MemoryTokenStore(persistSaved(now))
        val transport = HangingFirstVerifyTransport(sleepMs = 500L)
        val keeper = SessionKeeper(
            store = store,
            epicTransport = transport,
            partyTransport = PersistSilentPartyTransport(),
            now = { now },
            log = {},
            proveLimitMs = 50L
        )
        val retry = SavedSignInRetry(attempts = 3, pauseMs = 0L, pause = {})

        val proof = retry.prove(
            saved = true,
            proveOnce = {
                withContext(Dispatchers.IO) { keeper.prove() }
            }
        )

        assertEquals(
            "the first verify timed out and the later verify answered 200",
            SignInProof.WORKING,
            proof
        )
        assertEquals("two verify calls: one timed out, one answered", 2, transport.calls.get())
        assertTrue("the saved sign-in is still kept", keeper.hasSignIn())
        assertEquals(PERSIST_REFRESH, store.read()?.epicRefreshToken)
    }

    @Test
    fun the_saved_sign_in_is_kept_after_every_timeout() = runBlocking {
        val now = 1_000_000L
        val store = MemoryTokenStore(persistSaved(now))
        val transport = HangingVerifyTransport(sleepMs = 500L)
        val keeper = SessionKeeper(
            store = store,
            epicTransport = transport,
            partyTransport = PersistSilentPartyTransport(),
            now = { now },
            log = {},
            proveLimitMs = 40L
        )
        val retry = SavedSignInRetry(attempts = 3, pauseMs = 0L, pause = {})

        val proof = retry.prove(
            saved = true,
            proveOnce = {
                withContext(Dispatchers.IO) { keeper.prove() }
            }
        )

        assertEquals(SignInProof.UNREACHABLE, proof)
        assertEquals("all three attempts were made", 3, transport.calls.get())
        assertTrue("a timeout must never clear the saved sign-in", keeper.hasSignIn())
        assertEquals(PERSIST_ACCESS, store.read()?.epicAccessToken)
        assertEquals(PERSIST_REFRESH, store.read()?.epicRefreshToken)
        assertNull("a timeout must not name the sign-in ended", keeper.endedSentence)
    }

    @Test
    fun only_a_real_401_or_403_clears_the_saved_sign_in() = runBlocking {
        for (status in listOf(401, 403)) {
            val now = 1_000_000L
            val store = MemoryTokenStore(persistSaved(now))
            val transport = StatusVerifyTransport(status)
            val keeper = SessionKeeper(
                store = store,
                epicTransport = transport,
                partyTransport = PersistSilentPartyTransport(),
                now = { now },
                log = {}
            )
            val retry = SavedSignInRetry(attempts = 3, pauseMs = 0L, pause = {})

            val proof = retry.prove(
                saved = true,
                proveOnce = {
                    withContext(Dispatchers.IO) { keeper.prove() }
                }
            )

            assertEquals("HTTP $status is a refusal", SignInProof.REJECTED, proof)
            assertEquals("a refusal is final and is not retried", 1, transport.calls.get())
            assertFalse("HTTP $status clears the saved sign-in", keeper.hasSignIn())
            assertNull(store.read()?.epicRefreshToken)
        }
    }

    @Test
    fun a_server_error_is_not_a_refusal_and_never_clears_the_saved_sign_in() = runBlocking {
        val now = 1_000_000L
        val store = MemoryTokenStore(persistSaved(now))
        val transport = StatusVerifyTransport(500)
        val keeper = SessionKeeper(
            store = store,
            epicTransport = transport,
            partyTransport = PersistSilentPartyTransport(),
            now = { now },
            log = {}
        )
        val retry = SavedSignInRetry(attempts = 3, pauseMs = 0L, pause = {})

        val proof = retry.prove(
            saved = true,
            proveOnce = {
                withContext(Dispatchers.IO) { keeper.prove() }
            }
        )

        assertEquals(SignInProof.UNREACHABLE, proof)
        assertEquals(3, transport.calls.get())
        assertTrue(keeper.hasSignIn())
        assertEquals(PERSIST_REFRESH, store.read()?.epicRefreshToken)
    }

    @Test
    fun the_verify_call_keeps_python_bytes_and_fits_well_inside_the_limit() {
        val request = SessionRequests.verify(PERSIST_ACCESS)
        assertEquals("GET", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/verify",
            request.url
        )
        assertEquals(
            listOf("Authorization", "Accept", "User-Agent", "Accept-Encoding", "Connection"),
            request.headers.map { it.first }
        )
        assertEquals("bearer $PERSIST_ACCESS", request.headers.first().second)
        assertEquals(SessionRequests.VERIFY_CONNECT_TIMEOUT_MS, request.connectTimeoutMs)
        assertEquals(SessionRequests.VERIFY_READ_TIMEOUT_MS, request.readTimeoutMs)
        assertTrue(
            "one verify call must finish well inside the 15 second proof limit",
            request.connectTimeoutMs!! + request.readTimeoutMs!! <= 10_000
        )
        assertTrue(
            "one verify call must finish inside the proof limit",
            request.connectTimeoutMs!! + request.readTimeoutMs!! < SessionKeeper.PROVE_LIMIT_MS
        )
    }
}
