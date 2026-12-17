package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class Audit19CoreDiscoveryTest {

    private fun searchWith(searchBody: String, linkBody: String = "{}") = ModeSearch(
        transport = FakeTransport { request ->
            if (request.url.contains("/api/island-search/v1/search")) {
                DiscoveryResponse(200, searchBody)
            } else {
                DiscoveryResponse(200, linkBody)
            }
        },
        accessToken = Fixtures.USER_TOKEN,
        accountId = Fixtures.ACCOUNT_ID,
    )

    @Test
    fun `a malformed search result row fails the search`() {
        val bodies = listOf(
            """{"results":[123]}""",
            """{"results":[null]}""",
            """{"results":[{}]}""",
            """{"results":[{"linkCode":123}]}""",
            """{"results":[{"linkCode":""}]}""",
            """{"results":[{"linkCode":"   "}]}"""
        )
        for (body in bodies) {
            assertThrows(DiscoveryFailure::class.java) {
                searchWith(body).search("test")
            }
        }
    }

    @Test
    fun `a link reply that is not a JSON object fails the search`() {
        val search = """{"results":[{"linkCode":"playlist_one","globalCCU":5}]}"""
        for (body in listOf("not json", "[]", "\"text\"", "null", "123")) {
            assertThrows(DiscoveryFailure::class.java) {
                searchWith(search, body).search("test")
            }
        }
    }
}
