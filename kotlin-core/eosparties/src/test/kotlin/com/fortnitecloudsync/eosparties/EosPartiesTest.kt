package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids. They are not real accounts and are not secrets: every test builds
// its own, and the repo holds none.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val FRIEND = "fedcba9876543210fedcba9876543210"
private const val PARTY = "aaaabbbbccccddddeeeeffff00001111"
private const val OTHER_PARTY = "99998888777766665555444433332222"
private const val TOKEN = "test-token"
private const val DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"

// Records what the feature classes ask the transport to send, and answers from a
// script of responses. No socket is opened.
private class FakeTransport(
    vararg script: PartyResponse
) : PartyTransport {
    private val scripted = ArrayDeque(script.toList())
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (scripted.isEmpty()) PartyResponse(200, "{}") else scripted.removeFirst()
    }

    fun sent(index: Int): PartyRequest {
        assertTrue("request $index was sent", index < requests.size)
        return requests[index]
    }

    fun only(): PartyRequest {
        assertEquals("one request was sent", 1, requests.size)
        return requests.first()
    }
}

private fun api(
    transport: PartyTransport,
    token: String? = TOKEN,
    self: String = ME
): EosPartyApi = EosPartyApi(
    transport = transport,
    accessToken = { token },
    selfAccountId = self,
    newCorrelationId = { "correlation-id-for-test" }
)

private fun connection(id: String = "conn-1", meta: Map<String, Any?> = mapOf("platform" to "WIN", "game" to "fn")) =
    PartyConnection(id = id, deploymentId = DEPLOYMENT, meta = meta)

private const val STATE_WITH_PARTY = """
{"current":{"id":"$OTHER_PARTY","party_lead":"$ME","chat_conversation_id":"conv-1",
 "members":[
  {"account_id":"$ME","account_dn":"Me","connections":[
    {"id":"conn-other","meta":{"game":"other"}},
    {"id":"conn-game","deployment_id":"$DEPLOYMENT","meta":{"game":"fn"}}]},
  {"account_id":"$FRIEND","account_dn":"Friend"}],"revision":3},
 "invites":[{"party_id":"$PARTY","sent_by":"$FRIEND","sent_at":"2026-12-11T22:00:00Z",
   "meta":{"inviter_dn":"Friend"}}],
 "join_requests":[{"requester_id":"$FRIEND","requester_dn":"Friend"}]}
"""

class EosPartiesRequestTest {

    @Test
    fun inviteSendsPostToTheInviteeInvitesPathWithAnEmptyBody() {
        val transport = FakeTransport()
        InvitePartyMember(api(transport)).invite(FRIEND)

        val request = transport.only()
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$FRIEND/invites/$ME",
            request.url
        )
        assertEquals("{}", request.body)
    }

    @Test
    fun anExistingInviteIsNotAFailure() {
        // FA11y accepts 409 on the invite: one is already waiting.
        val transport = FakeTransport(PartyResponse(409, """{"errorCode":"errors.com.epicgames.party.invite_exists"}"""))
        val response = InvitePartyMember(api(transport)).invite(FRIEND)
        assertEquals(409, response.status)
    }

    @Test
    fun acceptingAJoinRequestIsTheSameCallAsAnInvite() {
        val transport = FakeTransport()
        InvitePartyMember(api(transport)).acceptJoinRequest(FRIEND)

        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$FRIEND/invites/$ME",
            transport.only().url
        )
    }

    @Test
    fun everyRequestCarriesBearerTokenAndJsonHeaders() {
        val transport = FakeTransport()
        InvitePartyMember(api(transport)).invite(FRIEND)

        val headers = transport.only().headers
        assertEquals("Bearer $TOKEN", headers["Authorization"])
        assertEquals("application/json", headers["Accept"])
        assertEquals("application/json", headers["Content-Type"])
        assertEquals("correlation-id-for-test", headers["X-Epic-Correlation-ID"])
        assertEquals("FortniteCloudSync/1.0 (EOS)", headers["User-Agent"])
    }

    @Test
    fun declineInviteDeletesTheSenderEntryOnMyUser() {
        val transport = FakeTransport(PartyResponse(204, ""))
        InvitePartyMember(api(transport)).decline(FRIEND)

        val request = transport.only()
        assertEquals("DELETE", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$ME/invites/$FRIEND",
            request.url
        )
        assertNull(request.body)
    }

    @Test
    fun aDeclineOfAnInviteThatIsAlreadyGoneIsNotAFailure() {
        val transport = FakeTransport(PartyResponse(404, ""))
        val response = InvitePartyMember(api(transport)).decline(FRIEND)
        assertEquals(404, response.status)
    }

    @Test
    fun joinSendsPostToTheMemberJoinPath() {
        val transport = FakeTransport()
        JoinPartyById(api(transport)).join(PARTY, connection())

        val request = transport.only()
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY/members/$ME/join",
            request.url
        )
    }

    @Test
    fun joinBodyIsTheConnectionAndAnEmptyMeta() {
        val transport = FakeTransport()
        JoinPartyById(api(transport)).join(PARTY, connection())

        assertEquals(
            "{\"connection\":{\"id\":\"conn-1\",\"deployment_id\":\"$DEPLOYMENT\"," +
                "\"meta\":{\"platform\":\"WIN\",\"game\":\"fn\"}},\"meta\":{}}",
            transport.only().body
        )
    }

    @Test
    fun keepAliveSendsAnEmptyJsonObject() {
        val transport = FakeTransport()
        JoinPartyById(api(transport)).keepAlive(PARTY)

        val request = transport.only()
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY/members/$ME/keep-alive",
            request.url
        )
        assertEquals("{}", request.body)
    }

    @Test
    fun joinRequestGoesToTheOwnerJoinRequestsPathWithAnEmptyBody() {
        val transport = FakeTransport()
        RequestToJoinParty(api(transport)).send(FRIEND)

        val request = transport.only()
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$FRIEND/joinRequests/$ME",
            request.url
        )
        assertEquals("{}", request.body)
    }

    @Test
    fun aJoinRequestThatAlreadyExistsIsNotAFailure() {
        val transport = FakeTransport(PartyResponse(409, ""))
        val response = RequestToJoinParty(api(transport)).send(FRIEND)
        assertEquals(409, response.status)
    }

    @Test
    fun aJoinRequestToSomeoneInNoPartySaysSo() {
        val transport = FakeTransport(PartyResponse(404, """{"errorCode":"errors.com.epicgames.party.not_found"}"""))
        try {
            RequestToJoinParty(api(transport)).send(FRIEND)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(404, e.status)
            assertEquals("They are not in a party that you can join.", e.speakable)
        }
    }

    @Test
    fun declineJoinRequestDeletesTheRequesterEntryOnMyUser() {
        val transport = FakeTransport(PartyResponse(204, ""))
        RequestToJoinParty(api(transport)).decline(FRIEND)

        val request = transport.only()
        assertEquals("DELETE", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$ME/joinRequests/$FRIEND",
            request.url
        )
    }

    @Test
    fun kickDeletesTheMemberFromTheParty() {
        val transport = FakeTransport(PartyResponse(204, ""))
        KickPartyMember(api(transport)).kick(PARTY, FRIEND)

        val request = transport.only()
        assertEquals("DELETE", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY/members/$FRIEND",
            request.url
        )
        assertNull(request.body)
    }

    @Test
    fun leaveDeletesMyOwnMembership() {
        val transport = FakeTransport(PartyResponse(204, ""))
        KickPartyMember(api(transport)).leave(PARTY)

        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY/members/$ME",
            transport.only().url
        )
    }

    @Test
    fun aMembershipThatIsAlreadyGoneIsNotAFailure() {
        val transport = FakeTransport(PartyResponse(404, ""))
        val response = KickPartyMember(api(transport)).leave(PARTY)
        assertEquals(404, response.status)
    }

    @Test
    fun promotePostsAnEmptyBody() {
        val transport = FakeTransport()
        PromotePartyMember(api(transport)).promote(PARTY, FRIEND)

        val request = transport.only()
        assertEquals("POST", request.method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY/members/$FRIEND/promote",
            request.url
        )
        assertEquals("{}", request.body)
    }

    @Test
    fun aBaseUrlWithoutTrailingSlashIsUsedAsGiven() {
        val transport = FakeTransport(PartyResponse(204, ""))
        val custom = EosPartyApi(
            transport = transport,
            accessToken = { TOKEN },
            selfAccountId = ME,
            baseUrl = "https://example.test/party"
        )
        KickPartyMember(custom).leave(PARTY)

        assertEquals("https://example.test/party/parties/$PARTY/members/$ME", transport.only().url)
    }
}

class EosPartiesReadTest {

    @Test
    fun stateReadsTheUserRecordAndParsesPartyInvitesAndRequests() {
        val transport = FakeTransport(PartyResponse(200, STATE_WITH_PARTY))
        val state = FetchPartyState(api(transport)).state()

        assertEquals("$OTHER_PARTY", state.party?.id)
        assertEquals(ME, state.party?.leaderId)
        assertEquals("conv-1", state.party?.chatConversationId)
        assertEquals(listOf(ME, FRIEND), state.party?.memberIds)
        assertEquals(1, state.invites.size)
        assertEquals(PARTY, state.invites[0].partyId)
        assertEquals(FRIEND, state.invites[0].inviterId)
        assertEquals("Friend", state.invites[0].inviterName)
        assertEquals(FRIEND, state.joinRequests[0].requesterId)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$ME",
            transport.only().url
        )
    }

    @Test
    fun theGameConnectionIsTheOneWhoseMetaSaysFortnite() {
        val state = PartyStateParser.parseState(STATE_WITH_PARTY)
        val found = PartyStateParser.gameConnection(state.party!!.members, ME)
        assertEquals("conn-game", found?.id)
        assertEquals(DEPLOYMENT, found?.deploymentId)
    }

    @Test
    fun aConnectionIdWithSubEasCountsAsTheGame() {
        val state = PartyStateParser.parseState(
            """{"current":{"id":"$PARTY","members":[{"account_id":"$ME",
               "connections":[{"id":"abc#sub-eas-1","meta":{"game":"other"}}]}]}}"""
        )
        val found = PartyStateParser.gameConnection(state.party!!.members, ME)
        assertEquals("abc#sub-eas-1", found?.id)
        assertEquals(DEPLOYMENT, found?.deploymentId)
    }

    @Test
    fun noPartyAnswers404AndMeansNoParty() {
        val transport = FakeTransport(PartyResponse(404, ""))
        val state = FetchPartyState(api(transport)).state()

        assertNull(state.party)
        assertTrue(state.invites.isEmpty())
        assertTrue(state.joinRequests.isEmpty())
    }

    @Test
    fun thePartyByIdReadParsesTheCurrentRecord() {
        val transport = FakeTransport(PartyResponse(200, """{"current":{"id":"$PARTY","party_lead":"$ME",
            "members":[{"account_id":"$ME","connections":[{"id":"c","meta":{"game":"fn"}}]}]}}"""))
        val party = FetchPartyState(api(transport)).party(PARTY)

        assertEquals(PARTY, party?.id)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY",
            transport.only().url
        )
    }

    @Test
    fun anExpiredInviteIsAPartyThatAnswers404() {
        val transport = FakeTransport(PartyResponse(404, ""))
        try {
            AcceptPartyInvite(api(transport)).accept(PartyInvite(PARTY, FRIEND))
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("That invite has expired.", e.speakable)
            assertEquals(1, transport.requests.size)
        }
    }

    @Test
    fun acceptingLeavesTheOldPartyThenJoinsWithTheGameConnection() {
        val transport = FakeTransport(
            // 1. the invited party
            PartyResponse(200, """{"current":{"id":"$PARTY","members":[]}}"""),
            // 2. my state: I am in another party, and my game connection is there
            PartyResponse(200, STATE_WITH_PARTY),
            // 3. leave the old party
            PartyResponse(204, ""),
            // 4. join the invited party
            PartyResponse(200, """{"id":"$PARTY"}""")
        )
        AcceptPartyInvite(api(transport)).accept(PartyInvite(PARTY, FRIEND))

        assertEquals(4, transport.requests.size)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY",
            transport.sent(0).url
        )
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/users/$ME",
            transport.sent(1).url
        )
        assertEquals("DELETE", transport.sent(2).method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$OTHER_PARTY/members/$ME",
            transport.sent(2).url
        )
        assertEquals("POST", transport.sent(3).method)
        assertEquals(
            "https://api.epicgames.dev/epic/party/internal/v2/parties/$PARTY/members/$ME/join",
            transport.sent(3).url
        )
        assertTrue(transport.sent(3).body!!.contains("conn-game"))
    }

    @Test
    fun noRunningGameStopsTheJoin() {
        val transport = FakeTransport(
            PartyResponse(200, """{"current":{"id":"$PARTY","members":[]}}"""),
            PartyResponse(200, """{"current":{"id":"$OTHER_PARTY","party_lead":"$ME",
                "members":[{"account_id":"$ME","connections":[{"id":"conn-chat","meta":{"game":"other"}}]}]}}"""),
            PartyResponse(200, """{"current":{"id":"$OTHER_PARTY","members":[{"account_id":"$ME",
                "connections":[{"id":"conn-chat","meta":{"game":"other"}}]}]}}""")
        )
        try {
            AcceptPartyInvite(api(transport)).accept(PartyInvite(PARTY, FRIEND))
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("Start Fortnite to join a party.", e.speakable)
            // The join was never sent.
            assertEquals(3, transport.requests.size)
            assertTrue(transport.requests.none { it.url.endsWith("/join") })
        }
    }
}

class EosPartiesErrorTest {

    @Test
    fun missingTokenStopsBeforeTheNetwork() {
        val transport = FakeTransport()
        val failing = api(transport, token = null)

        try {
            InvitePartyMember(failing).invite(FRIEND)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertTrue(e.speakable, e.speakable.contains("not signed in"))
            assertTrue(transport.requests.isEmpty())
            assertNull(e.status)
        }
    }

    @Test
    fun notFoundBecomesASpeakableSentenceAboutTheParty() {
        val transport = FakeTransport(
            PartyResponse(404, """{"errorCode":"errors.com.epicgames.party.not_found","errorMessage":"nope","numericErrorCode":51002}""")
        )

        try {
            JoinPartyById(api(transport)).join(PARTY, connection())
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(404, e.status)
            assertEquals("errors.com.epicgames.party.not_found", e.errorCode)
            assertEquals(
                "The party service could not find that party or player for joining the party. It may have closed.",
                e.speakable
            )
            assertTrue(e.logLine.contains("HTTP 404"))
            assertTrue(e.logLine.contains("errors.com.epicgames.party.not_found"))
        }
    }

    @Test
    fun unauthorizedSaysThePartyLinkWasRefusedAndNeverAsksForASignIn() {
        val transport = FakeTransport(
            PartyResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized","numericErrorCode":1002}""")
        )

        try {
            KickPartyMember(api(transport)).kick(PARTY, FRIEND)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(PartyException.PARTY_LINK_REFUSED, e.speakable)
            assertFalse(
                "a refused party link never asks for a sign-in: " + e.speakable,
                e.speakable.contains("sign in again", ignoreCase = true)
            )
        }
    }

    @Test
    fun serverErrorTellsThePlayerToTryAgain() {
        val transport = FakeTransport(PartyResponse(503, ""))

        try {
            RequestToJoinParty(api(transport)).send(FRIEND)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertNull(e.errorCode)
            assertEquals(
                "The party service had a problem with the request to join. Try again in a moment.",
                e.speakable
            )
        }
    }

    @Test
    fun transportFailureBecomesASpeakableConnectionSentence() {
        val broken = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse = throw java.io.IOException("boom")
        }

        try {
            InvitePartyMember(api(broken)).invite(FRIEND)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(
                "The connection failed while sending the party invite. Check your connection.",
                e.speakable
            )
        }
    }
}

/**
 * A failed party read says why. A busy service and a broken one used to read the
 * same: "The party service is not answering."
 */
class FetchPartyStateSpeechTest {

    private fun readFailure(status: Int, body: String = ""): PartyException {
        val transport = FakeTransport(PartyResponse(status, body))
        var caught: PartyException? = null
        try {
            FetchPartyState(api(transport)).state()
        } catch (e: PartyException) {
            caught = e
        }
        val failure = caught ?: throw AssertionError("expected a PartyException")
        assertEquals(status, failure.status)
        return failure
    }

    @Test
    fun aBusyServiceSaysItIsBusyAndNotThatItDidNotAnswer() {
        val e = readFailure(429)

        assertTrue(e.speakable, e.speakable.contains("busy"))
        assertFalse(
            "a 429 was said as a service that did not answer: " + e.speakable,
            e.speakable == PartyException.PARTY_UNAVAILABLE
        )
    }

    @Test
    fun aBrokenServiceSaysItHadAProblem() {
        val e = readFailure(500)

        assertTrue(e.speakable, e.speakable.contains("had a problem"))
        assertFalse(
            "a 500 was said as a service that did not answer: " + e.speakable,
            e.speakable == PartyException.PARTY_UNAVAILABLE
        )
    }

    @Test
    fun aBusyServiceAndABrokenOneDoNotSoundTheSame() {
        assertTrue(readFailure(429).speakable != readFailure(500).speakable)
    }
}

/** A refused party call: one fresh party token, one retry, never a loop. */
class PartyCallRefusalTest {

    @Test
    fun aRefusedPartyCallIsRetriedOnceWithAFreshPartyToken() {
        val transport = FakeTransport(
            PartyResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}"""),
            PartyResponse(200, """{"current":null}""")
        )
        val logs = mutableListOf<String>()
        var renewals = 0
        val api = EosPartyApi(
            transport = transport,
            accessToken = { "old-token" },
            selfAccountId = ME,
            newCorrelationId = { "correlation-id-for-test" },
            renewToken = { renewals += 1; "fresh-token" },
            log = { logs.add(it) }
        )

        FetchPartyState(api).state()

        assertEquals(2, transport.requests.size)
        assertEquals("Bearer old-token", transport.sent(0).headers["Authorization"])
        assertEquals("Bearer fresh-token", transport.sent(1).headers["Authorization"])
        assertEquals("one fresh token, not two", 1, renewals)
        val line = logs.single()
        assertTrue("the step: $line", line.contains("reading your party"))
        assertTrue("the status: $line", line.contains("HTTP 401"))
        assertTrue("Epic's code: $line", line.contains("errors.com.epicgames.unauthorized"))
    }

    @Test
    fun aSecondRefusalStandsAfterOneRetry() {
        val transport = FakeTransport(
            PartyResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}"""),
            PartyResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")
        )
        val logs = mutableListOf<String>()
        var renewals = 0
        val api = EosPartyApi(
            transport = transport,
            accessToken = { "old-token" },
            selfAccountId = ME,
            newCorrelationId = { "correlation-id-for-test" },
            renewToken = { renewals += 1; "fresh-token" },
            log = { logs.add(it) }
        )

        try {
            FetchPartyState(api).state()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(401, e.status)
            assertTrue("the status is spoken: " + e.speakable, e.speakable.contains("HTTP 401"))
            assertTrue(
                "Epic's errorCode is spoken: " + e.speakable,
                e.speakable.contains("errors.com.epicgames.unauthorized")
            )
            assertEquals("errors.com.epicgames.unauthorized", e.errorCode)
        }
        assertEquals("two calls, never a spin", 2, transport.requests.size)
        assertEquals(1, renewals)
        assertTrue(
            "the final failure is logged: " + logs,
            logs.last().contains("failed (HTTP 401)")
        )
    }

    @Test
    fun aForbiddenPartyCallIsNotSentASecondTime() {
        val transport = FakeTransport(
            PartyResponse(403, """{"errorCode":"errors.com.epicgames.party.forbidden"}""")
        )
        val logs = mutableListOf<String>()
        var renewals = 0
        val api = EosPartyApi(
            transport = transport,
            accessToken = { "old-token" },
            selfAccountId = ME,
            newCorrelationId = { "correlation-id-for-test" },
            renewToken = { renewals += 1; "fresh-token" },
            log = { logs.add(it) }
        )

        try {
            InvitePartyMember(api).invite(FRIEND)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(403, e.status)
            assertEquals(
                "a 403 is a refusal, not a spent token",
                PartyException.PARTY_REFUSED,
                e.speakable
            )
        }
        assertEquals("one press made one invite", 1, transport.requests.size)
        assertEquals("a 403 never mints a party token", 0, renewals)
        assertEquals(1, logs.size)
        assertTrue(
            "the one refusal is logged: " + logs,
            logs.single().contains("failed (HTTP 403)")
        )
    }
}
