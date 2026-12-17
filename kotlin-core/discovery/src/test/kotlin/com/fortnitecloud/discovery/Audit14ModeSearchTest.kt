package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Audit14ModeSearchTest {

    @Test
    fun `the link lookup encodes the code`() {
        val transport = FakeTransport { request ->
            when {
                request.url.contains("/api/island-search/v1/search") ->
                    DiscoveryResponse(
                        200,
                        """{"results":[{"linkCode":"playlist a/b+c","globalCCU":5}]}"""
                    )
                request.url.contains("/links/api/fn/mnemonic/") ->
                    DiscoveryResponse(404, """{"message":"not found"}""")
                else -> DiscoveryResponse(200, "{}")
            }
        }
        val search = ModeSearch(
            transport = transport,
            accessToken = Fixtures.USER_TOKEN,
            accountId = Fixtures.ACCOUNT_ID,
        )

        search.search("test")

        val lookup = transport.requests.first { it.url.contains("/links/api/fn/mnemonic/") }
        assertTrue(lookup.url.endsWith("/links/api/fn/mnemonic/playlist%20a%2Fb%2Bc"), lookup.url)
        assertEquals(
            "https://links-public-service-live.ol.epicgames.com/links/api/fn/mnemonic/playlist%20a%2Fb%2Bc",
            lookup.url
        )
    }
}
