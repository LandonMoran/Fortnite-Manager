package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val OLD_TOKEN = "connect-old"
private const val NEW_TOKEN = "connect-new"

private class Refusing(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeAt(0)
    }
}

class LockerRepairTest {

    private fun api(transport: PartyTransport, renew: () -> String?) = LockerApi(
        transport = transport,
        accessToken = { OLD_TOKEN },
        accountId = ACCOUNT,
        renewToken = renew
    )

    @Test
    fun one_refusal_costs_exactly_two_requests_and_uses_the_fresh_token() {
        val transport = Refusing(
            PartyResponse(401, """{"errorCode":"invalid_token"}"""),
            PartyResponse(200, """{"loadoutPresets":[]}""")
        )
        var renewals = 0
        val api = api(transport) { renewals++; NEW_TOKEN }

        val response = api.raw("GET", LockerApi.ITEMS, null, "reading your presets")

        assertEquals(200, response.status)
        assertEquals("one repair", 1, renewals)
        assertEquals("the refused call and one retry", 2, transport.requests.size)
        assertEquals("Bearer $OLD_TOKEN", transport.requests[0].headers["Authorization"])
        assertEquals("Bearer $NEW_TOKEN", transport.requests[1].headers["Authorization"])
        // The retry is the same call, not a different one.
        assertEquals(transport.requests[0].url, transport.requests[1].url)
        assertEquals(transport.requests[0].method, transport.requests[1].method)
    }

    @Test
    fun a_second_refusal_is_one_sentence_and_no_third_request() {
        val transport = Refusing(
            PartyResponse(401, "{}"),
            PartyResponse(401, "{}")
        )
        val api = api(transport) { NEW_TOKEN }

        try {
            api.raw("GET", LockerApi.ITEMS, null, "reading your presets")
            fail("expected a LockerException")
        } catch (e: LockerException) {
            assertEquals(LockerApi.LOCKER_REFUSED_AGAIN, e.speakable)
            assertTrue(e.speakable.endsWith("."))
            assertEquals("no loop", 2, transport.requests.size)
        }
    }

    @Test
    fun a_refusal_with_no_fresh_token_is_reported_as_it_is() {
        val transport = Refusing(PartyResponse(401, "{}"))
        val api = api(transport) { null }

        val response = api.raw("GET", LockerApi.ITEMS, null, "reading your presets")

        assertEquals(401, response.status)
        assertEquals("nothing to retry with", 1, transport.requests.size)
    }
}
