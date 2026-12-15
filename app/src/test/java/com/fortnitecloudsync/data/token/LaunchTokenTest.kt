package com.fortnitecloudsync.data.token

import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloudsync.data.BattleRoyaleModes
import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.LaunchGuard
import com.fortnitecloudsync.data.ModeSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

/** A transport that answers from a list and records every request it was given. */
private class FakeTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** The opaque token the device key returns: 32 hex characters, no `eg1~`. */
private const val OPAQUE = "0123456789abcdef0123456789abcdef"

/** The `eg1` token a browser sign-in, or the trade, returns. */
private const val JWT = "eg1~live.token.value"

private const val CODE_REPLY =
    """{"expiresInSeconds":299,"code":"A1B2C3D4","creatingClientId":"ec684b8c687f479fadea3cb2ad83f5c6"}"""
private const val TOKEN_REPLY =
    """{"access_token":"eg1~live.token.value","expires_in":7200,"token_type":"bearer","account_id":"0123"}"""
private const val NOTIFIED = """{"status":"notified"}"""

/** The exact refusal the launch service sends an opaque token, seen live. */
private const val UNAVAILABLE =
    """{"errorCode":"errors.com.epicgames.service_unavailable","errorMessage":"There was an issue verifying token. Please try again soon.","numericErrorCode":0}"""

private const val CODE_NOT_FOUND =
    """{"errorCode":"errors.com.epicgames.account.oauth.exchange_code_not_found","errorMessage":"Sorry the exchange code you are using is invalid","numericErrorCode":1013}"""

private const val PC_BASIC = "ec684b8c687f479fadea3cb2ad83f5c6:e1f31c211f28413186262d37a13fc84d"

class LaunchTokenTest {

    /** Every test starts with an open launch gate, so one test cannot block the next. */
    @Before
    fun open_the_gate() {
        LaunchGuard.clear()
        BattleRoyaleModes.remember(
            listOf(BrPlaylist("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad"))
        )
    }

    @Test
    fun the_exchange_request_is_the_proved_one() {
        val request = LaunchTokenRequests.exchange(OPAQUE)

        assertEquals("GET", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange",
            request.url
        )
        assertEquals(listOf("Authorization" to "bearer $OPAQUE"), request.headers)
        assertNull("a GET carries no body", request.body)
    }

    @Test
    fun the_trade_request_carries_the_pc_client_and_token_type_eg1() {
        val request = LaunchTokenRequests.mint(
            "A1B2C3D4",
            "ec684b8c687f479fadea3cb2ad83f5c6",
            "e1f31c211f28413186262d37a13fc84d"
        )

        assertEquals("POST", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token",
            request.url
        )
        assertEquals(
            listOf(
                "Authorization" to
                    "basic " + Base64.getEncoder().encodeToString(PC_BASIC.toByteArray(Charsets.UTF_8)),
                "Content-Type" to "application/x-www-form-urlencoded"
            ),
            request.headers
        )
        assertEquals(
            "grant_type=exchange_code&exchange_code=A1B2C3D4&token_type=eg1",
            request.body
        )
    }

    @Test
    fun a_browser_token_is_used_as_it_is() {
        val transport = FakeTransport()
        val token = LaunchToken({ JWT }, transport)

        assertEquals(JWT, token.value())
        assertTrue("no call is made for a token that is already eg1", transport.requests.isEmpty())
        assertNull(token.failure)
    }

    @Test
    fun the_device_key_token_is_traded_for_an_eg1_token() {
        val transport = FakeTransport(200 to CODE_REPLY, 200 to TOKEN_REPLY)
        val token = LaunchToken({ OPAQUE }, transport)

        assertEquals(JWT, token.value())
        assertEquals(2, transport.requests.size)
        assertTrue(
            "the opaque token is only used for the one-time code",
            transport.requests[0].url.endsWith("/account/api/oauth/exchange")
        )
        assertEquals("Authorization", transport.requests[0].headers[0].first)
        assertEquals("bearer $OPAQUE", transport.requests[0].headers[0].second)
        assertEquals(
            "grant_type=exchange_code&exchange_code=A1B2C3D4&token_type=eg1",
            transport.requests[1].body
        )
    }

    @Test
    fun the_traded_token_is_kept_until_it_nearly_expires() {
        var now = 1_000_000L
        val transport = FakeTransport(
            200 to CODE_REPLY,
            200 to TOKEN_REPLY,
            200 to CODE_REPLY,
            200 to TOKEN_REPLY
        )
        val token = LaunchToken({ OPAQUE }, transport, now = { now })

        assertEquals(JWT, token.value())
        assertEquals(JWT, token.value())
        assertEquals("the second read reuses the kept token", 2, transport.requests.size)

        // Past the 7,200 seconds, with the one minute margin, so a new trade is due.
        now += 7_200_000L
        assertEquals(JWT, token.value())
        assertEquals("a new trade after the old token ran out", 4, transport.requests.size)
    }

    @Test
    fun a_refused_trade_sends_no_launch_and_says_nothing_was_sent() {
        val tokenTransport = FakeTransport(200 to CODE_REPLY, 400 to CODE_NOT_FOUND)
        val launchTransport = FakeTransport(200 to NOTIFIED)
        val token = LaunchToken({ OPAQUE }, tokenTransport)

        val report = ModeSwitch(
            tokenProvider = { token.value() },
            transport = launchTransport,
            failure = { token.failure }
        ).launchCode("playlist_nobuildbr_squad", "squad", "Zero Build")

        assertFalse(report.ok)
        assertEquals(LaunchToken.EXCHANGE_REFUSED, report.spoken)
        assertTrue("no launch call is made without an eg1 token", launchTransport.requests.isEmpty())
    }

    @Test
    fun an_opaque_token_never_reaches_the_launch_call() {
        val tokenTransport = FakeTransport(200 to CODE_REPLY, 200 to TOKEN_REPLY)
        val launchTransport = FakeTransport(200 to NOTIFIED)
        val token = LaunchToken({ OPAQUE }, tokenTransport)

        val report = ModeSwitch(
            tokenProvider = { token.value() },
            transport = launchTransport,
            failure = { token.failure }
        ).launchCode("playlist_nobuildbr_squad", "squad", "Zero Build")

        assertTrue(report.ok)
        assertEquals("Epic told the game to switch. The lobby should change now.", report.spoken)
        val sent = launchTransport.requests.single()
        assertEquals("bearer $JWT", sent.headers.first { it.first == "Authorization" }.second)
        assertFalse(
            "the opaque token is never sent to the content service",
            sent.headers.any { it.second.contains(OPAQUE) }
        )
    }

    @Test
    fun the_503_from_an_opaque_token_is_a_refusal_not_a_send() {
        // The exact status and body Epic sent the opaque token live on 2026-12-12.
        val launchTransport = FakeTransport(503 to UNAVAILABLE)
        val report = ModeSwitch({ OPAQUE }, launchTransport).launchCode("playlist_nobuildbr_squad", "squad", "Zero Build")

        assertFalse(report.ok)
        assertFalse("a 503 must never read as sent: ${report.spoken}", report.spoken.contains("Sent"))
        assertTrue(report.spoken.startsWith("The mode did not change."))
        assertTrue(report.spoken.contains("There was an issue verifying token"))
        assertTrue("the status is kept for the log: ${report.detail}", report.detail.contains("503"))
    }

    @Test
    fun no_saved_sign_in_sends_nothing() {
        val transport = FakeTransport()
        val token = LaunchToken({ null }, transport)

        assertNull(token.value())
        assertEquals(LaunchToken.NO_SIGN_IN, token.failure)
        assertTrue(transport.requests.isEmpty())
    }
}
