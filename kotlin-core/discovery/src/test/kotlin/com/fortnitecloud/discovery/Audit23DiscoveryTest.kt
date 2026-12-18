package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class A23Transport(
    private val handler: (DiscoveryRequest) -> DiscoveryResponse
) : DiscoveryTransport {
    val requests = mutableListOf<DiscoveryRequest>()
    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return handler(request)
    }
}

class Audit23DiscoveryTest {

    private fun modeSearch(transport: DiscoveryTransport) = ModeSearch(
        transport = transport,
        accessToken = "eg1~test-token",
        accountId = "account"
    )

    @Test
    fun a_404_lookup_counts_towards_the_limit() {
        val transport = A23Transport { request ->
            when {
                request.url.contains("/island-search/") ->
                    DiscoveryResponse(
                        200,
                        """{"results":[{"linkCode":"first","globalCCU":10},{"linkCode":"second","globalCCU":20}]}"""
                    )
                request.url.contains("/links/api/fn/mnemonic/first") ->
                    DiscoveryResponse(404, """{"message":"not found"}""")
                request.url.contains("/links/api/fn/mnemonic/second") ->
                    DiscoveryResponse(200, """{"linkType":"BR:Playlist","mnemonic":"second"}""")
                else -> DiscoveryResponse(404, "{}")
            }
        }
        val results = modeSearch(transport).search("fortnite", limit = 1)

        assertTrue(results.isEmpty())
        assertEquals(2, transport.requests.size)
        assertTrue(transport.requests[1].url.endsWith("/mnemonic/first"))
        assertTrue(transport.requests.none { it.url.endsWith("/mnemonic/second") })
    }

    @Test
    fun missing_or_non_string_link_type_is_malformed_with_a_note() {
        val bodies = listOf(
            """{"mnemonic":"badcode"}""",
            """{"linkType":123,"mnemonic":"badcode"}""",
            """{"linkType":null,"mnemonic":"badcode"}"""
        )
        for (body in bodies) {
            val transport = A23Transport { request ->
                when {
                    request.url.endsWith("/related") ->
                        DiscoveryResponse(
                            200,
                            """{"links":{"experience_br":{"linkType":"valkyrie:application","metadata":{"ccu_source_links":["badcode"]}}}}"""
                        )
                    request.url.endsWith("/mnemonic/badcode") -> DiscoveryResponse(200, body)
                    else -> DiscoveryResponse(404, "{}")
                }
            }
            val read = BattleRoyaleLinks.read(transport, "eg1~test-token", listOf("experience_br"))

            assertTrue(read.playlists.isEmpty())
            assertNotNull(read.failure, "a bad playlist reply must be a failure")
            assertTrue(
                read.notes.any { it.contains("badcode") && it.contains("could not be read") },
                "a bad playlist reply must carry a failure note: ${read.notes}"
            )
        }
    }

    @Test
    fun an_unsupported_link_type_is_not_treated_as_malformed() {
        val transport = A23Transport { request ->
            when {
                request.url.endsWith("/related") ->
                    DiscoveryResponse(
                        200,
                        """{"links":{"experience_br":{"linkType":"valkyrie:application","metadata":{"ccu_source_links":["othercode"]}}}}"""
                    )
                request.url.endsWith("/mnemonic/othercode") ->
                    DiscoveryResponse(200, """{"linkType":"valkyrie:application","mnemonic":"othercode"}""")
                else -> DiscoveryResponse(404, "{}")
            }
        }
        val read = BattleRoyaleLinks.read(transport, "eg1~test-token", listOf("experience_br"))

        assertTrue(read.notes.none { it.contains("could not be read") })
    }
}
