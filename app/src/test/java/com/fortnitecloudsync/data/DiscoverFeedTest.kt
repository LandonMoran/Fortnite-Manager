package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoveryRequest
import com.fortnitecloud.discovery.DiscoveryResponse
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.DiscoveryTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val TOKEN = "eg1~test-token"
private const val ACCOUNT = "0123456789abcdef0123456789abcdef"

// The shape Epic answers with, cut to the fields the app reads.
private const val SURFACE_BODY = """{"panels":[
{"panelName":"Playlist","panelDisplayName":"Playlists","firstPage":{"results":[
{"linkCode":"playlist_forbiddenfruitnobuildbrsolo","globalCCU":12400},
{"linkCode":"playlist_nobuildbr_squad","globalCCU":900}]}},
{"panelName":"New","panelDisplayName":"New this week","firstPage":{"results":[
{"linkCode":"playlist_forbiddenfruitnobuildbrsolo","globalCCU":12400}]}}]}"""

private class FakeDiscovery(private val surfaceBody: String) : DiscoveryTransport {
    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return when {
            request.url.contains("/discovery/accessToken/") ->
                DiscoveryResponse(200, """{"token":"discovery-token"}""")

            request.url.contains("/discovery/surface/") ->
                DiscoveryResponse(200, surfaceBody)

            request.url.contains("/links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo") ->
                DiscoveryResponse(
                    200,
                    """{"metadata":{"title":"Blitz Royale","matchmakingV2":{"maxTeamSize":1}}}"""
                )

            request.url.contains("/links/api/fn/mnemonic/playlist_nobuildbr_squad") ->
                DiscoveryResponse(
                    200,
                    """{"metadata":{"title":"Zero Build","matchmakingV2":{"maxTeamSize":4}}}"""
                )

            else -> DiscoveryResponse(404, "{}")
        }
    }
}

class DiscoverFeedTest {

    private fun feed(transport: DiscoveryTransport, token: String? = TOKEN) =
        DiscoverFeed(
            tokenProvider = { token },
            accountId = { ACCOUNT },
            transport = transport
        )

    @Test
    fun the_three_calls_keep_the_exact_request_shape() {
        val transport = FakeDiscovery(SURFACE_BODY)
        feed(transport).load()

        val first = transport.requests[0]
        assertEquals("GET", first.method)
        assertEquals(
            "https://fngw-mcp-gc-livefn.ol.epicgames.com/fortnite/api/discovery/accessToken/" +
                "%2B%2BFortnite%2BRelease-37.00",
            first.url
        )
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), first.headers)
        assertEquals("", first.body)

        val second = transport.requests[1]
        assertEquals("POST", second.method)
        assertEquals(
            "https://fn-service-discovery-live-public.ogs.live.on.epicgames.com" +
                "/api/v2/discovery/surface/CreativeDiscoverySurface_Frontend" +
                "?appId=Fortnite&stream=%2B%2BFortnite%2BRelease-37.00",
            second.url
        )
        assertEquals(
            listOf(
                "Authorization" to "bearer $TOKEN",
                "X-Epic-Access-Token" to "discovery-token",
                "Content-Type" to "application/json"
            ),
            second.headers
        )
        assertTrue(second.body.startsWith("""{"playerId":"$ACCOUNT","partyMemberIds":["$ACCOUNT"]"""))

        val third = transport.requests[2]
        assertEquals("GET", third.method)
        assertTrue(
            third.url.startsWith(
                "https://links-public-service-live.ol.epicgames.com/links/api/fn/mnemonic/"
            )
        )
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), third.headers)
    }

    @Test
    fun one_links_call_per_code_even_when_two_panels_show_it() {
        val transport = FakeDiscovery(SURFACE_BODY)
        feed(transport).load()

        val links = transport.requests.count { it.url.contains("/links/api/fn/mnemonic/") }
        assertEquals("two codes, two lookups", 2, links)
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun the_panels_come_out_in_order_with_names_and_counts() {
        val panels = feed(FakeDiscovery(SURFACE_BODY)).load()

        assertEquals(listOf("Playlists", "New this week"), panels.map { it.heading })
        assertEquals(
            listOf(
                "Blitz Royale, 12.4 thousand players playing now",
                "Zero Build, 900 players playing now"
            ),
            panels.first().rows.map { it.spoken }
        )
        assertEquals(
            listOf("Blitz Royale, 12.4 thousand players playing now"),
            panels.last().rows.map { it.spoken }
        )
    }

    @Test
    fun a_missing_links_record_falls_back_to_a_readable_name() {
        val body = """{"panels":[{"panelName":"Playlist","panelDisplayName":"Playlists",
            "firstPage":{"results":[{"linkCode":"playlist_unknown_island","globalCCU":42}]}}]}"""
        val row = feed(FakeDiscovery(body)).load().single().rows.single()

        assertEquals("Unknown Island", row.title)
        assertEquals("Unknown Island, 42 players playing now", row.spoken)
    }

    @Test
    fun an_empty_surface_returns_no_panels() {
        val transport = FakeDiscovery("""{"panels":[]}""")
        assertEquals(emptyList<DiscoverPanel>(), feed(transport).load())
        assertEquals("only the two setup calls", 2, transport.requests.size)
    }

    @Test
    fun no_sign_in_asks_epic_nothing() {
        val transport = FakeDiscovery(SURFACE_BODY)
        try {
            feed(transport, token = null).load()
            fail("expected the load to fail")
        } catch (_: IllegalStateException) {
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun the_branch_is_encoded_the_way_the_python_call_encodes_it() {
        assertEquals(
            "%2B%2BFortnite%2BRelease-37.00",
            ModeSearch.EXAMPLE_BRANCH
                .let { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        )
    }
}
