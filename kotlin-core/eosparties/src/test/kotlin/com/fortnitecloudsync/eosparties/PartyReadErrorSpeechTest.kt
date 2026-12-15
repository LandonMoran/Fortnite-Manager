package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TEST_ME = "0123456789abcdef0123456789abcdef"
private const val TEST_PARTY = "aaaabbbbccccddddeeeeffff00001111"

private class OneAnswer(vararg script: PartyResponse) : PartyTransport {
    private val answers = script.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (answers.isEmpty()) PartyResponse(500, "") else answers.removeAt(0)
    }
}

/** A failed party read speaks the HTTP status and Epic's errorCode. */
class PartyReadErrorSpeechTest {

    private fun api(transport: PartyTransport) = EosPartyApi(
        transport = transport,
        accessToken = { "test-token" },
        selfAccountId = TEST_ME,
        newCorrelationId = { "correlation-id-for-test" }
    )

    @Test
    fun a_refused_party_read_speaks_the_status_and_the_error_code() {
        val transport = OneAnswer(
            PartyResponse(
                429,
                """{"errorCode":"errors.com.epicgames.party.rate_limited","errorMessage":"slow down"}"""
            )
        )

        var caught: PartyException? = null
        try {
            FetchPartyState(api(transport)).state()
        } catch (e: PartyException) {
            caught = e
        }
        val error = caught ?: throw AssertionError("expected a PartyException")

        assertEquals(429, error.status)
        assertEquals("errors.com.epicgames.party.rate_limited", error.errorCode)
        assertTrue("the status is spoken: " + error.speakable, error.speakable.contains("HTTP 429"))
        assertTrue(
            "Epic's errorCode is spoken: " + error.speakable,
            error.speakable.contains("errors.com.epicgames.party.rate_limited")
        )
    }

    @Test
    fun a_failed_party_record_read_speaks_the_status_too() {
        val transport = OneAnswer(
            PartyResponse(503, """{"errorCode":"errors.com.epicgames.party.unavailable"}""")
        )

        var caught: PartyException? = null
        try {
            FetchPartyState(api(transport)).party(TEST_PARTY)
        } catch (e: PartyException) {
            caught = e
        }
        val error = caught ?: throw AssertionError("expected a PartyException")

        assertEquals(503, error.status)
        assertEquals("errors.com.epicgames.party.unavailable", error.errorCode)
        assertTrue(error.speakable.contains("HTTP 503"))
        assertTrue(error.speakable.contains("errors.com.epicgames.party.unavailable"))
    }
}
