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

private const val TEST_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val TEST_DEVICE = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
private const val TEST_SECRET = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"

private class NoEpic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = EpicResponse(200, "{}")
}

private class NoParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

/** A token store that cannot write, as on a full disk or a broken keystore. */
private class FailingTokenStore(initial: SavedTokens) : TokenStore {
    private var held: SavedTokens? = initial
    override fun read(): SavedTokens? = held
    override fun write(tokens: SavedTokens) {
        throw java.io.IOException("the token store could not be written")
    }
}

class SignOutWriteFailureTest {

    @Test
    fun a_failed_clear_still_removes_the_device_key_and_keeps_sign_out_quiet() {
        val logs = mutableListOf<String>()
        val store = FailingTokenStore(
            SavedTokens(
                accountId = TEST_ACCOUNT,
                epicAccessToken = "eg1~test",
                epicRefreshToken = "rt-test",
                epicExpiresAtMs = 9_000_000_000_000L
            )
        )
        val keys = MemoryDeviceKeyStore(DeviceKey(TEST_DEVICE, TEST_ACCOUNT, TEST_SECRET))
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = NoEpic(),
            partyTransport = NoParty(),
            now = { 1_000L },
            log = { logs.add(it) }
        )

        assertFalse("the failed clear must report false", keeper.signOut())

        assertFalse("the device key must still be removed", keeper.hasDeviceKey())
        assertNull(keys.read())
        assertTrue("the failure is kept in the log", logs.any { it.contains("could not clear") })
        assertFalse("no token is in the log: $logs", logs.any { it.contains("rt-test") })
    }

    @Test
    fun forget_this_device_fails_when_the_saved_tokens_cannot_be_cleared() {
        val store = FailingTokenStore(
            SavedTokens(
                accountId = TEST_ACCOUNT,
                epicAccessToken = "eg1~test",
                epicRefreshToken = "rt-test",
                epicExpiresAtMs = 9_000_000_000_000L
            )
        )
        val keys = MemoryDeviceKeyStore(DeviceKey(TEST_DEVICE, TEST_ACCOUNT, TEST_SECRET))
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = NoEpic(),
            partyTransport = NoParty(),
            now = { 1_000L },
            log = {}
        )

        var failed = false
        try {
            keeper.forgetDevice()
        } catch (e: java.io.IOException) {
            failed = true
        }

        assertTrue("a failed token clear must not be reported as success", failed)
        assertNull("the device key is still removed", keys.read())
        assertTrue("the old saved tokens are still on disk", keeper.hasSignIn())
    }

    @Test
    fun a_failed_forced_renewal_mark_does_not_close_the_app() {
        val store = FailingTokenStore(
            SavedTokens(
                accountId = TEST_ACCOUNT,
                epicAccessToken = "eg1~test",
                epicRefreshToken = "rt-test",
                epicExpiresAtMs = 9_000_000_000_000L
            )
        )
        val keeper = SessionKeeper(
            store = store,
            epicTransport = NoEpic(),
            partyTransport = NoParty(),
            now = { 1_000L },
            log = {}
        )

        // The write fails, so the old token is returned without a crash.
        assertEquals("eg1~test", keeper.freshEpicToken())
    }
}
