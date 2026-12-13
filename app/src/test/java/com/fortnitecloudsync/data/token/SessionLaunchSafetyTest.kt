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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * The launch safety of the saved sign-in, proved.
 *
 * The rules these tests pin:
 *
 * * a failed renewal can never hide a token that is still good, and it can never
 *   latch the renewal shut for the rest of the process;
 * * the saved key is tried before anything is wiped, and only a key Epic itself
 *   refused is wiped;
 * * two screens that ask for the token at the same moment get one renewal, not
 *   two, so one code or one refresh token is never spent twice.
 */

private const val SAFE_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val SAFE_DEVICE = "dev-safe-1"
private const val SAFE_SECRET = "s3cr3t-safe-1"
private const val SAFE_EG1 = "eg1~safe"
private const val SAFE_NEW_EG1 = "eg1~renewed"

private const val SAFE_REFRESHED =
    """{"access_token":"$SAFE_NEW_EG1","refresh_token":"rt-2",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

/** What the saved key mints: an Android bearer, which is traded for an eg1 token. */
private const val SAFE_DEVICE_BEARER =
    """{"access_token":"android-bearer-safe","refresh_token":"android-rt-safe",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

private const val SAFE_CODE = """{"code":"code-safe"}"""

private const val SAFE_TRADED =
    """{"access_token":"$SAFE_NEW_EG1","expires_in":7200}"""

/** An answer for one request: a status and a body. */
private typealias Answer = Pair<Int, String>

/** An Epic transport that answers from a lambda, counts every call, and can be slow. */
private class ScriptedEpicTransport(
    private val answer: (EpicRequest) -> Answer,
    private val delayMs: Long = 0L
) : EpicTransport {
    val requests: MutableList<EpicRequest> = Collections.synchronizedList(mutableListOf())

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        if (delayMs > 0L) Thread.sleep(delayMs)
        val (status, body) = answer(request)
        return EpicResponse(status, body)
    }
}

/** A party transport that never answers anything useful. These tests do not use it. */
private class SilentPartyTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(500, "")
}

private fun saved(refreshExpiresAtMs: Long) = SavedTokens(
    accountId = SAFE_ACCOUNT,
    epicAccessToken = SAFE_EG1,
    epicRefreshToken = "old-refresh",
    epicExpiresAtMs = 1L,
    epicRefreshExpiresAtMs = refreshExpiresAtMs
)

/** A saved sign-in whose access token is spent but whose refresh token is still good. */
private fun expiringSaved() = saved(refreshExpiresAtMs = Long.MAX_VALUE)

/** A saved sign-in whose access token is spent and whose refresh token ran out. */
private fun spentSaved() = saved(refreshExpiresAtMs = 1L)

class SessionLaunchSafetyTest {

    // --- 11: the renewal latch -------------------------------------------

    @Test
    fun aGoodSavedTokenIsAnsweredAfterAFailedRenewal() {
        val clock = 1_000_000L
        val store = MemoryTokenStore(expiringSaved())
        val epic = ScriptedEpicTransport({ 500 to "" })
        val session = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        // The renewal fails, so the wait is open.
        assertNull(session.epicToken())
        assertNotNull(session.lastFailure)

        // Something else in the app saves a token that is good right now.
        store.write(expiringSaved().copy(epicAccessToken = SAFE_NEW_EG1, epicExpiresAtMs = clock + 3_600_000L))

        // A good token is answered at once. The latch is about the next token.
        assertEquals(SAFE_NEW_EG1, session.epicToken())
        assertEquals("no call for a token that is already good", 1, epic.requests.size)
    }

    @Test
    fun aFailedRenewalCannotBlockEveryLaterRenewal() {
        var clock = 1_000_000L
        val calls = AtomicInteger(0)
        val epic = ScriptedEpicTransport({
            if (calls.incrementAndGet() == 1) 500 to "" else 200 to SAFE_REFRESHED
        })
        val session = SessionKeeper(
            store = MemoryTokenStore(expiringSaved()),
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        assertNull(session.epicToken())
        assertNotNull(session.lastFailure)

        // The phone's clock is put back a little, as a time sync can do. The wait
        // is counted forward only, so it cannot stay open for ever.
        clock -= 60_000L
        assertEquals(SAFE_NEW_EG1, session.epicToken())
        assertEquals("the later call did reach Epic", 2, epic.requests.size)
        assertNull(session.lastFailure)
    }

    // --- 12: the saved key at launch --------------------------------------

    @Test
    fun aLaunchKeepsTheSavedKeyWhenEpicCannotBeReached() {
        val clock = 1_000_000L
        val keys = MemoryDeviceKeyStore(DeviceKey(SAFE_DEVICE, SAFE_ACCOUNT, SAFE_SECRET))
        val epic = ScriptedEpicTransport({ throw java.io.IOException("no route to host") })
        val session = SessionKeeper(
            store = MemoryTokenStore(spentSaved()),
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        // The launch tries the key, gets no answer, and proves nothing.
        assertEquals(SignInProof.UNREACHABLE, session.prove())
        assertNotNull("the saved key must never be wiped without proof", keys.read())
        assertEquals(SessionKeeper.SIGN_IN_UNPROVED, session.lastFailure)
        assertTrue(session.hasSignIn())
    }

    @Test
    fun aKeyEpicRefusedIsWipedAndTheSignInIsNamedEnded() {
        val clock = 1_000_000L
        val keys = MemoryDeviceKeyStore(DeviceKey(SAFE_DEVICE, SAFE_ACCOUNT, SAFE_SECRET))
        val epic = ScriptedEpicTransport({
            401 to """{"errorCode":"errors.com.epicgames.account.auth_token.invalid_grant"}"""
        })
        val session = SessionKeeper(
            store = MemoryTokenStore(spentSaved()),
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        // Epic refused the key itself, so that key is dead and only now is it wiped.
        assertEquals(SignInProof.REJECTED, session.prove())
        assertNull(keys.read())
        assertEquals(SessionKeeper.SIGN_IN_DEVICE_DEAD, session.endedSentence)
    }

    // --- 13: one lock around the token ------------------------------------

    @Test
    fun twoCallersAtOnceMintOneToken() {
        val clock = 1_000_000L
        val epic = ScriptedEpicTransport({ 200 to SAFE_REFRESHED }, delayMs = 60L)
        val session = SessionKeeper(
            store = MemoryTokenStore(expiringSaved()),
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        val answers: MutableList<String?> = Collections.synchronizedList(mutableListOf())
        val start = CountDownLatch(1)
        val workers = (1..2).map {
            Thread {
                start.await()
                answers.add(session.epicToken())
            }
        }
        workers.forEach { it.start() }
        start.countDown()
        workers.forEach { it.join(5_000L) }

        assertEquals(2, answers.size)
        assertEquals(listOf(SAFE_NEW_EG1, SAFE_NEW_EG1), answers.toList())
        assertEquals("one renewal for two callers", 1, epic.requests.size)
    }

    // --- 14: one network error is not a latch -----------------------------

    @Test
    fun aNetworkErrorDoesNotStopTheNextRenewalForTheRestOfTheRun() {
        val clock = 1_000_000L
        val epic = ScriptedEpicTransport({ 500 to "" })
        val session = SessionKeeper(
            store = MemoryTokenStore(expiringSaved()),
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        assertNull(session.epicToken())
        assertNotNull(session.lastFailure)

        // The same moment, no wait at all: a failed connection is not a refusal, so
        // the next call asks Epic again instead of sitting out the rest of the run.
        assertNull(session.epicToken())
        assertEquals("the second call did reach Epic", 2, epic.requests.size)
    }

    // --- 15: the launch check tries the key before it wipes ---------------

    @Test
    fun aRejectedLaunchCheckTriesTheSavedKeyBeforeTheSignInIsCleared() {
        val clock = 1_000_000L
        val keys = MemoryDeviceKeyStore(DeviceKey(SAFE_DEVICE, SAFE_ACCOUNT, SAFE_SECRET))
        val epic = ScriptedEpicTransport({ request ->
            val body = request.body.orEmpty()
            when {
                request.url.endsWith(SessionKeeper.VERIFY_PATH) -> 401 to ""
                body.startsWith("grant_type=device_auth") -> 200 to SAFE_DEVICE_BEARER
                body.startsWith("grant_type=exchange_code") -> 200 to SAFE_TRADED
                else -> 200 to SAFE_CODE
            }
        })
        val store = MemoryTokenStore(spentSaved())
        val session = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        // Epic refuses the token the check was given. The key gets one turn before
        // anything is thrown away, so a stale token alone no longer ends the sign-in.
        assertEquals(SignInProof.WORKING, session.prove())
        assertTrue("the saved sign-in is kept", session.hasSignIn())
        assertNotNull("the saved key is kept", keys.read())
        assertNotNull(store.read()?.epicRefreshToken)
        assertNull(session.lastFailure)
    }

    // --- 16: our own date is not Epic's refusal ---------------------------

    @Test
    fun aRefreshTokenItsDateSaysIsSpentIsStillSentToEpic() {
        val clock = 1_000_000L
        val epic = ScriptedEpicTransport({ 200 to SAFE_REFRESHED })
        val session = SessionKeeper(
            store = MemoryTokenStore(spentSaved()),
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        // The stored date has passed. That is the phone's guess, not Epic's answer,
        // so the token is sent and Epic decides. A wrong clock cannot end a sign-in.
        assertEquals(SAFE_NEW_EG1, session.epicToken())
        assertEquals("the refresh token was sent to Epic", 1, epic.requests.size)
        assertNull(session.lastFailure)
        assertTrue(session.hasSignIn())
    }

    // --- 17: a refused key is not kept ------------------------------------

    @Test
    fun aRefusedKeyIsClearedAndTheSignInNoLongerClaimsAKey() {
        val clock = 1_000_000L
        val keys = MemoryDeviceKeyStore(DeviceKey(SAFE_DEVICE, SAFE_ACCOUNT, SAFE_SECRET))
        val epic = ScriptedEpicTransport({ request ->
            val body = request.body.orEmpty()
            when {
                body.startsWith("grant_type=device_auth") -> 401 to ""
                body.startsWith("grant_type=refresh_token") -> 200 to SAFE_REFRESHED
                else -> 500 to ""
            }
        })
        val session = SessionKeeper(
            store = MemoryTokenStore(expiringSaved()),
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = SilentPartyTransport(),
            now = { clock },
            log = {}
        )

        // Epic refuses the key, and the saved refresh token still works. The refused
        // key is dead, so it is cleared at once: keeping it would make the app say
        // it will never ask again while a dead key stays on the phone.
        assertEquals(SAFE_NEW_EG1, session.epicToken())
        assertNull("a refused key must not be kept", keys.read())
        assertTrue("the sentence about the key must be true", !session.hasDeviceKey())
    }
}
