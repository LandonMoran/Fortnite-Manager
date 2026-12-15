package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val GZIP_ME = "0123456789abcdef0123456789abcdef"
private const val GZIP_TOKEN = "connect-token"

private class Keeping : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    override fun send(request: PartyRequest): PartyResponse {
        requests += request
        return if (request.url.contains("/cosmetic-data")) {
            PartyResponse(200, """{"items":[{"templateId":"AthenaCharacter:character_one"}]}""")
        } else {
            PartyResponse(200, """{"loadouts":{},"loadoutPresets":[]}""")
        }
    }
}

/**
 * Which calls ask for a gzip reply.
 *
 * A page of the whole catalogue is a big read, so it asks for gzip. A small call
 * keeps the exact headers its Python reference sends, so it asks for nothing.
 * Before this fix every call went out plain and a page could time out on a slow
 * link.
 */
class LockerGzipTest {

    @Test
    fun a_catalogue_page_asks_for_gzip() {
        val transport = Keeping()
        val api = LockerApi(transport, { GZIP_TOKEN }, GZIP_ME, bigTransport = transport)

        LockerCatalog(api, sleep = { }).read()

        assertTrue("no page was sent", transport.requests.isNotEmpty())
        assertTrue(
            "a catalogue page went out without asking for gzip",
            transport.requests.filter { it.url.contains("/cosmetic-data") }.all { it.gzip },
        )
    }

    @Test
    fun a_small_read_keeps_its_exact_headers_and_asks_for_nothing() {
        val transport = Keeping()
        val api = LockerApi(transport, { GZIP_TOKEN }, GZIP_ME, bigTransport = transport)

        LockerService(api).group()

        assertEquals(1, transport.requests.size)
        val request = transport.requests.single()
        assertFalse("a small read asked for gzip", request.gzip)
        assertEquals(
            listOf("Authorization", "Accept", "X-Epic-Correlation-ID", "User-Agent"),
            request.headers.keys.toList(),
        )
    }

    @Test
    fun a_renewed_page_keeps_asking_for_gzip() {
        var calls = 0
        val transport = object : PartyTransport {
            val requests = mutableListOf<PartyRequest>()
            override fun send(request: PartyRequest): PartyResponse {
                requests += request
                calls++
                return if (calls == 1) {
                    PartyResponse(401, """{"errorCode":"unauthorized"}""")
                } else {
                    PartyResponse(200, """{"items":[]}""")
                }
            }
        }
        val api = LockerApi(
            transport,
            { GZIP_TOKEN },
            GZIP_ME,
            bigTransport = transport,
            renewToken = { "second-token" },
        )

        LockerCatalog(api, sleep = { }).read()

        assertEquals(2, transport.requests.size)
        assertTrue("the renewed page stopped asking for gzip", transport.requests[1].gzip)
        assertEquals(
            "Bearer second-token",
            transport.requests[1].headers["Authorization"],
        )
    }
}
