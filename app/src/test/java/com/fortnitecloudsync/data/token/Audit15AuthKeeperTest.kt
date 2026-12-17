package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val AUDIT15_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val AUDIT15_DEVICE = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
private const val AUDIT15_SECRET = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"

private class Audit15NoParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

private class Audit15FailingTokenStore(initial: SavedTokens) : TokenStore {
    private var held: SavedTokens? = initial
    override fun read(): SavedTokens? = held
    override fun write(tokens: SavedTokens) {
        throw java.io.IOException("the token store could not be written")
    }
}

private class Audit15KeyStore(
    initial: DeviceKey?,
    var failClear: Boolean = false
) : DeviceKeyStore {
    private var held: DeviceKey? = initial
    override fun read(): DeviceKey? = held
    override fun write(key: DeviceKey) {
        held = key
    }
    override fun clear(): Boolean {
        if (failClear) return false
        held = null
        return true
    }
}

private fun audit15Saved(now: Long, expired: Boolean = true) = SavedTokens(
    accountId = AUDIT15_ACCOUNT,
    epicAccessToken = "eg1~old",
    epicRefreshToken = "rt-1",
    epicExpiresAtMs = if (expired) now - 1 else now + 3_600_000L,
    epicRefreshExpiresAtMs = Long.MAX_VALUE
)

/** Key is refused, the saved refresh call gets no answer, then a later refresh is dead. */
private class Audit15StaleRefusalEpic : EpicTransport {
    @Volatile var refreshDead: Boolean = false
    @Volatile var verifyStatus: Int = 401

    override fun send(request: EpicRequest): EpicResponse {
        val body = request.body.orEmpty()
        return when {
            request.url.endsWith("/account/api/oauth/verify") -> EpicResponse(verifyStatus, "{}")
            body.contains("grant_type=device_auth") -> EpicResponse(401, """{"errorCode":"invalid_grant"}""")
            body.contains("grant_type=refresh_token") -> {
                if (refreshDead) EpicResponse(401, """{"errorCode":"invalid_grant"}""")
                else throw java.io.IOException("no answer")
            }
            else -> EpicResponse(500, "")
        }
    }
}

private class Audit15Key401Epic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse =
        if (request.body.orEmpty().contains("grant_type=device_auth")) {
            EpicResponse(401, """{"errorCode":"invalid_grant"}""")
        } else {
            EpicResponse(500, "")
        }
}

class Audit15AuthKeeperTest {

    @Test
    fun finding_8_token_clear_failure_names_only_the_token_store_failure() {
        val store = Audit15FailingTokenStore(audit15Saved(1_000L, expired = false))
        val keys = MemoryDeviceKeyStore(DeviceKey(AUDIT15_DEVICE, AUDIT15_ACCOUNT, AUDIT15_SECRET))
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = Audit15StaleRefusalEpic(),
            partyTransport = Audit15NoParty(),
            now = { 1_000L },
            log = {}
        )

        val failure: ForgetDeviceClearException? = try {
            keeper.forgetDevice()
            null
        } catch (e: ForgetDeviceClearException) {
            e
        }

        assertTrue("a failed forget must throw the typed exception", failure != null)
        assertFalse("the token store clear failed", failure!!.tokensCleared)
        assertTrue("the key clear still succeeded", failure.keyCleared)
        assertNull("the key was removed", keys.read())
        assertEquals(
            SignInWords.DEVICE_SIGN_IN_NOT_REMOVED,
            SignInWords.forgetDeviceFailure(failure.tokensCleared, failure.keyCleared)
        )
        assertFalse(
            "a token-store failure must not say the key remained",
            SignInWords.forgetDeviceFailure(false, true).contains("device key", ignoreCase = true)
        )
    }

    @Test
    fun finding_8_key_clear_failure_keeps_the_key_sentence() {
        val store = MemoryTokenStore(audit15Saved(1_000L, expired = false))
        val keys = Audit15KeyStore(
            DeviceKey(AUDIT15_DEVICE, AUDIT15_ACCOUNT, AUDIT15_SECRET),
            failClear = true
        )
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = Audit15StaleRefusalEpic(),
            partyTransport = Audit15NoParty(),
            now = { 1_000L },
            log = {}
        )

        val failure: ForgetDeviceClearException? = try {
            keeper.forgetDevice()
            null
        } catch (e: ForgetDeviceClearException) {
            e
        }

        assertTrue("a failed key clear must throw the typed exception", failure != null)
        assertTrue("the token store clear succeeded", failure!!.tokensCleared)
        assertFalse("the key clear failed", failure.keyCleared)
        assertEquals(
            SignInWords.DEVICE_KEY_NOT_REMOVED,
            SignInWords.forgetDeviceFailure(failure.tokensCleared, failure.keyCleared)
        )
    }

    @Test
    fun finding_8_both_failures_say_both_sentences() {
        val both = SignInWords.forgetDeviceFailure(tokensCleared = false, keyCleared = false)
        assertTrue(both.contains(SignInWords.DEVICE_KEY_NOT_REMOVED))
        assertTrue(both.contains(SignInWords.DEVICE_SIGN_IN_NOT_REMOVED))
        assertFalse(
            "the token sentence is not the key sentence",
            SignInWords.DEVICE_SIGN_IN_NOT_REMOVED.contains("device key", ignoreCase = true)
        )
    }

    @Test
    fun finding_9_stale_key_refusal_is_not_reused_when_the_next_attempt_used_no_key() {
        val now = 1_700_000_000_000L
        val store = MemoryTokenStore(audit15Saved(now))
        val keys = MemoryDeviceKeyStore(DeviceKey(AUDIT15_DEVICE, AUDIT15_ACCOUNT, AUDIT15_SECRET))
        val epic = Audit15StaleRefusalEpic()
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = Audit15NoParty(),
            now = { now },
            log = {}
        )

        // The key is refused and the saved refresh call gets no answer. The key
        // is gone, but the old refusal is still remembered in this process.
        assertNull(keeper.epicToken())
        assertNull("the refused key is removed", keys.read())
        assertEquals(SessionKeeper.SIGN_IN_UNPROVED, keeper.lastFailure)

        // A later attempt tries only the saved refresh token and Epic refuses it.
        epic.refreshDead = true
        assertNull(keeper.epicToken())
        assertEquals(
            "a dead refresh token must not be blamed on a key this attempt did not try",
            SessionKeeper.SIGN_IN_AGAIN,
            keeper.lastFailure
        )
    }

    @Test
    fun finding_9_launch_proof_does_not_say_key_refused_when_no_key_was_tried() {
        val now = 1_700_000_000_000L
        val store = MemoryTokenStore(audit15Saved(now))
        val keys = MemoryDeviceKeyStore(DeviceKey(AUDIT15_DEVICE, AUDIT15_ACCOUNT, AUDIT15_SECRET))
        val epic = Audit15StaleRefusalEpic()
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = Audit15NoParty(),
            now = { now },
            log = {}
        )

        assertNull(keeper.epicToken())
        assertNull("the refused key is removed", keys.read())
        // Give the same sign-in a token that needs the verify call, whose 401
        // then reaches the launch check with no key available.
        store.write(audit15Saved(now, expired = false))
        epic.verifyStatus = 401

        assertEquals(SignInProof.REJECTED, keeper.prove())
        assertEquals(
            "the proof must not report a key refusal for a key it did not try",
            SessionKeeper.SIGN_IN_AGAIN,
            keeper.endedSentence
        )
    }

    @Test
    fun finding_9_clearing_the_key_resets_the_key_refusal() {
        val store = MemoryTokenStore(audit15Saved(1_000L))
        val keys = MemoryDeviceKeyStore(DeviceKey(AUDIT15_DEVICE, AUDIT15_ACCOUNT, AUDIT15_SECRET))
        val session = DeviceKeySession(
            tokens = store,
            keys = keys,
            transport = Audit15Key401Epic(),
            now = { 1_000L },
            log = {}
        )

        assertNull(session.renew(AUDIT15_ACCOUNT))
        assertTrue("the refused key was not recorded", session.refused)
        assertNull("the refused key was not removed", keys.read())

        assertTrue(session.clear())
        assertFalse("clearing the key must reset the stale refusal", session.refused)
    }
}
