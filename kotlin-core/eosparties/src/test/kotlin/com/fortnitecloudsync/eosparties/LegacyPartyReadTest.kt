package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    private class QueueTransport(vararg responses: PartyResponse) : PartyTransport {
        private val queue = responses.toMutableList()
        val requests = mutableListOf<PartyRequest>()
        override fun send(request: PartyRequest): PartyResponse {
            requests.add(request)
            return if (queue.isEmpty()) PartyResponse(500, "{}") else queue.removeAt(0)
        }
    }

    private val me = "0123456789abcdef0123456789abcdef"

    private val partyBody = """{"current":[{"id":"party-1","party_lead":"$me",
        "members":[{"account_id":"$me","meta":{}}]}]}"""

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

    @Test
    fun a_401_retries_once_with_a_fresh_token() {
        val transport = QueueTransport(PartyResponse(401, "{}"), PartyResponse(200, partyBody))
        var renewals = 0
        val reader = LegacyPartyRead(
            transport = transport,
            accessToken = { "eg1-old" },
            selfAccountId = me,
            renewToken = {
                renewals += 1
                "eg1-fresh"
            }
        )

        val state = reader.state()

        assertEquals(2, transport.requests.size)
        assertEquals("Bearer eg1-old", transport.requests[0].headers["Authorization"])
        assertEquals("Bearer eg1-fresh", transport.requests[1].headers["Authorization"])
        assertEquals(1, renewals)
        assertEquals("party-1", state.party?.id)
    }

    @Test
    fun a_403_does_not_retry_or_renew() {
        val transport = QueueTransport(PartyResponse(403, "{}"))
        var renewals = 0
        val reader = LegacyPartyRead(
            transport = transport,
            accessToken = { "eg1-old" },
            selfAccountId = me,
            renewToken = {
                renewals += 1
                "eg1-fresh"
            }
        )

        var refused = false
        try {
            reader.state()
        } catch (e: PartyException) {
            refused = e.status == 403
        }

        assertEquals(1, transport.requests.size)
        assertEquals(0, renewals)
        assertTrue("a 403 must be reported as refused", refused)
    }

    @Test
    fun a_500_does_not_retry_or_renew() {
        val transport = QueueTransport(PartyResponse(500, "{}"), PartyResponse(200, partyBody))
        var renewed = false
        val reader = LegacyPartyRead(
            transport = transport,
            accessToken = { "eg1-old" },
            selfAccountId = me,
            renewToken = {
                renewed = true
                "eg1-fresh"
            }
        )

        try {
            reader.state()
            fail("a 500 must fail")
        } catch (_: PartyException) {
        }
        assertEquals(1, transport.requests.size)
        assertFalse("a 500 must not renew the token", renewed)
    }

    @Test
    fun a_second_refusal_does_not_loop() {
        val transport = QueueTransport(PartyResponse(401, "{}"), PartyResponse(401, "{}"))
        var renewals = 0
        val reader = LegacyPartyRead(
            transport = transport,
            accessToken = { "eg1-old" },
            selfAccountId = me,
            renewToken = {
                renewals += 1
                "eg1-fresh"
            }
        )

        try {
            reader.state()
            fail("a second refusal must fail")
        } catch (_: PartyException) {
        }
        assertEquals(2, transport.requests.size)
        assertEquals(1, renewals)
        assertTrue(transport.requests.all { it.method == "GET" })
    }
}
