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
import java.util.Base64

private class RecordingEpic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private class RecordingParty(vararg answers: Pair<Int, String>) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return PartyResponse(answer.first, answer.second)
    }
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val OTHER_ACCOUNT = "fedcba9876543210fedcba9876543210"
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"
private const val DEVICE = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
private const val DEVICE_SECRET = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"

// The live answer of the create call on 2026-12-12, with the values trimmed.
private const val CREATED =
    """{"deviceId":"$DEVICE","accountId":"$ACCOUNT","secret":"$DEVICE_SECRET",""" +
        """"userAgent":"Fortnite/++Fortnite+Release-44.00 Windows/10.0.22631.1.256.64bit",""" +
        """"created":{"location":"Fortnite","deviceId":"$DEVICE","accountId":"$ACCOUNT",""" +
        """"createdAt":"2026-12-12T17:40:11.284Z"}}"""

// The live answer of the renew call: a normal login token for 7200 s.
private const val RENEWED =
    """{"access_token":"eg1~device","expires_in":7200,"expires_at":"2026-12-12T19:40:11Z",""" +
        """"token_type":"bearer","refresh_token":"rt-device","refresh_expires":28800,""" +
        """"refresh_expires_at":"2026-12-13T03:40:11Z","account_id":"$ACCOUNT",""" +
        """"client_id":"3f69e56c7649492c8cc29f1af08a8a12","internal_client":false,""" +
        """"displayName":"Landon","app":"fortnite","in_app_id":"$ACCOUNT"}"""

// The live refusal: the PC client is not allowed to use this grant.
private const val REFUSED =
    """{"errorCode":"errors.com.epicgames.common.oauth.unauthorized_client",""" +
        """"errorMessage":"Sorry the client is not allowed to use the grant type """" +
        """device_auth","numericErrorCode":1013,"originatingService":""""" +
        """com.epicgames.account.public","intent":"prod"}"""

private const val REFRESHED =
    """{"access_token":"eg1~new","refresh_token":"rt-2","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

private const val DEAD_REFRESH =
    """{"errorCode":"errors.com.epicgames.account.oauth.invalid_grant","errorMessage":"dead"}"""

private const val EXCHANGE_BODY =
    """{"expiresInSeconds":299,"code":"exchange-code-1","creatingClientId":"id"}"""

// The live answer of the exchange_code trade on the Android client, 2026-12-15: an opaque bearer.
private const val ANDROID_TOKEN_BODY =
    """{"access_token":"android-token","refresh_token":"android-rt","expires_in":7200,"token_type":"bearer"}"""

private const val EAS_BODY =
    """{"scope":"basic_profile friends_list openid","access_token":"eas-1",""" +
        """"refresh_token":"eas-rt-1","account_id":"$ACCOUNT","expires_in":7200}"""

class DeviceKeyTest {

    private var clock = 1_700_000_000_000L
    private val tokens = MemoryTokenStore()
    private val keys = MemoryDeviceKeyStore()
    private val logs = mutableListOf<String>()

    private fun keeper(
        epic: EpicTransport = RecordingEpic(),
        party: PartyTransport = RecordingParty()
    ) = SessionKeeper(
        store = tokens,
        deviceKeyStore = keys,
        epicTransport = epic,
        partyTransport = party,
        clientId = "ec684b8c687f479fadea3cb2ad83f5c6",
        clientSecret = "e1f31c211f28413186262d37a13fc84d",
        deploymentId = DEPLOYMENT,
        now = { clock },
        log = { logs.add(it) }
    )

    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }

    /** A sign-in that is already saved, with an access token that has run out. */
    private fun savedSignIn(expired: Boolean = true) {
        tokens.write(
            SavedTokens(
                accountId = ACCOUNT,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-1",
                epicExpiresAtMs = if (expired) clock - 1 else clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L
            )
        )
    }

    // --- The create call --------------------------------------------------

    @Test
    fun a_first_sign_in_creates_one_key_with_the_proved_request() {
        val epic = RecordingEpic(200 to EXCHANGE_BODY, 200 to ANDROID_TOKEN_BODY, 200 to CREATED)
        keeper(epic = epic).saveSignIn(
            accessToken = "eg1~new",
            refreshToken = "rt-1",
            accountId = ACCOUNT,
            expiresInSeconds = 7200,
            refreshExpiresInSeconds = 86400
        )
        awaitTrue { epic.requests.size >= 3 && keys.read() != null }

        // 1. The sign-in token is traded for an Android client bearer. Proved live 2026-12-15.
        val code = epic.requests[0]
        assertEquals("GET", code.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange",
            code.url
        )
        assertEquals("bearer eg1~new", code.headers.first { it.first == "Authorization" }.second)
        val minted = epic.requests[1]
        assertEquals("POST", minted.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token",
            minted.url
        )
        val basic = Base64.getEncoder().encodeToString(
            "${DeviceAuthRequests.ANDROID_CLIENT_ID}:${DeviceAuthRequests.ANDROID_CLIENT_SECRET}"
                .toByteArray(Charsets.UTF_8)
        )
        assertEquals("basic $basic", minted.headers.first { it.first == "Authorization" }.second)
        assertEquals("grant_type=exchange_code&exchange_code=exchange-code-1", minted.body)

        // 2. The Android bearer makes the key. The PC sign-in token may not.
        val request = epic.requests[2]
        assertEquals(3, epic.requests.size)
        assertEquals("POST", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com" +
                "/account/api/public/account/$ACCOUNT/deviceAuth",
            request.url
        )
        assertEquals(
            listOf(
                "Authorization" to "bearer android-token",
                "Content-Type" to "application/json"
            ),
            request.headers
        )
        assertEquals("{}", request.body)

        val key = keys.read()!!
        assertEquals(DEVICE, key.deviceId)
        assertEquals(ACCOUNT, key.accountId)
        assertEquals(DEVICE_SECRET, key.secret)
    }

    @Test
    fun a_stored_key_is_never_created_again() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        val epic = RecordingEpic(200 to CREATED)
        val keeper = keeper(epic = epic)

        keeper.saveSignIn("eg1~new", "rt-1", ACCOUNT, 7200, 86400)
        keeper.saveSignIn("eg1~newer", "rt-2", ACCOUNT, 7200, 86400)

        assertTrue("no second key: " + epic.requests, epic.requests.isEmpty())
        assertEquals(DEVICE, keys.read()!!.deviceId)
    }

    @Test
    fun a_key_from_another_account_is_replaced_so_only_one_is_kept() {
        keys.write(DeviceKey(DEVICE, OTHER_ACCOUNT, DEVICE_SECRET))
        val epic = RecordingEpic(200 to EXCHANGE_BODY, 200 to ANDROID_TOKEN_BODY, 200 to CREATED)
        keeper(epic = epic).saveSignIn("eg1~new", "rt-1", ACCOUNT, 7200, 86400)
        awaitTrue { epic.requests.size >= 3 && keys.read()?.accountId == ACCOUNT }

        assertEquals(3, epic.requests.size)
        assertEquals(ACCOUNT, keys.read()!!.accountId)
    }

    @Test
    fun a_refused_create_keeps_the_sign_in_and_says_one_log_line() {
        val epic = RecordingEpic(400 to REFUSED)
        val keeper = keeper(epic = epic)
        keeper.saveSignIn("eg1~new", "rt-1", ACCOUNT, 7200, 86400)
        awaitTrue { logs.any { it.contains("Device key") } }

        assertNull(keys.read())
        assertTrue(keeper.hasSignIn())
        assertNull(keeper.lastFailure)
        assertTrue(logs.any { it.contains("Device key") })
        assertFalse("the secret must never be logged: $logs", logs.any { it.contains(DEVICE_SECRET) })
    }

    // --- The renew call ---------------------------------------------------

    @Test
    fun the_renew_request_uses_the_android_client_and_the_proved_body() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        val epic = RecordingEpic(200 to RENEWED)

        assertEquals("eg1~device", keeper(epic = epic).epicToken())

        val request = epic.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token",
            request.url
        )
        val basic = Base64.getEncoder().encodeToString(
            "${DeviceAuthRequests.ANDROID_CLIENT_ID}:${DeviceAuthRequests.ANDROID_CLIENT_SECRET}"
                .toByteArray(Charsets.UTF_8)
        )
        assertEquals("basic $basic", request.headers.first { it.first == "Authorization" }.second)
        assertEquals(
            "application/x-www-form-urlencoded",
            request.headers.first { it.first == "Content-Type" }.second
        )
        assertEquals(
            "grant_type=device_auth&device_id=$DEVICE&account_id=$ACCOUNT&secret=$DEVICE_SECRET",
            request.body
        )
        // The PC client must never be used for this grant.
        assertFalse(
            "the PC client is not used here: ${request.headers}",
            request.headers.any { it.second.contains("ec684b8c687f479fadea3cb2ad83f5c6") }
        )
        // The Android refresh token is bound to the Android client, so it is kept
        // apart from the Epic one and never sent with the PC client.
        assertEquals("rt-device", tokens.read()!!.androidRefreshToken)
        assertEquals("rt-1", tokens.read()!!.epicRefreshToken)
        assertTrue(tokens.read()!!.epicExpiresAtMs > clock)
    }

    @Test
    fun a_normal_launch_says_nothing_and_makes_no_request() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn(expired = false)
        val epic = RecordingEpic()
        val keeper = keeper(epic = epic)

        assertEquals("eg1~old", keeper.epicToken())
        assertTrue(epic.requests.isEmpty())
        assertNull(keeper.takeDeviceKeySentence())
    }

    @Test
    fun the_key_line_is_said_once() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        val epic = RecordingEpic(200 to RENEWED, 200 to RENEWED)
        val keeper = keeper(epic = epic)

        keeper.epicToken()
        assertEquals(SessionKeeper.DEVICE_KEY_LINE, keeper.takeDeviceKeySentence())

        clock += 7_200_000L
        keeper.epicToken()
        assertNull("said once only", keeper.takeDeviceKeySentence())
    }

    // --- The fallback order ----------------------------------------------

    @Test
    fun a_refused_key_falls_back_to_the_saved_refresh_token() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        val epic = RecordingEpic(400 to REFUSED, 200 to REFRESHED)
        val keeper = keeper(epic = epic)

        assertEquals("eg1~new", keeper.epicToken())

        assertEquals(2, epic.requests.size)
        assertTrue(epic.requests[0].body!!.contains("grant_type=device_auth"))
        assertEquals(
            "grant_type=refresh_token&refresh_token=rt-1&token_type=eg1",
            epic.requests[1].body
        )
        assertNull("the key was not used, so nothing is said", keeper.takeDeviceKeySentence())
        assertNull(keeper.lastFailure)
        assertEquals("rt-2", tokens.read()!!.epicRefreshToken)
    }

    @Test
    fun when_the_key_and_the_refresh_token_both_fail_he_signs_in_again() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        // A 401 on the key means he changed his password or revoked the key.
        val epic = RecordingEpic(401 to REFUSED, 401 to DEAD_REFRESH)
        val keeper = keeper(epic = epic)

        assertNull(keeper.epicToken())
        assertEquals(SessionKeeper.SIGN_IN_DEVICE_DEAD, keeper.lastFailure)
        assertNull("a dead key is dropped", keys.read())
        assertEquals("do not spin", 2, epic.requests.size)

        // The launch check then clears the sign-in and keeps the reason for the screen.
        assertEquals(SignInProof.REJECTED, keeper.prove())
        assertEquals(SessionKeeper.SIGN_IN_DEVICE_DEAD, keeper.endedSentence)
        assertFalse(keeper.hasSignIn())
    }

    @Test
    fun a_key_that_gets_no_answer_tries_the_refresh_token_without_blaming_the_sign_in() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        val epic = RecordingEpic(500 to "{}", 200 to REFRESHED)
        val keeper = keeper(epic = epic)

        assertEquals("eg1~new", keeper.epicToken())
        assertNull(keeper.lastFailure)
        assertEquals(2, epic.requests.size)
    }

    // --- What the key is for ---------------------------------------------

    @Test
    fun the_party_token_is_minted_from_the_device_key_token() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        val epic = RecordingEpic(200 to RENEWED)
        val party = RecordingParty(200 to EXCHANGE_BODY, 200 to EAS_BODY)
        val keeper = keeper(epic = epic, party = party)

        assertEquals("eas-1", keeper.partyToken())

        // Two requests: the one-time code, then the v2 exchange. The party is never
        // minted with the locker's external_auth grant (that was the 1.0.62 fault).
        assertEquals(2, party.requests.size)
        val code = party.requests[0]
        assertEquals("GET", code.method)
        assertTrue(code.url.endsWith("/account/api/oauth/exchange"))
        // The renewed eg1 token is what the code is asked for.
        assertEquals("Bearer eg1~device", code.headers["Authorization"])
        val mint = party.requests[1]
        assertEquals("https://api.epicgames.dev/epic/oauth/v2/token", mint.url)
        assertTrue(mint.body!!.contains("grant_type=exchange_code"))
        assertTrue(mint.body!!.contains("exchange_code=exchange-code-1"))
        assertFalse(mint.body!!.contains("external_auth"))
        assertEquals(SessionKeeper.DEVICE_KEY_LINE, keeper.takeDeviceKeySentence())
    }

    @Test
    fun forget_this_device_clears_the_key_and_says_one_sentence() {
        keys.write(DeviceKey(DEVICE, ACCOUNT, DEVICE_SECRET))
        savedSignIn()
        val keeper = keeper()

        assertEquals(SessionKeeper.DEVICE_KEY_REMOVED, keeper.forgetDevice())

        assertNull(keys.read())
        assertFalse(keeper.hasDeviceKey())
        assertFalse(keeper.hasSignIn())
        assertNull(tokens.read()!!.epicRefreshToken)
    }
}
