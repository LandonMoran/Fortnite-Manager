package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

// Fake ids only. They are not real accounts.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val PARTY = "aaaabbbbccccddddeeeeffff00001111"
private const val TOKEN = "test-token"

// A page that is not JSON, as a captive portal or a proxy answers 200 with.
private const val NOT_JSON = "<html><body>Sign in to the network</body></html>"

private class BodyTransport(vararg script: PartyResponse) : PartyTransport {
    private val scripted = ArrayDeque(script.toList())
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (scripted.isEmpty()) PartyResponse(200, "{}") else scripted.removeFirst()
    }
}

private fun bodyApi(transport: PartyTransport): EosPartyApi = EosPartyApi(
    transport = transport,
    accessToken = { TOKEN },
    selfAccountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * A 200 whose body cannot be read is a failed read. It is never `no party`: the
 * app did not read a party, so it does not know whether there is one.
 */
class PartyBodyReadTest {

    @Test
    fun aStateBodyThatIsNotJsonSaysTheReadFailedAndNotNoParty() {
        val transport = BodyTransport(PartyResponse(200, NOT_JSON))

        try {
            FetchPartyState(bodyApi(transport)).state()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
            assertEquals("reading your party", e.operation)
        }
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun aPartyBodyThatIsNotJsonIsNotAPartyThatClosed() {
        val transport = BodyTransport(PartyResponse(200, NOT_JSON))

        try {
            FetchPartyState(bodyApi(transport)).party(PARTY)
            fail("expected a PartyException, not null")
        } catch (e: PartyException) {
            assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
        }
    }

    @Test
    fun theParserItselfNeverThrowsAParseError() {
        try {
            PartyStateParser.parseState(NOT_JSON)
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
        }
    }

    @Test
    fun aGoodBodyStillParsesToAParty() {
        val body = """{"current":{"id":"$PARTY","party_lead":"$ME","members":[
            {"account_id":"$ME","account_dn":"Me"}]},"invites":[],"join_requests":[]}"""

        val state = PartyStateParser.parseState(body)

        assertEquals(PARTY, state.party?.id)
        assertEquals(listOf(ME), state.party?.memberIds)
        assertEquals(ME, state.party?.leaderId)
    }

    @Test
    fun a404OnThePartyCallIsStillNoPartyAndNotAFailedRead() {
        val transport = BodyTransport(PartyResponse(404, ""))

        assertEquals(null, FetchPartyState(bodyApi(transport)).party(PARTY))
    }

    @Test
    fun aPartyBodyWithNullCurrentOrBlankIdIsNotARealParty() {
        assertEquals(
            null,
            FetchPartyState(bodyApi(BodyTransport(PartyResponse(200, """{"current":null}""")))).party(PARTY)
        )
        assertEquals(
            null,
            FetchPartyState(bodyApi(BodyTransport(PartyResponse(200, "{}")))).party(PARTY)
        )
        assertEquals(
            null,
            FetchPartyState(bodyApi(BodyTransport(PartyResponse(200, """{"current":{}}""")))).party(PARTY)
        )
    }

    @Test
    fun accepting_an_invite_whose_party_body_is_empty_says_it_expired() {
        val transport = BodyTransport(PartyResponse(200, """{"current":null}"""))
        try {
            AcceptPartyInvite(bodyApi(transport)).accept(PartyInvite(PARTY, ME))
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals("That invite has expired.", e.speakable)
        }
    }
}
