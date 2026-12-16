package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.ui.AthenaQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * The device key, in the shapes it really meets: made once at a sign-in, then the
 * only way in.
 *
 * One renewal is the four proved calls: the Android `device_auth` grant, the
 * `GET` exchange, the `exchange_code` trade with `token_type=eg1`, and the `eg1`
 * token that every screen takes. None of these tests may throw, and no test may
 * put the key in a log line.
 */

/** A transport that answers in order and keeps every request it was given. */
private class KeyAnsweringEpic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** The party half is never asked for in these tests. */
private class KeyQuietParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val DEVICE = "dev-abc-123"
private const val SECRET = "s3cr3t-xyz-987"
private const val HOUR_MS = 3_600_000L

private const val CREATED =
    """{"deviceId":"$DEVICE","accountId":"$ACCOUNT","secret":"$SECRET"}"""

private const val EXCHANGE_OK = """{"code":"one-time-code"}"""
private const val ANDROID_OK = """{"access_token":"android-token","expires_in":7200}"""

/** What the Android client answers for `device_auth`: an opaque token, no `eg1~`. */
private const val ANDROID_GRANT =
    """{"access_token":"$ACCOUNT","refresh_token":"android-rt-1","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

private const val ANDROID_REFRESHED =
    """{"access_token":"$ACCOUNT","refresh_token":"android-rt-2","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

private const val CODE = """{"code":"one-time-code"}"""

private const val EG1 =
    """{"access_token":"eg1~renewed","account_id":"$ACCOUNT","expires_in":7200}"""

private const val PROFILE =
    """{"profileChanges":[{"profile":{"items":{},"stats":{"attributes":{}}}}]}"""

class DeviceKeyRenewalTest {

    private var clock = 1_700_000_000_000L
    private val store = MemoryTokenStore()
    private val keys = MemoryDeviceKeyStore()
    private val lines = mutableListOf<String>()

    private fun keeper(epic: EpicTransport) = SessionKeeper(
        store = store,
        deviceKeyStore = keys,
        epicTransport = epic,
        partyTransport = KeyQuietParty(),
        clientId = "pc-id",
        clientSecret = "pc-secret",
        now = { clock },
        log = { lines.add(it) }
    )

    /** A sign-in saved before this launch, with an Epic token that has run out. */
    private fun expiredSignIn(withRefresh: Boolean = true) {
        store.write(
            SavedTokens(
                accountId = ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = if (withRefresh) "rt-1" else null,
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 24 * HOUR_MS
            )
        )
    }

    private fun androidPair(refresh: String? = null, leftMs: Long = 24 * HOUR_MS) {
        val latest = store.read() ?: SavedTokens(accountId = ACCOUNT)
        store.write(
            latest.copy(
                androidRefreshToken = refresh,
                androidRefreshExpiresAtMs = if (refresh == null) 0L else clock + leftMs
            )
        )
    }

    private fun androidAuth() = "basic " + Base64.getEncoder().encodeToString(
        "${DeviceAuthRequests.ANDROID_CLIENT_ID}:${DeviceAuthRequests.ANDROID_CLIENT_SECRET}"
            .toByteArray(Charsets.UTF_8)
    )

    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }

    @Test
    fun the_first_sign_in_creates_one_key_and_keeps_it_off_the_log() {
        val epic = KeyAnsweringEpic(200 to EXCHANGE_OK, 200 to ANDROID_OK, 200 to CREATED)
        keeper(epic).saveSignIn(
            accessToken = "eg1~login",
            refreshToken = "rt-login",
            accountId = ACCOUNT
        )
        awaitTrue { epic.requests.size >= 3 && keys.read() != null }

        val request = epic.requests[2]
        assertEquals(3, epic.requests.size)
        assertEquals("POST", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com" +
                "/account/api/public/account/$ACCOUNT/deviceAuth",
            request.url
        )
        assertEquals("bearer android-token", request.headers.first { it.first == "Authorization" }.second)

        val key = keys.read()
        assertNotNull("the key is stored", key)
        assertEquals(ACCOUNT, key?.accountId)
        assertTrue(keeper(KeyAnsweringEpic()).hasDeviceKey())

        // The secret and the device id are never written to a log line.
        assertFalse(
            "the key reached a log line",
            lines.any { it.contains(SECRET) || it.contains(DEVICE) }
        )
    }

    @Test
    fun a_renewal_from_the_key_makes_an_eg1_token_in_the_proved_order() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        val epic = KeyAnsweringEpic(200 to ANDROID_GRANT, 200 to CODE, 200 to EG1)

        val token = keeper(epic).epicToken()

        assertEquals("eg1~renewed", token)
        assertEquals(3, epic.requests.size)

        // 1. The key, on the Android client, with account_id as Epic requires.
        val grant = epic.requests[0]
        assertEquals(SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH, grant.url)
        assertEquals(androidAuth(), grant.headers.first { it.first == "Authorization" }.second)
        assertTrue(grant.body.orEmpty().contains("grant_type=device_auth"))
        assertTrue(grant.body.orEmpty().contains("device_id=$DEVICE"))
        assertTrue(grant.body.orEmpty().contains("account_id=$ACCOUNT"))
        assertTrue(grant.body.orEmpty().contains("secret=$SECRET"))

        // 2. One code, from a GET.
        val exchange = epic.requests[1]
        assertEquals("GET", exchange.method)
        assertEquals(SessionKeeper.ACCOUNT_HOST + "/account/api/oauth/exchange", exchange.url)

        // 3. The trade keeps `token_type=eg1` and uses the PC client.
        val trade = epic.requests[2]
        assertEquals("POST", trade.method)
        assertTrue(trade.body.orEmpty().contains("grant_type=exchange_code"))
        assertTrue(trade.body.orEmpty().contains("exchange_code=one-time-code"))
        assertTrue(trade.body.orEmpty().contains("token_type=eg1"))
        assertTrue(
            trade.headers.first { it.first == "Authorization" }.second.startsWith("basic ")
        )

        // The eg1 token is what is saved, with its own expiry.
        assertEquals("eg1~renewed", store.read()?.epicAccessToken)
        assertEquals(clock + 7200 * 1000L, store.read()?.epicExpiresAtMs ?: 0L)
        // The Android bearer and its refresh token are kept for the next renewal.
        assertEquals("android-rt-1", store.read()?.androidRefreshToken)
        assertEquals(ACCOUNT, store.read()?.androidAccessToken)
    }

    @Test
    fun a_refused_key_clears_the_sign_in_and_says_so() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        // He changed his password: the key and the saved refresh token both fail.
        val epic = KeyAnsweringEpic(401 to """{"errorCode":"errors.com.epicgames.account.auth_token.invalid_grant"}""", 400 to "")
        val keeper = keeper(epic)

        assertNull(keeper.epicToken())
        assertEquals(SessionKeeper.SIGN_IN_DEVICE_DEAD, keeper.lastFailure)
        assertEquals(SignInWords.KEY_REFUSED, keeper.lastFailure)

        // The Settings line reads `Sign-in. The key was refused. Sign in again.`
        assertEquals(SignInProof.REJECTED, keeper.prove())
        assertEquals(SignInWords.KEY_REFUSED, keeper.endedSentence)
        assertFalse(keeper.hasSignIn())
        assertFalse("a refused key is cleared", keeper.hasDeviceKey())
    }

    @Test
    fun a_refused_android_refresh_falls_back_to_the_key() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        androidPair(refresh = "android-rt-1")
        // The saved Android refresh token is spent, so the key is used instead.
        val epic = KeyAnsweringEpic(400 to "", 200 to ANDROID_GRANT, 200 to CODE, 200 to EG1)

        assertEquals("eg1~renewed", keeper(epic).epicToken())

        assertEquals(4, epic.requests.size)
        assertTrue(epic.requests[0].body.orEmpty().contains("grant_type=refresh_token"))
        assertEquals(androidAuth(), epic.requests[0].headers.first { it.first == "Authorization" }.second)
        assertTrue(epic.requests[1].body.orEmpty().contains("grant_type=device_auth"))
    }

    @Test
    fun a_fresh_android_token_is_refreshed_without_spending_the_key() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        androidPair(refresh = "android-rt-1")
        val epic = KeyAnsweringEpic(200 to ANDROID_REFRESHED, 200 to CODE, 200 to EG1)

        assertEquals("eg1~renewed", keeper(epic).epicToken())

        assertEquals(3, epic.requests.size)
        val refresh = epic.requests[0]
        assertTrue(refresh.body.orEmpty().contains("grant_type=refresh_token"))
        assertTrue(refresh.body.orEmpty().contains("refresh_token=android-rt-1"))
        // The new Android refresh token is single use, so the new one is kept.
        assertEquals("android-rt-2", store.read()?.androidRefreshToken)
        // No device_auth call was made.
        assertFalse(epic.requests.any { it.body.orEmpty().contains("device_auth") })
    }

    @Test
    fun a_profile_read_works_from_the_renewed_token() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        val epic = KeyAnsweringEpic(200 to ANDROID_GRANT, 200 to CODE, 200 to EG1)
        val token = keeper(epic).epicToken() ?: throw AssertionError("no renewed token")

        // The renewed token is an eg1 one, so the profile route takes it as it is.
        assertTrue(token.startsWith(LaunchToken.EG1_PREFIX))
        val party = RecordingParty(200, PROFILE)
        val answer = AthenaQuery.answer(party, token, ACCOUNT)

        assertNotNull(answer.progress)
        assertFalse(answer.refused)
        assertEquals("Bearer eg1~renewed", party.requests.single().headers["Authorization"])
    }

    @Test
    fun the_key_is_made_once_and_reused_with_no_sign_in() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        val epic = KeyAnsweringEpic(200 to ANDROID_GRANT, 200 to CODE, 200 to EG1)
        val keeper = keeper(epic)
        keeper.epicToken()

        // No deviceAuth create was sent: the stored key was used as it is.
        assertFalse(epic.requests.any { it.url.endsWith("/deviceAuth") })
        val key = keys.read()
        assertEquals(DEVICE, key?.deviceId)
        assertEquals(SECRET, key?.secret)
        assertFalse(lines.any { it.contains(SECRET) })
    }

    @Test
    fun a_stored_key_is_never_written_to_a_log_line() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, SECRET))
        expiredSignIn()
        keeper(KeyAnsweringEpic(200 to ANDROID_GRANT, 200 to CODE, 200 to EG1)).epicToken()
        keeper(KeyAnsweringEpic(200 to ANDROID_REFRESHED, 200 to CODE, 200 to EG1)).epicToken()

        assertTrue("the renewal was logged", lines.isNotEmpty())
        assertFalse(lines.any { it.contains(SECRET) })
        assertFalse(lines.any { it.contains(DEVICE) })
    }

    private class RecordingParty(private val status: Int, private val body: String) : PartyTransport {
        val requests = mutableListOf<PartyRequest>()

        override fun send(request: PartyRequest): PartyResponse {
            requests.add(request)
            return PartyResponse(status, body)
        }
    }
}
