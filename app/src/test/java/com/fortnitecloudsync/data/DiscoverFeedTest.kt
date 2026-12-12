package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoveryRequest
import com.fortnitecloud.discovery.DiscoveryResponse
import com.fortnitecloud.discovery.DiscoveryTransport
import com.fortnitecloud.discovery.ModeSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Collections

private const val TOKEN = "eg1~test-token"
private const val ACCOUNT = "0123456789abcdef0123456789abcdef"

private fun encode(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

// The shape the Browse surface answers with, cut to the fields the app reads.
// It carries the three rows that are not modes: a category link, a negative
// count, and a code that appears twice.
private const val SURFACE_BODY = """{"panels":[
{"panelName":"Featured","panelDisplayName":"Featured","firstPage":{"results":[
{"linkCode":"7865-8305-9184","globalCCU":11116},
{"linkCode":"reference_surface_category_br","globalCCU":-1},
{"linkCode":"playlist_nobuildbr_squad","globalCCU":900}]}},
{"panelName":"1v1","panelDisplayName":"1v1","firstPage":{"results":[
{"linkCode":"reference_panel_1v1","globalCCU":-1},
{"linkCode":"playlist_forbiddenfruitnobuildbrsolo","globalCCU":12400}]}}]}"""

private class FakeDiscovery(
    private val refusedBranches: Set<String> = setOf(DiscoverFeed.BRANCH_37),
    private val surfaceBody: String = SURFACE_BODY
) : DiscoveryTransport {

    val requests: MutableList<DiscoveryRequest> = Collections.synchronizedList(mutableListOf())

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return when {
            request.url.contains("/discovery/accessToken/") -> {
                val refused = refusedBranches.any { request.url.endsWith(encode(it)) }
                if (refused) {
                    DiscoveryResponse(
                        403,
                        """{"errorCode":"errors.com.epicgames.fortnite.operation_forbidden"}"""
                    )
                } else {
                    DiscoveryResponse(200, """{"token":"discovery-token"}""")
                }
            }

            request.url.contains("/discovery/surface/") -> DiscoveryResponse(200, surfaceBody)

            request.url.contains("/links/api/fn/mnemonic/7865-8305-9184") ->
                DiscoveryResponse(
                    200,
                    """{"metadata":{"title":"Star Wars Droid Tycoon","matchmakingV2":{"maxTeamSize":1}}}"""
                )

            request.url.contains("/links/api/fn/mnemonic/playlist_nobuildbr_squad") ->
                DiscoveryResponse(
                    200,
                    """{"metadata":{"title":"Zero Build","matchmakingV2":{"maxTeamSize":4}}}"""
                )

            request.url.contains("/links/api/fn/mnemonic/playlist_forbiddenfruitnobuildbrsolo") ->
                DiscoveryResponse(
                    200,
                    """{"metadata":{"title":"Blitz Royale","matchmakingV2":{"maxTeamSize":1}}}"""
                )

            else -> DiscoveryResponse(404, "{}")
        }
    }
}

class DiscoverFeedTest {

    @Before
    fun forgetTheBranch() {
        DiscoverBranch.reset()
    }

    private fun feed(transport: DiscoveryTransport, token: String? = TOKEN) =
        DiscoverFeed(
            tokenProvider = { token },
            accountId = { ACCOUNT },
            transport = transport
        )

    @Test
    fun a_refused_branch_falls_to_the_next_one() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val tokenCalls = transport.requests.filter { it.url.contains("/discovery/accessToken/") }
        assertEquals("the known branch, then the next one", 2, tokenCalls.size)
        assertTrue(tokenCalls[0].url.endsWith(encode(DiscoverFeed.BRANCH_37)))
        assertTrue(tokenCalls[1].url.endsWith(encode(DiscoverFeed.BRANCH_44)))
    }

    @Test
    fun the_token_call_keeps_the_exact_request_shape() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val first = transport.requests.first { it.url.contains("/discovery/accessToken/") }
        assertEquals("GET", first.method)
        assertEquals(
            "https://fngw-mcp-gc-livefn.ol.epicgames.com/fortnite/api/discovery/accessToken/" +
                "%2B%2BFortnite%2BRelease-37.00",
            first.url
        )
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), first.headers)
        assertEquals("", first.body)
    }

    @Test
    fun the_browse_surface_keeps_the_exact_request_shape() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val surface = transport.requests.first { it.url.contains("/discovery/surface/") }
        assertEquals("POST", surface.method)
        assertEquals(
            "https://fn-service-discovery-live-public.ogs.live.on.epicgames.com" +
                "/api/v2/discovery/surface/CreativeDiscoverySurface_Browse" +
                "?appId=Fortnite&stream=%2B%2BFortnite%2BRelease-44.00",
            surface.url
        )
        assertEquals(
            listOf(
                "Authorization" to "bearer $TOKEN",
                "X-Epic-Access-Token" to "discovery-token",
                "Content-Type" to "application/json"
            ),
            surface.headers
        )
        assertTrue(
            surface.body.startsWith("""{"playerId":"$ACCOUNT","partyMemberIds":["$ACCOUNT"]""")
        )
    }

    @Test
    fun the_working_branch_is_remembered_for_the_session() {
        feed(FakeDiscovery()).load()

        val second = FakeDiscovery()
        feed(second).load()

        val tokenCalls = second.requests.filter { it.url.contains("/discovery/accessToken/") }
        assertEquals("only the branch that worked is asked", 1, tokenCalls.size)
        assertTrue(tokenCalls[0].url.endsWith(encode(DiscoverFeed.BRANCH_44)))
    }

    @Test
    fun the_branch_order_puts_the_remembered_one_first() {
        assertEquals(
            listOf(
                DiscoverFeed.BRANCH_43,
                DiscoverFeed.BRANCH_37,
                DiscoverFeed.BRANCH_44,
                DiscoverFeed.BRANCH_42
            ),
            DiscoverFeed.branchOrder(DiscoverFeed.BRANCH_43)
        )
        assertEquals(
            DiscoverFeed.BRANCHES,
            DiscoverFeed.branchOrder(null)
        )
    }

    @Test
    fun category_links_and_negative_counts_are_not_rows() {
        val panels = feed(FakeDiscovery()).load()
        val codes = panels.flatMap { it.rows }.map { it.code }

        assertFalse("no category link", codes.any { it.startsWith("reference_") })
        assertEquals(
            listOf(
                "7865-8305-9184",
                "playlist_nobuildbr_squad",
                "playlist_forbiddenfruitnobuildbrsolo"
            ),
            codes
        )
    }

    @Test
    fun the_panels_keep_epics_order_and_headings() {
        val panels = feed(FakeDiscovery()).load()

        assertEquals(listOf("Featured", "1v1"), panels.map { it.heading })
        assertEquals(2, panels.first().rows.size)
        assertEquals(1, panels.last().rows.size)
    }

    @Test
    fun the_name_comes_from_metadata_title() {
        val row = feed(FakeDiscovery()).load().first().rows.first()

        assertEquals("Star Wars Droid Tycoon", row.title)
        assertEquals(
            "Star Wars Droid Tycoon, 11.1 thousand players playing now",
            row.spoken
        )
    }

    @Test
    fun one_links_call_per_code() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val links = transport.requests.count { it.url.contains("/links/api/fn/mnemonic/") }
        assertEquals("three mode codes, three lookups", 3, links)
    }

    @Test
    fun an_empty_surface_tries_every_branch_and_then_gives_up() {
        val transport = FakeDiscovery(surfaceBody = """{"panels":[]}""")

        val result = runCatching { feed(transport).load() }
        assertTrue("an empty list is a failed read", result.isFailure)
        assertEquals(
            "the known branch and the three newer ones",
            4,
            transport.requests.count { it.url.contains("/discovery/accessToken/") }
        )
    }

    @Test
    fun no_sign_in_asks_epic_nothing() {
        val transport = FakeDiscovery()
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
            "%2B%2BFortnite%2BRelease-44.00",
            encode(DiscoverFeed.BRANCH_44)
        )
        assertEquals(
            "%2B%2BFortnite%2BRelease-44.00",
            ModeSearch.EXAMPLE_BRANCH
                .let { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                .replace("37.00", "44.00")
        )
    }
}
