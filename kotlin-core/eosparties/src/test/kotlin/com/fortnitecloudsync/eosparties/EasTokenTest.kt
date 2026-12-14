package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids and a fake clock. Nothing here is a real account or a real token.
// The launcher client the live call used. It is published inside the launcher,
// and is not a user secret. Kept so the request bytes match the real `Basic`
// header.
private const val CLIENT = "34a02cf8f4414e29b15921876da36f9a"
private const val SECRET = "secret-for-test"
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"
private const val EG1 = "eg1~epic-access-token"

private class ScriptedTransport(
    private vararg val responses: PartyResponse
) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    private var index = 0
    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        val response = responses.getOrElse(index) { responses.last() }
        index++
        return response
    }
    fun only(): PartyRequest {
        assertEquals("one request was sent", 1, requests.size)
        return requests.first()
    }
}

private const val EOS_BODY =
    """{"token_type":"bearer","access_token":"eos-1",""" +
        """"account_id":"0123456789abcdef0123456789abcdef","expires_in":3599}"""

class EasTokenTest {

    private var clock = 1_700_000_000_000L

    private fun token(transport: PartyTransport) = EasToken(
        transport = transport,
        clientId = CLIENT,
        clientSecret = SECRET,
        deploymentId = DEPLOYMENT,
        nowMs = { clock }
    )

    @Test
    fun thePartyTokenPostIsTheProvedExternalAuthRequest() {
        val transport = ScriptedTransport(PartyResponse(200, EOS_BODY))
        token(transport).exchange(EG1)

        val request = transport.only()
        assertEquals("POST", request.method)
        assertEquals("https://api.epicgames.dev/auth/v1/oauth/token", request.url)
        assertEquals(
            "Basic " + java.util.Base64.getEncoder()
                .encodeToString("$CLIENT:$SECRET".toByteArray()),
            request.headers["Authorization"]
        )
        assertEquals("application/x-www-form-urlencoded", request.headers["Content-Type"])
        assertEquals(
            "grant_type=external_auth" +
                "&external_auth_type=epicgames_access_token" +
                "&external_auth_token=$EG1" +
                "&deployment_id=62a9473a2dca46b29ccf17577fcf42d7" +
                "&nonce=_",
            request.body
        )
    }

    @Test
    fun aTokenIsReusedUntilOneMinuteBeforeItsProvedLife() {
        val transport = ScriptedTransport(PartyResponse(200, EOS_BODY))
        val eas = token(transport)

        assertEquals("eos-1", eas.validToken(EG1))
        clock += 3_500_000L
        assertEquals("eos-1", eas.validToken(EG1))
        assertEquals("one request only", 1, transport.requests.size)
    }

    @Test
    fun aTokenPastItsProvedLifeIsMintedAgain() {
        val transport = ScriptedTransport(
            PartyResponse(200, EOS_BODY),
            PartyResponse(200, EOS_BODY.replace("eos-1", "eos-2"))
        )
        val eas = token(transport)
        eas.validToken(EG1)

        // 3,599 seconds is the proved life, so two hours later it is long dead.
        clock += 3_600_000L
        assertEquals("eos-2", eas.validToken(EG1))

        val second = transport.requests[1]
        assertEquals("https://api.epicgames.dev/auth/v1/oauth/token", second.url)
        assertTrue(second.body!!.startsWith("grant_type=external_auth"))
    }

    @Test
    fun aMissingExpiresInUsesTheProvedLifeNotTwoHours() {
        val noExpiry = EOS_BODY.replace(",\"expires_in\":3599", "")
        val transport = ScriptedTransport(
            PartyResponse(200, noExpiry),
            PartyResponse(200, noExpiry.replace("eos-1", "eos-2"))
        )
        val eas = token(transport)
        eas.validToken(EG1)

        // One hour later the token must be dead. The old two-hour fallback kept
        // it, and every party call then failed with the token the service refused.
        clock += 3_600_000L
        assertEquals("eos-2", eas.validToken(EG1))
    }

    @Test
    fun replyFieldsAreKept() {
        val eas = token(ScriptedTransport(PartyResponse(200, EOS_BODY))).exchange(EG1)

        assertEquals("eos-1", eas.accessToken)
        assertEquals("0123456789abcdef0123456789abcdef", eas.accountId)
        // This route sends no refresh token.
        assertNull(eas.refreshToken)
    }

    @Test
    fun aRefusedTokenBlamesThePartyTokenAndKeepsTheErrorCode() {
        val transport = ScriptedTransport(
            PartyResponse(
                401,
                """{"errorCode":"errors.com.epicgames.eos.auth.external.invalid_token"}"""
            )
        )
        try {
            token(transport).exchange(EG1)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(401, e.status)
            // The Epic sign-in is fine, so the sentence must not send him back to it.
            assertEquals(PartyException.PARTY_LINK_REFUSED, e.speakable)
            assertEquals("errors.com.epicgames.eos.auth.external.invalid_token", e.errorCode)
            assertTrue(e.logLine.contains("HTTP 401"))
            assertTrue(e.logLine.contains("invalid_token"))
        }
    }

    @Test
    fun forgetDropsTheToken() {
        val transport = ScriptedTransport(
            PartyResponse(200, EOS_BODY),
            PartyResponse(200, EOS_BODY.replace("eos-1", "eos-2"))
        )
        val eas = token(transport)
        eas.validToken(EG1)

        eas.forget()
        assertNull(eas.accessToken)
        assertEquals("eos-2", eas.validToken(EG1))
        assertEquals("token, token", 2, transport.requests.size)
    }

    @Test
    fun anEmptyEpicTokenStopsBeforeTheNetwork() {
        val transport = ScriptedTransport(PartyResponse(200, EOS_BODY))
        try {
            token(transport).exchange("")
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertTrue(e.speakable.contains("not signed in"))
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun theFormBodyEscapesOnlyWhatBreaksIt() {
        assertEquals("basic_profile friends_list", EasToken.formValue("basic_profile friends_list"))
        assertEquals("a%26b%3Dc%2Bd", EasToken.formValue("a&b=c+d"))
        assertNotNull(EasToken.field("""{"code":"x"}""", "code"))
    }
}
