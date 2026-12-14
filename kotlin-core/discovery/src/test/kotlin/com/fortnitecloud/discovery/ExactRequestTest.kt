package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The requests must match the reference calls in `docs/DISCOVERY_SEARCH.md` byte for byte:
 * same method, same path and query, same header order, same field order in the body.
 */
class ExactRequestTest {
    private fun routed(): FakeTransport = FakeTransport { request ->
        when {
            request.url.contains("/api/island-search/v1/search") ->
                DiscoveryResponse(200, Fixtures.SEARCH_RESULTS)
            request.url.contains("/api/v2/discovery/link-entries") ->
                DiscoveryResponse(200, """{"playlist_forbiddenfruitnobuildbrsolo":{"globalCCU":4000}}""")
            request.url.contains("/links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo") ->
                DiscoveryResponse(200, Fixtures.BLITZ_SOLO_RECORD)
            request.url.contains("/api/v2/discovery/surface/") ->
                DiscoveryResponse(200, Fixtures.SURFACE)
            request.url.contains("/fortnite/api/discovery/accessToken/") ->
                DiscoveryResponse(200, """{"branchName":"++Fortnite+Release-37.00","appId":"Fortnite","token":"DISCOVERY-TOKEN"}""")
            else -> DiscoveryResponse(200, "{}")
        }
    }

    private fun search(transport: FakeTransport) = ModeSearch(
        transport = transport,
        accessToken = Fixtures.USER_TOKEN,
        discoveryAccessToken = Fixtures.DISCOVERY_TOKEN,
        accountId = Fixtures.ACCOUNT_ID,
    )

    @Test
    fun `surface request is byte for byte the reference call`() {
        val transport = routed()
        search(transport).surface(DiscoverySurface.FRONTEND, Fixtures.context)

        assertEquals(
            """
POST /api/v2/discovery/surface/CreativeDiscoverySurface_Frontend?appId=Fortnite&stream=%2B%2BFortnite%2BRelease-37.00 HTTP/1.1
Host: fn-service-discovery-live-public.ogs.live.on.epicgames.com
Authorization: bearer USER-TOKEN
X-Epic-Access-Token: DISCOVERY-TOKEN
Content-Type: application/json

{"playerId":"94b1569506b04f9f8557af611e8c5e47","partyMemberIds":["94b1569506b04f9f8557af611e8c5e47"],"accountLevel":4238,"battlepassLevel":108,"locale":"en","matchmakingRegion":"EU","platform":"Windows","isCabined":false,"ratingAuthority":"USK","rating":"USK_AGE_12","numLocalPlayers":1}
            """.trimIndent(),
            transport.requests.single().wire(),
        )
    }

    @Test
    fun `browse surface uses its own name`() {
        val transport = routed()
        search(transport).surface(DiscoverySurface.BROWSE, Fixtures.context)

        assertEquals(
            "/api/v2/discovery/surface/CreativeDiscoverySurface_Browse" +
                "?appId=Fortnite&stream=%2B%2BFortnite%2BRelease-37.00",
            transport.requests.single().url.substringAfter("on.epicgames.com"),
        )
    }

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
    fun `lookup reads link entries then the mnemonic record`() {
        val transport = routed()
        search(transport).lookup("playlist_forbiddenfruitnobuildbrsolo")

        assertEquals(
            """
POST /api/v2/discovery/link-entries HTTP/1.1
Host: fn-service-discovery-live-public.ogs.live.on.epicgames.com
Authorization: bearer USER-TOKEN
X-Epic-Access-Token: DISCOVERY-TOKEN
Content-Type: application/json

{"linkCodes":["playlist_forbiddenfruitnobuildbrsolo"]}
            """.trimIndent(),
            transport.requests[0].wire(),
        )
        assertEquals(
            "GET /links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo HTTP/1.1\n" +
                "Host: links-public-service-live.ol.epicgames.com\n" +
                "Authorization: bearer USER-TOKEN\n" +
                "\n",
            transport.requests[1].wire(),
        )
    }

    @Test
    fun `access token request is the mcp route with an encoded branch`() {
        val transport = routed()
        assertEquals("DISCOVERY-TOKEN", search(transport).fetchDiscoveryAccessToken(Fixtures.context.branch))

        assertEquals(
            "GET /fortnite/api/discovery/accessToken/%2B%2BFortnite%2BRelease-37.00 HTTP/1.1\n" +
                "Host: fngw-mcp-gc-livefn.ol.epicgames.com\n" +
                "Authorization: bearer USER-TOKEN\n" +
                "\n",
            transport.requests.single().wire(),
        )
    }
}
