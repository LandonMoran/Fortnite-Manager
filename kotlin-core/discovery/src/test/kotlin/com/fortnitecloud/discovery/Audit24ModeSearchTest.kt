package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Audit 24 item 5: fractional or out-of-range numbers do not crash a mode search. */
class Audit24ModeSearchTest {

    @Test
    fun `fractional and out-of-range numbers are ignored instead of throwing`() {
        val transport = FakeTransport { request ->
            when {
                request.url.contains("/api/island-search/v1/search") ->
                    DiscoveryResponse(
                        200,
                        """{"results":[{"linkCode":"playlist_test","globalCCU":1.5}]}"""
                    )
                request.url.contains("/links/api/fn/mnemonic/") ->
                    DiscoveryResponse(
                        200,
                        """{"metadata":{"title":"Mode","matchmakingV2":""" +
                            """{"maxTeamSize":2.5,"maxPlayers":99999999999999999999}}}"""
                    )
                else -> DiscoveryResponse(200, "{}")
            }
        }
        val search = ModeSearch(
            transport = transport,
            accessToken = Fixtures.USER_TOKEN,
            accountId = Fixtures.ACCOUNT_ID,
        )

        val results = search.search("test")

        assertEquals(1, results.size)
        assertEquals("Mode", results.single().title)
        assertEquals(0, results.single().teamSize)
        assertEquals(0, results.single().maxPlayers)
    }
}
