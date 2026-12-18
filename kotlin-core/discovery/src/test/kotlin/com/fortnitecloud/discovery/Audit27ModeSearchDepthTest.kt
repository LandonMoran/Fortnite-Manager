package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** Audit 27 item 9: deeply nested JSON fails normally instead of overflowing the stack. */
class Audit27ModeSearchDepthTest {

    private val deep = "[".repeat(5000) + "]".repeat(5000)

    @Test
    fun deeply_nested_search_reply_fails_the_search() {
        val search = ModeSearch(
            transport = FakeTransport { DiscoveryResponse(200, deep) },
            accessToken = Fixtures.USER_TOKEN,
            accountId = Fixtures.ACCOUNT_ID,
        )
        assertThrows(DiscoveryFailure::class.java) { search.search("test") }
    }

    @Test
    fun deeply_nested_links_reply_fails_the_search() {
        val search = ModeSearch(
            transport = FakeTransport { request ->
                if (request.url.contains("/api/island-search/v1/search")) {
                    DiscoveryResponse(
                        200,
                        """{"results":[{"linkCode":"playlist_one","globalCCU":5}]}"""
                    )
                } else {
                    DiscoveryResponse(200, deep)
                }
            },
            accessToken = Fixtures.USER_TOKEN,
            accountId = Fixtures.ACCOUNT_ID,
        )
        assertThrows(DiscoveryFailure::class.java) { search.search("test") }
    }
}
