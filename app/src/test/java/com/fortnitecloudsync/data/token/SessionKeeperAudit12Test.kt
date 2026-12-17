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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val AUDIT_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val AUDIT_OTHER = "fedcba9876543210fedcba9876543210"
private const val AUDIT_DEVICE = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
private const val AUDIT_SECRET = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"

private class AuditNoEpic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = EpicResponse(200, "{}")
}

private class AuditNoParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

private class AuditFailingTokenStore(initial: SavedTokens) : TokenStore {
    private var held: SavedTokens? = initial
    override fun read(): SavedTokens? = held
    override fun write(tokens: SavedTokens) {
        throw java.io.IOException("the token store could not be written")
    }
}

private class AuditKeyStore(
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

private class AuditKeyEpic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = when {
        request.url.endsWith("/account/api/oauth/exchange") ->
            EpicResponse(200, """{"code":"code-1"}""")
        request.url.endsWith("/account/api/oauth/token") ->
            EpicResponse(200, """{"access_token":"android-bearer","refresh_token":"android-rt","expires_in":7200}""")
        request.url.endsWith("/deviceAuth") ->
            EpicResponse(200, """{"deviceId":"dev-new","accountId":"$AUDIT_ACCOUNT","secret":"secret-new"}""")
        else -> EpicResponse(500, "")
    }
}

private fun auditSaved(account: String = AUDIT_ACCOUNT, refresh: String = "rt-old") = SavedTokens(
    accountId = account,
    epicAccessToken = "eg1~old",
    epicRefreshToken = refresh,
    epicExpiresAtMs = 1L,
    epicRefreshExpiresAtMs = Long.MAX_VALUE
)

class SessionKeeperAudit12Test {

    @Test
    fun sign_out_reports_token_clear_and_remembers_the_failed_key_clear() {
        val logs = mutableListOf<String>()
        val store = MemoryTokenStore(auditSaved())
        val keys = AuditKeyStore(DeviceKey(AUDIT_DEVICE, AUDIT_ACCOUNT, AUDIT_SECRET), failClear = true)
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = AuditNoEpic(),
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = { logs.add(it) }
        )

        assertTrue("the tokens were cleared, so sign-out is reported true", keeper.signOut())
        assertTrue("the tokens are gone from the store", store.read()?.accountId.isNullOrBlank())
        assertNotNull("the key is still on the phone", keys.read())
        assertTrue("the failed key clear is pending for the next sign-in", store.read()?.deviceKeyClearPending == true)
        assertTrue(logs.any { it.contains("could not clear the saved device key") })
    }

    @Test
    fun a_pending_key_clear_survives_a_restart_and_is_finished_by_the_next_sign_in() {
        val store = MemoryTokenStore(auditSaved())
        val keys = AuditKeyStore(DeviceKey(AUDIT_DEVICE, AUDIT_ACCOUNT, AUDIT_SECRET), failClear = true)
        val first = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = AuditKeyEpic(),
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = {}
        )
        assertTrue(first.signOut())
        assertTrue("the pending flag is saved with the token record", store.read()?.deviceKeyClearPending == true)

        // A new launch builds a new keeper from the same saved record.
        val second = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = AuditKeyEpic(),
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = {}
        )
        assertTrue(second.saveSignIn("eg1~old", "rt-1", AUDIT_ACCOUNT))
        val deadline = System.currentTimeMillis() + 3_000
        while ((keys.read()?.deviceId != "dev-new" || store.read()?.deviceKeyClearPending == true) &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals("the old key was replaced after the restart", "dev-new", keys.read()?.deviceId)
        assertFalse("the pending flag is cleared after the key is replaced", store.read()?.deviceKeyClearPending == true)
    }

    @Test
    fun forget_this_device_fails_when_the_key_clear_is_not_confirmed() {
        val store = MemoryTokenStore(auditSaved())
        val keys = AuditKeyStore(DeviceKey(AUDIT_DEVICE, AUDIT_ACCOUNT, AUDIT_SECRET), failClear = true)
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = AuditNoEpic(),
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = {}
        )

        var failed = false
        try {
            keeper.forgetDevice()
        } catch (e: java.io.IOException) {
            failed = true
        }
        assertTrue("a failed key clear must not be reported as success", failed)
        assertNotNull(keys.read())
    }

    @Test
    fun the_next_sign_in_replaces_a_key_whose_clear_failed() {
        val store = MemoryTokenStore()
        val keys = AuditKeyStore(DeviceKey(AUDIT_DEVICE, AUDIT_ACCOUNT, AUDIT_SECRET), failClear = true)
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = AuditKeyEpic(),
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = {}
        )

        assertTrue("the sign-out clears the tokens", keeper.signOut())
        assertTrue(keeper.saveSignIn("eg1~old", "rt-1", AUDIT_ACCOUNT))
        val deadline = System.currentTimeMillis() + 3_000
        while ((keys.read()?.deviceId != "dev-new" || store.read()?.deviceKeyClearPending == true) &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals("the old key was replaced on the next sign-in", "dev-new", keys.read()?.deviceId)
        assertFalse("the pending flag ends after the replace", store.read()?.deviceKeyClearPending == true)
    }

    @Test
    fun a_clear_that_fails_returns_unreachable_not_rejected() {
        val store = AuditFailingTokenStore(auditSaved())
        val epic = object : EpicTransport {
            override fun send(request: EpicRequest): EpicResponse = EpicResponse(401, "{}")
        }
        val keeper = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = {}
        )

        assertEquals(SignInProof.UNREACHABLE, keeper.prove())
        assertTrue("the sign-in is still on disk", keeper.hasSignIn())
        assertNull(keeper.endedSentence)
    }

    @Test
    fun a_late_clear_after_timeout_does_not_clear_a_new_sign_in() {
        val store = MemoryTokenStore(auditSaved())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val epic = object : EpicTransport {
            override fun send(request: EpicRequest): EpicResponse {
                started.countDown()
                release.await(2, TimeUnit.SECONDS)
                return EpicResponse(401, "{}")
            }
        }
        val keeper = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = AuditNoParty(),
            now = { 1_000L },
            log = {},
            proveLimitMs = 50L
        )

        assertEquals(SignInProof.UNREACHABLE, keeper.prove())
        assertTrue(started.await(2, TimeUnit.SECONDS))
        // A new sign-in lands while the abandoned check is still blocked.
        store.write(auditSaved(AUDIT_OTHER, "rt-new"))
        release.countDown()
        Thread.sleep(200)
        assertEquals("the new sign-in must survive the late clear", AUDIT_OTHER, store.read()?.accountId)
        assertEquals("rt-new", store.read()?.epicRefreshToken)
    }
}
