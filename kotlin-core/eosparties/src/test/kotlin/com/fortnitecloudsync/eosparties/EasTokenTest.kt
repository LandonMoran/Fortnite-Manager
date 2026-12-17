package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids and a fake clock. Nothing here is a real account or a real token.
// The same public Fortnite game client credential the app uses in production. It is
// published inside the game client and is not a user secret. Kept so the request
// bytes in these tests match the real `Basic` header.
private const val CLIENT = "ec684b8c687f479fadea3cb2ad83f5c6"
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

private const val EXCHANGE_BODY =
    """{"expiresInSeconds":299,"code":"exchange-code-1","creatingClientId":"$CLIENT"}"""

private const val EAS_BODY =
    """{"scope":"basic_profile friends_list openid offline_access presence",""" +
        """"token_type":"bearer","access_token":"eas-1","refresh_token":"rt-1",""" +
        """"account_id":"0123456789abcdef0123456789abcdef","expires_in":7200}"""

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
    fun exchangeCodeIsTheExactAccountRequest() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY), PartyResponse(200, EAS_BODY))
        token(transport).exchange(EG1)

        val request = transport.requests.first()
        assertEquals("GET", request.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange",
            request.url
        )
        assertEquals(mapOf("Authorization" to "Bearer $EG1"), request.headers)
        assertNull(request.body)
    }

    @Test
    fun easTokenPostIsTheExactRequest() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY), PartyResponse(200, EAS_BODY))
        token(transport).exchange(EG1)

        val request = transport.requests[1]
        assertEquals("POST", request.method)
        assertEquals("https://api.epicgames.dev/epic/oauth/v2/token", request.url)
        assertEquals("Basic " + java.util.Base64.getEncoder().encodeToString("$CLIENT:$SECRET".toByteArray()), request.headers["Authorization"])
        assertEquals("application/x-www-form-urlencoded", request.headers["Content-Type"])
        assertEquals(
            "grant_type=exchange_code" +
                "&exchange_code=exchange-code-1" +
                "&deployment_id=62a9473a2dca46b29ccf17577fcf42d7" +
                "&scope=basic_profile friends_list presence openid",
            request.body
        )
    }

    @Test
    fun replyFieldsAreKept() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY), PartyResponse(200, EAS_BODY))
        val eas = token(transport).exchange(EG1)

        assertEquals("eas-1", eas.accessToken)
        assertEquals("rt-1", eas.refreshToken)
        assertEquals("0123456789abcdef0123456789abcdef", eas.accountId)
        assertEquals("basic_profile friends_list openid offline_access presence", eas.grantedScope)
    }

    @Test
    fun validTokenIsReusedWhileItLasts() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY), PartyResponse(200, EAS_BODY))
        val eas = token(transport)

        assertEquals("eas-1", eas.validToken(EG1))
        clock += 3_600_000L
        assertEquals("eas-1", eas.validToken(EG1))
        assertEquals("two requests only: exchange then token", 2, transport.requests.size)
    }

    @Test
    fun anExpiredTokenIsRefreshedNotExchangedAgain() {
        val transport = ScriptedTransport(
            PartyResponse(200, EXCHANGE_BODY),
            PartyResponse(200, EAS_BODY),
            PartyResponse(200, EAS_BODY.replace("eas-1", "eas-2").replace("rt-1", "rt-2"))
        )
        val eas = token(transport)
        eas.validToken(EG1)

        clock += 7_200_000L
        assertEquals("eas-2", eas.validToken(EG1))

        val refresh = transport.requests[2]
        assertEquals("POST", refresh.method)
        assertEquals("https://api.epicgames.dev/epic/oauth/v2/token", refresh.url)
        assertEquals(
            "grant_type=refresh_token" +
                "&refresh_token=rt-1" +
                "&deployment_id=62a9473a2dca46b29ccf17577fcf42d7" +
                "&scope=basic_profile friends_list presence openid",
            refresh.body
        )
        assertEquals("rt-2", eas.refreshToken)
    }

    @Test
    fun aFailedExchangeDropsTheCodeSoTheNextTryGetsAFreshOne() {
        val transport = ScriptedTransport(
            PartyResponse(200, EXCHANGE_BODY),
            PartyResponse(400, """{"errorCode":"errors.com.epicgames.account.oauth.exchange_code_not_found"}"""),
            PartyResponse(200, EXCHANGE_BODY.replace("exchange-code-1", "exchange-code-2")),
            PartyResponse(200, EAS_BODY)
        )
        val eas = token(transport)

        try {
            eas.exchange(EG1)
            fail("expected a PartyException")
        } catch (_: PartyException) {
            // A rejected code may be spent on Epic's side, so it is never reused.
        }
        assertEquals("eas-1", eas.exchange(EG1).accessToken)
        assertEquals("four requests: code, failed post, fresh code, good post", 4, transport.requests.size)
        assertEquals("a fresh code request after the failure", 2, transport.requests.count { it.method == "GET" })
        assertTrue(transport.requests[2].url.endsWith("/account/api/oauth/exchange"))
        assertTrue(transport.requests[3].body!!.contains("exchange_code=exchange-code-2"))
    }

    @Test
    fun aSpentCodeIsNotReused() {
        val transport = ScriptedTransport(
            PartyResponse(200, EXCHANGE_BODY),
            PartyResponse(200, EAS_BODY.replace("rt-1", "")),
            PartyResponse(200, EXCHANGE_BODY.replace("exchange-code-1", "exchange-code-2")),
            PartyResponse(200, EAS_BODY.replace("eas-1", "eas-2"))
        )
        val eas = token(transport)
        eas.exchange(EG1)

        // No refresh token in the first reply and the access token has expired,
        // so the only way forward is a fresh code.
        clock += 7_200_000L
        assertEquals("eas-2", eas.validToken(EG1))
        assertTrue(transport.requests[2].url.endsWith("/account/api/oauth/exchange"))
    }

    @Test
    fun anEmptyReplyIsASpeakableFailure() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY), PartyResponse(200, "{}"))
        try {
            token(transport).exchange(EG1)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("Epic did not return a party token. Try the Party tab again.", e.speakable)
        }
    }

    @Test
    fun aRefusedExchangeBlamesThePartyTokenAndKeepsTheErrorCode() {
        val transport = ScriptedTransport(
            PartyResponse(
                401,
                """{"errorCode":"errors.com.epicgames.account.oauth.exchange_code_not_found"}"""
            )
        )
        try {
            token(transport).exchange(EG1)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(401, e.status)
            // The Epic sign-in is fine, so the sentence must not send him back to it.
            assertEquals(PartyException.PARTY_LINK_REFUSED, e.speakable)
            // The log line carries Epic's own code.
            assertEquals("errors.com.epicgames.account.oauth.exchange_code_not_found", e.errorCode)
            assertTrue(e.logLine.contains("HTTP 401"))
            assertTrue(e.logLine.contains("exchange_code_not_found"))
        }
    }

    @Test
    fun forgetDropsTheTokensAndTheUnspentCode() {
        val transport = ScriptedTransport(
            PartyResponse(200, EXCHANGE_BODY),
            PartyResponse(200, EAS_BODY),
            PartyResponse(200, EXCHANGE_BODY),
            PartyResponse(200, EAS_BODY.replace("eas-1", "eas-2"))
        )
        val eas = token(transport)
        eas.validToken(EG1)

        eas.forget()
        assertNull(eas.accessToken)
        assertNull(eas.refreshToken)
        // A forgotten code means the next call asks for a new one.
        assertEquals("eas-2", eas.exchange(EG1).accessToken)
        assertEquals("code, token, fresh code, token", 4, transport.requests.size)
        assertTrue(transport.requests[2].url.endsWith("/account/api/oauth/exchange"))
    }

    @Test
    fun anEmptyEpicTokenStopsBeforeTheNetwork() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY))
        try {
            token(transport).exchange("")
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertTrue(e.speakable.contains("not signed in"))
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun thePartyPostIsAV2ExchangeCodeRequestAndNeverAnExternalAuthOne() {
        val transport = ScriptedTransport(PartyResponse(200, EXCHANGE_BODY), PartyResponse(200, EAS_BODY))
        token(transport).exchange(EG1)

        val post = transport.requests[1]
        assertEquals("POST", post.method)
        assertEquals(TokenRoutes.PARTY_TOKEN_URL, post.url)
        assertEquals("https://api.epicgames.dev/epic/oauth/v2/token", post.url)
        assertTrue(
            "the party token is traded from a one-time code",
            post.body!!.startsWith("grant_type=exchange_code")
        )
        assertTrue(post.body!!.contains("deployment_id=62a9473a2dca46b29ccf17577fcf42d7"))
        assertTrue(post.body!!.contains("scope=basic_profile friends_list presence openid"))
        assertFalse(
            "the party is never minted with the locker's grant",
            post.body!!.contains("external_auth")
        )
        assertNotEquals(TokenRoutes.EOS_TOKEN_URL, post.url)
        // The first request is the one-time code, and it carries the Epic token.
        assertEquals("GET", transport.requests[0].method)
        assertTrue(transport.requests[0].url.endsWith("/account/api/oauth/exchange"))
    }

    @Test
    fun aRefusedPartyTokenNeverSaysSignInAgain() {
        val transport = ScriptedTransport(
            PartyResponse(200, EXCHANGE_BODY),
            PartyResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")
        )
        try {
            token(transport).exchange(EG1)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(401, e.status)
            // The Epic token was brand new and the sign-in is good.
            assertEquals(PartyException.PARTY_LINK_REFUSED, e.speakable)
            assertFalse(
                "a fresh Epic token must not be answered with sign in again",
                e.speakable.contains("sign in again", ignoreCase = true)
            )
            assertTrue(e.logLine.contains("401"))
        }
    }

    @Test
    fun theFormBodyEscapesOnlyWhatBreaksIt() {
        assertEquals("basic_profile friends_list", EasToken.formValue("basic_profile friends_list"))
        assertEquals("a%26b%3Dc%2Bd", EasToken.formValue("a&b=c+d"))
        assertNotNull(EasToken.field("""{"code":"x"}""", "code"))
    }
}
