package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The live party read calls the game-facing party service exactly as the
 * reference client does: singular `user`, Epic `eg1` bearer, and the plain
 * state parser. Proved live on 2026-12-15 against his account.
 */
class LegacyPartyReadTest {

    private class CaptureTransport(private val response: PartyResponse) : PartyTransport {
        val requests = mutableListOf<PartyRequest>()
        override fun send(request: PartyRequest): PartyResponse {
            requests.add(request)
            return response
        }
    }

    private val me = "0123456789abcdef0123456789abcdef"

    @Test
    fun reads_the_singular_user_route_with_the_epic_token() {
        val body = """{"current":[{"id":"party-1","party_lead":"$me",
            "members":[{"account_id":"$me","meta":{}}]}]}"""
        val transport = CaptureTransport(PartyResponse(200, body))
        val reader = LegacyPartyRead(
            transport = transport,
            accessToken = { "eg1-test-token" },
            selfAccountId = me
        )

        val state = reader.state()

        val sent = transport.requests.single()
        assertEquals("GET", sent.method)
        assertEquals(
            "https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/user/$me",
            sent.url
        )
        assertEquals("Bearer eg1-test-token", sent.headers["Authorization"])
        assertNull(sent.body)
        assertEquals("party-1", state.party?.id)
    }

    @Test
    fun a_404_is_no_party_not_a_failure() {
        val transport = CaptureTransport(PartyResponse(404, "{}"))
        val reader = LegacyPartyRead(
            transport = transport,
            accessToken = { "eg1-test-token" },
            selfAccountId = me
        )

        val state = reader.state()

        assertNull(state.party)
    }
}
