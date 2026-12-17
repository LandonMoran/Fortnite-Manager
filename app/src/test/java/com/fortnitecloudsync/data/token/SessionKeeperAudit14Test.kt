package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val AUDIT14_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val AUDIT14_DEVICE = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
private const val AUDIT14_SECRET = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"

private class Audit14KeyStore(initial: DeviceKey?) : DeviceKeyStore {
    var key: DeviceKey? = initial
    var failClear: Boolean = false

    override fun read(): DeviceKey? = key

    override fun write(key: DeviceKey) {
        this.key = key
    }

    override fun clear(): Boolean {
        if (failClear) return false
        key = null
        return true
    }
}

private class Audit14NoParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

private class Audit14RefuseThenRefreshEpic : EpicTransport {
    @Volatile var failRefreshWithNetwork: Boolean = false

    override fun send(request: EpicRequest): EpicResponse = when {
        request.body?.contains("grant_type=device_auth") == true ->
            EpicResponse(401, """{"errorCode":"invalid_grant"}""")
        request.body?.contains("grant_type=refresh_token") == true -> {
            if (failRefreshWithNetwork) throw java.io.IOException("no answer")
            EpicResponse(
                200,
                """{"access_token":"eg1~fresh","refresh_token":"rt-2","expires_in":7200,"refresh_expires_in":86400}"""
            )
        }
        else -> EpicResponse(500, "")
    }
}

class SessionKeeperAudit14Test {

    @Test
    fun a_pending_key_clear_is_retried_at_launch_before_any_sign_in() {
        val store = MemoryTokenStore(SavedTokens(deviceKeyClearPending = true))
        val keys = Audit14KeyStore(DeviceKey(AUDIT14_DEVICE, AUDIT14_ACCOUNT, AUDIT14_SECRET))

        SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = Audit14RefuseThenRefreshEpic(),
            partyTransport = Audit14NoParty(),
            now = { 1_000L },
            log = {}
        )

        assertNull("the pending key was not cleared at launch", keys.read())
        assertFalse(
            "the pending flag was not cleared after the key was removed",
            store.read()?.deviceKeyClearPending == true
        )
    }

    @Test
    fun a_pending_key_clear_that_fails_again_stays_pending() {
        val store = MemoryTokenStore(SavedTokens(deviceKeyClearPending = true))
        val keys = Audit14KeyStore(DeviceKey(AUDIT14_DEVICE, AUDIT14_ACCOUNT, AUDIT14_SECRET))
        keys.failClear = true

        SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = Audit14RefuseThenRefreshEpic(),
            partyTransport = Audit14NoParty(),
            now = { 1_000L },
            log = {}
        )

        assertNotNull("a failed launch clear must keep the key", keys.read())
        assertTrue(
            "a failed launch clear must keep the pending flag",
            store.read()?.deviceKeyClearPending == true
        )
    }

    @Test
    fun a_saved_refresh_token_success_resets_a_stale_key_refusal() {
        var clock = 1_700_000_000_000L
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = AUDIT14_ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-1",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = Long.MAX_VALUE
            )
        )
        val keys = Audit14KeyStore(DeviceKey(AUDIT14_DEVICE, AUDIT14_ACCOUNT, AUDIT14_SECRET))
        val epic = Audit14RefuseThenRefreshEpic()
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = epic,
            partyTransport = Audit14NoParty(),
            now = { clock },
            log = {}
        )

        // The saved key is refused, then the saved refresh token succeeds.
        assertEquals("eg1~fresh", keeper.epicToken())
        assertNull("the refused key was not cleared", keys.read())
        assertEquals("rt-2", store.read()?.epicRefreshToken)

        // The new access token now expires and the network fails.
        clock += 10_000_000L
        epic.failRefreshWithNetwork = true
        assertNull("the expired token must not be renewed", keeper.epicToken())
        assertEquals(
            "a network failure must not reuse the stale key refusal",
            SessionKeeper.SIGN_IN_UNPROVED,
            keeper.lastFailure
        )

        // The launch proof must keep the valid saved sign-in, not clear it.
        assertEquals(SignInProof.UNREACHABLE, keeper.prove())
        assertEquals(
            "the valid saved sign-in was cleared as rejected",
            AUDIT14_ACCOUNT,
            store.read()?.accountId
        )
        assertEquals("rt-2", store.read()?.epicRefreshToken)
    }
}
