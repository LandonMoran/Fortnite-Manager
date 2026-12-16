package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

// Fake values only. No real client, no real token.
private const val CLIENT = "test-client"
private const val SECRET = "test-secret"
private const val EG1 = "eg1.test.token"
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"

private const val ANSWER = """{"access_token":"connect-token","token_type":"bearer",
"expires_in":3599,"features":["LockerService","EcomService"],"scope":"basic_profile"}"""

private class Recording(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, ANSWER) else queue.removeAt(0)
    }
}

class ConnectTokenTest {

    private var clock = 1_000_000L

    private fun token(transport: Recording) = ConnectToken(
        transport = transport,
        clientId = CLIENT,
        clientSecret = SECRET,
        deploymentId = DEPLOYMENT,
        nowMs = { clock }
    )

    @Test
    fun the_token_request_is_the_external_auth_grant_for_the_deployment() {
        val transport = Recording()
        token(transport).validToken(EG1)

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://api.epicgames.dev/auth/v1/oauth/token", request.url)
        // The locker token is the auth/v1 one, from the one route table.
        assertEquals(com.fortnitecloudsync.eosparties.TokenRoutes.EOS_TOKEN_URL, request.url)
        assertEquals(
            "grant_type=external_auth" +
                "&external_auth_type=epicgames_access_token" +
                "&external_auth_token=eg1.test.token" +
                "&deployment_id=62a9473a2dca46b29ccf17577fcf42d7" +
                "&nonce=_",
            request.body
        )
    }

    @Test
    fun the_request_carries_the_basic_client_and_the_one_user_agent() {
        val transport = Recording()
        token(transport).validToken(EG1)

        val headers = transport.requests.single().headers
        val basic = Base64.getEncoder().encodeToString("$CLIENT:$SECRET".toByteArray(Charsets.UTF_8))
        assertEquals("Basic $basic", headers["Authorization"])
        assertEquals("application/x-www-form-urlencoded", headers["Content-Type"])
        assertEquals("application/json", headers["Accept"])
        assertEquals(EpicUserAgent.VALUE, headers["User-Agent"])
    }

    @Test
    fun the_answer_keeps_the_token_until_a_minute_before_it_expires() {
        val transport = Recording()
        val token = token(transport)
        assertEquals("connect-token", token.validToken(EG1))
        assertEquals(listOf("LockerService", "EcomService"), token.features)

        // Still inside the window: no second call.
        clock += 3_599_000L - ConnectToken.EXPIRY_MARGIN_MS - 1
        assertEquals("connect-token", token.validToken(EG1))
        assertEquals(1, transport.requests.size)

        // Past the margin: one new call.
        clock += 2
        assertEquals("connect-token", token.validToken(EG1))
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun a_token_with_epics_life_is_still_used_at_three_thousand_seconds() {
        val transport = Recording()
        val token = token(transport)
        assertEquals("connect-token", token.validToken(EG1))

        // 3,000 seconds is inside Epic's 3,599 second life, so the token is used.
        clock += 3_000_000L
        assertEquals("connect-token", token.validToken(EG1))
        assertEquals("one request only", 1, transport.requests.size)
    }

    @Test
    fun a_missing_expires_in_uses_epics_life_not_two_hours() {
        val noExpiry = ANSWER.replace(",\n\"expires_in\":3599", "")
        val transport = Recording(PartyResponse(200, noExpiry), PartyResponse(200, noExpiry))
        val token = token(transport)
        assertEquals("connect-token", token.validToken(EG1))

        // One hour later the token must be dead. The old two-hour default kept it,
        // and the locker refused every call in that hour.
        clock += 3_600_000L
        token.validToken(EG1)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun an_empty_token_stops_before_the_network() {
        val transport = Recording()
        try {
            token(transport).validToken("  ")
            fail("expected a LockerException")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("not signed in"))
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun a_refused_token_is_one_plain_sentence() {
        val transport = Recording(PartyResponse(403, "{}"))
        try {
            token(transport).validToken(EG1)
            fail("expected a LockerException")
        } catch (e: LockerException) {
            assertEquals(403, e.status)
            assertEquals("Epic refused the locker token. A new sign-in will not help.", e.speakable)
        }
    }

    @Test
    fun an_answer_without_a_token_says_to_sign_in_again() {
        val transport = Recording(PartyResponse(200, "{\"expires_in\":10}"))
        try {
            token(transport).validToken(EG1)
            fail("expected a LockerException")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("sign in again"))
        }
    }
}
