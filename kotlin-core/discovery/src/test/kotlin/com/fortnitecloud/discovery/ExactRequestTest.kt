package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The search and links requests must match the reference calls in `docs/DISCOVERY_SEARCH.md`
 * byte for byte: same method, same path and query, same header order, same field order in the body.
 */
class ExactRequestTest {
    private fun routed(): FakeTransport = FakeTransport { request ->
        when {
            request.url.contains("/api/island-search/v1/search") ->
                DiscoveryResponse(200, Fixtures.SEARCH_RESULTS)
            request.url.contains("/links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo") ->
                DiscoveryResponse(200, Fixtures.BLITZ_SOLO_RECORD)
            else -> DiscoveryResponse(200, "{}")
        }
    }

    private fun search(transport: FakeTransport) = ModeSearch(
        transport = transport,
        accessToken = Fixtures.USER_TOKEN,
        accountId = Fixtures.ACCOUNT_ID,
    )

    @Test
    fun `search request is byte for byte the reference call`() {
        val transport = routed()
        search(transport).search("blitz royale")

        assertEquals(
            """
POST /api/island-search/v1/search?accountId=94b1569506b04f9f8557af611e8c5e47 HTTP/1.1
Host: fngw-svc-gc-livefn.ol.epicgames.com
Authorization: bearer USER-TOKEN
Content-Type: application/json

{"namespace":"fortnite","context":[],"locale":"en-US-POSIX","search":"blitz royale","orderBy":"globalCCU","ratingAuthority":"","rating":"","page":0}
            """.trimIndent(),
            transport.requests.first().wire(),
        )
    }

    @Test
    fun `search sends the page number`() {
        val transport = routed()
        search(transport).search("blitz royale", page = 2)

        assertTrue(transport.requests.first().body.endsWith("\"page\":2}"))
    }

    @Test
    fun `the links lookup is one plain mnemonic read`() {
        val transport = routed()
        search(transport).search("blitz royale")

        assertEquals(
            "GET /links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo HTTP/1.1\n" +
                "Host: links-public-service-live.ol.epicgames.com\n" +
                "Authorization: bearer USER-TOKEN\n" +
                "\n",
            transport.requests[1].wire(),
        )
    }
}
