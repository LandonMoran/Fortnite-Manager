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

private class DeviceAnsweringEpic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private class DeviceKeySilentParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(500, "")
}

private const val KEY_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val KEY_DEVICE = "dev-sign-in-only"
private const val KEY_SECRET = "secret-sign-in-only"
private const val KEY_CREATED =
    """{"deviceId":"$KEY_DEVICE","accountId":"$KEY_ACCOUNT","secret":"$KEY_SECRET"}"""
private const val KEY_VERIFIED = """{"token":"eg1~old"}"""
private const val EXCHANGE_OK = """{"code":"one-time-code"}"""
private const val ANDROID_OK = """{"access_token":"android-token","expires_in":7200}"""

/**
 * The device key at sign-in and on the first run with a saved session: create or
 * keep it, retry once on failure, and say one plain sentence.
 */
class DeviceKeySignInTest {

    private var clock = 1_700_000_000_000L
    private val logs = mutableListOf<String>()

    private fun keeper(
        store: MemoryTokenStore,
        keys: MemoryDeviceKeyStore,
        epic: EpicTransport
    ) = SessionKeeper(
        store = store,
        deviceKeyStore = keys,
        epicTransport = epic,
        partyTransport = DeviceKeySilentParty(),
        now = { clock },
        log = { logs.add(it) }
    )

    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }

    @Test
    fun a_sign_in_that_changes_during_key_creation_stops_without_a_retry_or_failure_line() {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = KEY_ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L
            )
        )
        val keys = MemoryDeviceKeyStore()
        val epic = ChangingSignInEpic(store)
        val session = DeviceKeySession(
            tokens = store,
            keys = keys,
            transport = epic,
            now = { clock },
            log = { logs.add(it) }
        )

        session.ensure("eg1~old", KEY_ACCOUNT, "rt-old")

        assertEquals("one attempt only, with no second exchange or create", 3, epic.requests.size)
        assertNull("no key is kept for the old sign-in", keys.read())
        assertNull("no failure line is said after the sign-in changed", session.takeLine())
        assertTrue(logs.any { it.contains("sign-in changed") })
        assertFalse(logs.any { it.contains("could not be made") })
    }

    @Test
    fun a_late_old_sign_in_does_not_clear_a_new_sign_ins_key() {
        val otherAccount = "fedcba9876543210fedcba9876543210"
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = otherAccount,
                epicAccessToken = "eg1~new",
                epicRefreshToken = "rt-new",
                epicExpiresAtMs = clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L
            )
        )
        val newKey = DeviceKey("dev-new", otherAccount, "secret-new")
        val keys = MemoryDeviceKeyStore(newKey)
        val epic = DeviceAnsweringEpic(500 to "")
        val session = DeviceKeySession(
            tokens = store,
            keys = keys,
            transport = epic,
            now = { clock },
            log = { logs.add(it) }
        )

        session.ensure("eg1~old", KEY_ACCOUNT, "rt-old")

        assertEquals("the old sign-in made no request", 0, epic.requests.size)
        assertEquals("the new sign-in's key was cleared", newKey, keys.read())
        assertNull("no failure line is said for the old sign-in", session.takeLine())
        assertTrue(logs.any { it.contains("sign-in changed") })
    }

    @Test
    fun a_failed_sign_in_key_is_tried_once_more_then_said_in_one_sentence() {
        val store = MemoryTokenStore()
        val keys = MemoryDeviceKeyStore()
        val epic = DeviceAnsweringEpic(400 to "{}", 400 to "{}")
        val keeper = keeper(store, keys, epic)

        keeper.saveSignIn("eg1~new", "rt-1", KEY_ACCOUNT, 7200, 86400)
        awaitTrue { epic.requests.size >= 2 && logs.any { it.contains("could not be made") } }

        assertEquals("one create and one retry", 2, epic.requests.size)
        assertNull(keys.read())
        assertTrue(keeper.hasSignIn())
        assertEquals(SessionKeeper.DEVICE_KEY_FAILED, keeper.takeDeviceKeySentence())
        assertTrue(logs.any { it.contains("could not be made") })
        assertTrue("the secret must never be logged: $logs", logs.none { it.contains(KEY_SECRET) })
    }

    @Test
    fun a_failed_sign_in_key_that_works_on_the_retry_is_kept() {
        val store = MemoryTokenStore()
        val keys = MemoryDeviceKeyStore()
        val epic = DeviceAnsweringEpic(
            200 to EXCHANGE_OK, 200 to ANDROID_OK, 400 to "{}",
            200 to EXCHANGE_OK, 200 to ANDROID_OK, 200 to KEY_CREATED
        )
        val keeper = keeper(store, keys, epic)

        keeper.saveSignIn("eg1~new", "rt-1", KEY_ACCOUNT, 7200, 86400)
        awaitTrue { epic.requests.size >= 6 && keys.read() != null }

        assertEquals("one create and one retry", 6, epic.requests.size)
        val key = keys.read()
        assertNotNull("the retry's key is stored", key)
        assertEquals(KEY_DEVICE, key?.deviceId)
        assertEquals(KEY_ACCOUNT, key?.accountId)
        assertNull(keeper.takeDeviceKeySentence())
    }

    @Test
    fun the_first_run_with_a_saved_session_creates_the_missing_key() {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = KEY_ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-1",
                epicExpiresAtMs = clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L
            )
        )
        val keys = MemoryDeviceKeyStore()
        val epic = DeviceAnsweringEpic(
            200 to KEY_VERIFIED, 200 to EXCHANGE_OK, 200 to ANDROID_OK, 200 to KEY_CREATED
        )
        val keeper = keeper(store, keys, epic)

        assertEquals(SignInProof.WORKING, keeper.prove())

        // Key creation runs on its own daemon thread, so the proof does not wait for it.
        val deadline = System.currentTimeMillis() + 3_000
        while (keys.read() == null && System.currentTimeMillis() < deadline) Thread.sleep(10)

        assertEquals("verify, exchanges, then one key create", 4, epic.requests.size)
        assertTrue(epic.requests[0].url.endsWith(SessionKeeper.VERIFY_PATH))
        assertTrue(epic.requests[1].url.endsWith("/account/api/oauth/exchange"))
        assertTrue(epic.requests[3].url.endsWith("/account/api/public/account/$KEY_ACCOUNT/deviceAuth"))
        assertNotNull("the first-run key is kept", keys.read())
        assertEquals(KEY_SECRET, keys.read()?.secret)
        assertTrue("the key values are never logged", logs.none { it.contains(KEY_SECRET) })
    }

    @Test
    fun a_slow_first_run_key_does_not_hold_the_proof() {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = KEY_ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-1",
                epicExpiresAtMs = clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L
            )
        )
        val keys = MemoryDeviceKeyStore()
        val exchangeStarted = CountDownLatch(1)
        val releaseExchange = CountDownLatch(1)
        val epic = BlockingKeyEpic(exchangeStarted, releaseExchange)
        val keeper = keeper(store, keys, epic)

        try {
            val startedAt = System.nanoTime()
            assertEquals(SignInProof.WORKING, keeper.prove())
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            assertTrue("the proof waited for key creation: $elapsedMs ms", elapsedMs < 1_500)
            assertTrue("the background key did not start", exchangeStarted.await(2, TimeUnit.SECONDS))
        } finally {
            releaseExchange.countDown()
        }
        val deadline = System.currentTimeMillis() + 2_000
        while (keys.read() == null && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertNotNull("the background key was not kept", keys.read())
    }
}

private class ChangingSignInEpic(
    private val store: MemoryTokenStore
) : EpicTransport {
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        return when {
            request.url.endsWith("/account/api/oauth/exchange") -> EpicResponse(200, EXCHANGE_OK)
            request.url.endsWith("/account/api/oauth/token") -> EpicResponse(200, ANDROID_OK)
            request.url.endsWith("/deviceAuth") -> {
                store.write(
                    SavedTokens(
                        accountId = KEY_ACCOUNT,
                        epicRefreshToken = "rt-new"
                    )
                )
                EpicResponse(200, KEY_CREATED)
            }
            else -> EpicResponse(500, "")
        }
    }
}

private class BlockingKeyEpic(
    private val exchangeStarted: CountDownLatch,
    private val releaseExchange: CountDownLatch
) : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = when {
        request.url.endsWith(SessionKeeper.VERIFY_PATH) -> EpicResponse(200, KEY_VERIFIED)
        request.url.endsWith("/account/api/oauth/exchange") -> {
            exchangeStarted.countDown()
            releaseExchange.await(5, TimeUnit.SECONDS)
            EpicResponse(200, EXCHANGE_OK)
        }
        request.url.contains("/oauth/token") -> EpicResponse(200, ANDROID_OK)
        request.url.endsWith("/account/api/public/account/$KEY_ACCOUNT/deviceAuth") ->
            EpicResponse(200, KEY_CREATED)
        else -> EpicResponse(500, "")
    }
}
