package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids only. They are not real accounts.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val FRIEND = "fedcba9876543210fedcba9876543210"
private const val OTHER = "11112222333344445555666677778888"
private const val TOKEN = "test-token"

private class RecordingTransport(
    vararg script: PartyResponse
) : PartyTransport {
    private val scripted = ArrayDeque(script.toList())
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (scripted.isEmpty()) PartyResponse(200, "{}") else scripted.removeFirst()
    }
}

private fun friends(transport: PartyTransport, token: String? = TOKEN): Friends = Friends(
    transport = transport,
    accessToken = { token },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

private const val TWO_FRIENDS = """
{"friends":[
 {"accountId":"$FRIEND","displayName":"Sam","alias":"sam123","groups":["FRIEND"]},
 {"accountId":"$OTHER","alias":"Alexa","groups":["FRIEND"]}
]}
"""

class FriendsTest {

    @Test
    fun theReadUsesTheFriendsServiceSummaryRoute() {
        val transport = RecordingTransport(PartyResponse(200, TWO_FRIENDS))
        friends(transport).all()

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://friends-public-service-prod06.ol.epicgames.com/friends/api/v1/$ME/summary",
            request.url
        )
        assertNull(request.body)
    }

    // The route below, and the 200 [], were proved live on 2026-12-12. The
    // path /incomingRequests answered 404, so it is not used.
    @Test
    fun theRequestsReadUsesTheIncomingRoute() {
        val transport = RecordingTransport(PartyResponse(200, "[]"))
        friends(transport).requests()

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://friends-public-service-prod06.ol.epicgames.com/friends/api/v1/$ME/incoming",
            request.url
        )
        assertNull(request.body)
        assertEquals("Bearer $TOKEN", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Accept"])
        assertEquals(EpicUserAgent.VALUE, request.headers["User-Agent"])
        assertTrue("no content type on a read", "Content-Type" !in request.headers)
    }

    @Test
    fun anEmptyIncomingListHasNoRequests() {
        // The live answer for an account with nothing waiting: 200 and [].
        val transport = RecordingTransport(PartyResponse(200, "[]"))

        assertTrue(friends(transport).requests().isEmpty())
        assertEquals("one read, no retry", 1, transport.requests.size)
    }

    @Test
    fun aRequestEntryIsShapedLikeTheLiveList() {
        // The live entry carries the account id, created and favorite. An alias
        // is used when the service sends one.
        val transport = RecordingTransport(
            PartyResponse(
                200,
                """[{"accountId":"$FRIEND","created":"2026-12-12T00:00:00Z","favorite":false},
                    {"accountId":"$OTHER","alias":"Alexa","created":"2026-12-11T00:00:00Z","favorite":true}]"""
            )
        )

        val requests = friends(transport).requests()

        assertEquals(2, requests.size)
        assertEquals(FRIEND, requests[0].accountId)
        assertEquals("", requests[0].displayName)
        assertEquals(OTHER, requests[1].accountId)
        assertEquals("Alexa", requests[1].displayName)
    }

    @Test
    fun aRefusedRequestsReadSaysWhichList() {
        val transport = RecordingTransport(PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}"""))
        try {
            friends(transport).requests()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(403, e.status)
            assertEquals("Epic refused your friend requests. A new sign-in will not help.", e.speakable)
            assertTrue(e.speakable.contains("friend requests"))
            assertTrue("a requests failure must not promise a retry", !e.speakable.contains("try again\"") && !e.speakable.contains("will try"))
        }
    }

    @Test
    fun refusedRequestsReadsNameTheirOwnStatus() {
        val cases = listOf(
            401 to "Epic refused your friend requests. Sign in again.",
            429 to "Epic is busy. Try again in a moment.",
            500 to "Epic had a problem reading your friend requests. Try again in a moment."
        )
        for ((status, expected) in cases) {
            val transport = RecordingTransport(PartyResponse(status, "{}"))
            try {
                friends(transport).requests()
                fail("expected a PartyException for $status")
            } catch (e: PartyException) {
                assertEquals(status, e.status)
                assertEquals(expected, e.speakable)
            }
        }
    }

    @Test
    fun anUnreadableRequestsAnswerUsesItsOwnSentence() {
        val transport = RecordingTransport(PartyResponse(200, "{}"))
        val reader = friends(transport)
        try {
            reader.requests()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(200, e.status)
            assertEquals(Friends.REQUESTS_UNREADABLE, e.speakable)
            assertTrue(reader.lastReadFailed)
        }
    }

    @Test
    fun everyReadCarriesOneBearerTokenAndTheOneUserAgent() {
        val transport = RecordingTransport(PartyResponse(200, TWO_FRIENDS))
        friends(transport).all()

        val headers = transport.requests.single().headers
        assertEquals("Bearer $TOKEN", headers["Authorization"])
        assertEquals("application/json", headers["Accept"])
        assertEquals("correlation-id-for-test", headers["X-Epic-Correlation-ID"])
        assertEquals(EpicUserAgent.VALUE, headers["User-Agent"])
        assertTrue("no content type on a read", "Content-Type" !in headers)
    }

    @Test
    fun aFriendIsTheAccountIdAndTheNameTheAliasStandsInFor() {
        val transport = RecordingTransport(PartyResponse(200, TWO_FRIENDS))
        val all = friends(transport).all()

        assertEquals(2, all.size)
        assertEquals(FRIEND, all[0].accountId)
        assertEquals("Sam", all[0].displayName)
        assertEquals("Alexa", all[1].displayName)
    }

    @Test
    fun aBlockedFriendIsNotOffered() {
        val transport = RecordingTransport(
            PartyResponse(
                200,
                """{"friends":[{"accountId":"$FRIEND","displayName":"Sam","groups":["BLOCKED"]}]}"""
            )
        )
        assertTrue(friends(transport).all().isEmpty())
    }

    @Test
    fun searchIgnoresCaseAndSortsByName() {
        val transport = RecordingTransport(
            PartyResponse(
                200,
                """{"friends":[
                  {"accountId":"$FRIEND","displayName":"sam"},
                  {"accountId":"$OTHER","displayName":"Sammy"},
                  {"accountId":"33334444555566667777888899990000","displayName":"Alex"}]}"""
            )
        )
        val found = friends(transport).search("SAM")

        assertEquals(listOf("sam", "Sammy"), found.map { it.displayName })
    }

    @Test
    fun searchStopsAtTenMatches() {
        val list = (1..12).joinToString(",") { index ->
            """{"accountId":"acc$index","displayName":"Player $index"}"""
        }
        val transport = RecordingTransport(PartyResponse(200, """{"friends":[$list]}"""))

        val found = friends(transport).search("player")

        assertEquals(10, found.size)
        assertEquals("Player 1", found.first().displayName)
    }

    @Test
    fun aBlankSearchSendsNothing() {
        val transport = RecordingTransport(PartyResponse(200, TWO_FRIENDS))
        val found = friends(transport).search("   ")

        assertTrue(found.isEmpty())
        assertTrue("no call for a blank query", transport.requests.isEmpty())
    }

    @Test
    fun aRefusedReadSaysItFailedAndKeepsNoEmptyAnswer() {
        val logs = mutableListOf<String>()
        val refused = PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}""")
        val transport = RecordingTransport(refused, refused)
        val reader = Friends(
            transport = transport,
            accessToken = { TOKEN },
            accountId = ME,
            newCorrelationId = { "correlation-id-for-test" },
            log = { logs.add(it) }
        )

        assertTrue(reader.all().isEmpty())
        assertTrue("the empty answer is not trusted", reader.lastReadFailed)
        assertTrue("the failure is logged: " + logs, logs.any { it.contains("HTTP 403") })
    }

    // The 401 body below is the one the live friends service sent to our own
    // probe of this route on 2026-12-12. Only the account ids are the test's.
    private val REFUSED = """{"errorCode":"errors.com.epicgames.common.authentication.authentication_failed","errorMessage":"Authentication failed for /api/v1/$ME/friends/$FRIEND","messageVars":["/api/v1/$ME/friends/$FRIEND"],"numericErrorCode":1012,"originatingService":"friends","intent":"prod"}"""

    @Test
    fun acceptSendsTheFriendsServicePostWithNoBody() {
        val transport = RecordingTransport(PartyResponse(204, ""))
        friends(transport).accept(FriendRequest(FRIEND, "Sam"))

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://friends-public-service-prod06.ol.epicgames.com/friends/api/v1/$ME/friends/$FRIEND",
            request.url
        )
        assertNull("a write sends no body", request.body)
        assertTrue("a write with no body carries no content type", "Content-Type" !in request.headers)
    }

    @Test
    fun declineSendsDeleteToTheSameRoute() {
        val transport = RecordingTransport(PartyResponse(204, ""))
        friends(transport).decline(FriendRequest(FRIEND, "Sam"))

        val request = transport.requests.single()
        assertEquals("DELETE", request.method)
        assertEquals(
            "https://friends-public-service-prod06.ol.epicgames.com/friends/api/v1/$ME/friends/$FRIEND",
            request.url
        )
        assertNull(request.body)
    }

    @Test
    fun bothAnswersCarryTheOneTokenAndTheOneUserAgent() {
        val transport = RecordingTransport(PartyResponse(204, ""), PartyResponse(204, ""))
        friends(transport).accept(FriendRequest(FRIEND))
        friends(transport).decline(FriendRequest(FRIEND))

        for (request in transport.requests) {
            assertEquals("Bearer $TOKEN", request.headers["Authorization"])
            assertEquals("application/json", request.headers["Accept"])
            assertEquals("correlation-id-for-test", request.headers["X-Epic-Correlation-ID"])
            assertEquals(EpicUserAgent.VALUE, request.headers["User-Agent"])
        }
    }

    @Test
    fun aDeclineOfARequestThatIsGoneIsNotAFailure() {
        val transport = RecordingTransport(PartyResponse(404, ""))
        val response = friends(transport).decline(FriendRequest(FRIEND))
        assertEquals("the request is already gone", 404, response.status)
    }

    @Test
    fun anAcceptOfARequestThatIsGoneSaysSo() {
        val transport = RecordingTransport(PartyResponse(404, ""))
        try {
            friends(transport).accept(FriendRequest(FRIEND))
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(404, e.status)
            assertEquals("That friend request is gone. Read your friend requests again.", e.speakable)
        }
    }

    @Test
    fun aRefusedAnswerIsOneShortSentenceAndKeepsEpicsCode() {
        val transport = RecordingTransport(PartyResponse(401, REFUSED))
        try {
            friends(transport).accept(FriendRequest(FRIEND))
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(401, e.status)
            assertEquals("Epic refused the friend request. Sign in again.", e.speakable)
            assertEquals(
                "errors.com.epicgames.common.authentication.authentication_failed",
                e.errorCode
            )
        }
    }

    @Test
    fun aBusyServiceAsksForAMoment() {
        val transport = RecordingTransport(PartyResponse(429, ""))
        try {
            friends(transport).accept(FriendRequest(FRIEND))
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("Epic is busy. Try again in a moment.", e.speakable)
        }
    }

    @Test
    fun aMissingTokenStopsBeforeTheNetwork() {
        val transport = RecordingTransport()
        try {
            friends(transport, token = null).all()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertTrue(e.speakable.contains("not signed in"))
            assertTrue(transport.requests.isEmpty())
        }
    }
}
