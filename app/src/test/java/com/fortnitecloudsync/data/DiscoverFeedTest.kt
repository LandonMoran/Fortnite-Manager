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

private const val LAUNCHER_TOKEN_BODY =
    """{"access_token":"launcher-token","expires_in":14400,"token_type":"bearer",""" +
        """"client_id":"34a02cf8f4414e29b15921876da36f9a"}"""

private const val ASSETS_BODY = """{"elements":[
{"appName":"Fortnite","buildVersion":"++Fortnite+Release-43.00-CL-60000000-Windows"},
{"appName":"Fortnite","buildVersion":"++Fortnite+Release-44.00-CL-61384392-Windows"}]}"""

// A build list whose live branch is the one that is refused.
private const val ASSETS_43 =
    """{"elements":[{"appName":"Fortnite","buildVersion":"++Fortnite+Release-43.00-CL-60000000-Windows"}]}"""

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

/**
 * The saved branch, kept in a map. Two stores over the same map are one app that
 * stopped and started again.
 */
private class MemoryBranchStore(
    private val data: MutableMap<String, String?> = mutableMapOf()
) : BranchStore {
    override fun read(): String? = data["branch"]
    override fun write(branch: String?) {
        data["branch"] = branch
    }
}

private class FakeDiscovery(
    private val refusedBranches: Set<String> = emptySet(),
    private val surfaceBody: String = SURFACE_BODY,
    private val launcherStatus: Int = 200,
    private val assetsBody: String = ASSETS_BODY
) : DiscoveryTransport {

    val requests: MutableList<DiscoveryRequest> = Collections.synchronizedList(mutableListOf())

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return when {
            request.url == LauncherClient.TOKEN_URL ->
                if (launcherStatus == 200) {
                    DiscoveryResponse(200, LAUNCHER_TOKEN_BODY)
                } else {
                    DiscoveryResponse(launcherStatus, "{}")
                }

            request.url == LauncherClient.ASSETS_URL -> DiscoveryResponse(200, assetsBody)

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

    private fun feed(
        transport: DiscoveryTransport,
        store: BranchStore = MemoryBranchStore(),
        token: String? = TOKEN
    ) = DiscoverFeed(
        tokenProvider = { token },
        accountId = { ACCOUNT },
        transport = transport,
        store = store
    )

    private fun tokenCalls(transport: FakeDiscovery) =
        transport.requests.filter { it.url.contains("/discovery/accessToken/") }

    private fun launcherCalls(transport: FakeDiscovery) =
        transport.requests.filter {
            it.url == LauncherClient.TOKEN_URL || it.url == LauncherClient.ASSETS_URL
        }

    @Test
    fun a_saved_branch_is_used_with_no_launcher_call() {
        val transport = FakeDiscovery()
        val store = MemoryBranchStore(mutableMapOf("branch" to DiscoverFeed.BRANCH_44))
        val feed = feed(transport, store)

        feed.load()

        assertTrue("the launcher is never asked", launcherCalls(transport).isEmpty())
        assertEquals(DiscoverFeed.BRANCH_44, feed.branchUsed)
        assertEquals(BranchSource.SAVED, feed.branchSource)
        assertEquals(1, tokenCalls(transport).size)
        assertTrue(tokenCalls(transport)[0].url.endsWith(encode(DiscoverFeed.BRANCH_44)))
    }

    @Test
    fun a_refused_saved_branch_asks_the_launcher_once_and_keeps_the_new_branch() {
        val transport = FakeDiscovery(refusedBranches = setOf(DiscoverFeed.BRANCH_37))
        val store = MemoryBranchStore(mutableMapOf("branch" to DiscoverFeed.BRANCH_37))
        val feed = feed(transport, store)

        feed.load()

        assertEquals("one launcher token and one build list", 2, launcherCalls(transport).size)
        assertEquals(DiscoverFeed.BRANCH_44, feed.branchUsed)
        assertEquals(BranchSource.LIVE, feed.branchSource)
        assertEquals("the new branch is saved", DiscoverFeed.BRANCH_44, store.read())
    }

    @Test
    fun the_new_branch_is_used_on_the_next_read_with_no_launcher_call() {
        val shared = mutableMapOf<String, String?>()
        val first = FakeDiscovery(refusedBranches = setOf(DiscoverFeed.BRANCH_37))
        feed(first, MemoryBranchStore(shared)).load()

        val second = FakeDiscovery()
        val feed = feed(second, MemoryBranchStore(shared))
        feed.load()

        assertTrue("the second read asks the launcher nothing", launcherCalls(second).isEmpty())
        assertEquals(BranchSource.SAVED, feed.branchSource)
        assertEquals(DiscoverFeed.BRANCH_44, feed.branchUsed)
    }

    @Test
    fun both_failing_falls_to_the_list_with_no_error() {
        val transport = FakeDiscovery(
            refusedBranches = setOf(DiscoverFeed.BRANCH_37),
            launcherStatus = 403
        )
        val store = MemoryBranchStore(mutableMapOf("branch" to DiscoverFeed.BRANCH_37))
        val feed = feed(transport, store)

        val panels = feed.load()

        assertTrue("the list still loads", panels.isNotEmpty())
        assertEquals(BranchSource.FALLBACK, feed.branchSource)
        assertEquals(DiscoverFeed.BRANCH_44, feed.branchUsed)
        assertEquals("one launcher token try, and no build list", 1, launcherCalls(transport).size)
        assertEquals(DiscoverFeed.BRANCH_44, store.read())
    }

    @Test
    fun a_live_branch_that_also_fails_falls_to_the_list_without_looping() {
        val transport = FakeDiscovery(
            refusedBranches = setOf(DiscoverFeed.BRANCH_37, DiscoverFeed.BRANCH_43),
            assetsBody = ASSETS_43
        )
        val store = MemoryBranchStore(mutableMapOf("branch" to DiscoverFeed.BRANCH_37))
        val feed = feed(transport, store)

        feed.load()

        assertEquals("the launcher is asked once", 2, launcherCalls(transport).size)
        val branches = tokenCalls(transport).map { it.url.substringAfterLast("/") }
        assertEquals(
            listOf(
                encode(DiscoverFeed.BRANCH_37),
                encode(DiscoverFeed.BRANCH_43),
                encode(DiscoverFeed.BRANCH_44)
            ),
            branches
        )
        assertEquals(BranchSource.FALLBACK, feed.branchSource)
    }

    @Test
    fun the_saved_branch_survives_a_restart() {
        val shared = mutableMapOf<String, String?>()
        val first = FakeDiscovery()
        feed(first, MemoryBranchStore(shared)).load()
        assertEquals(DiscoverFeed.BRANCH_44, shared["branch"])

        // A new store over the same storage is the app started again.
        val second = FakeDiscovery()
        val feed = feed(second, MemoryBranchStore(shared))
        feed.load()

        assertTrue(launcherCalls(second).isEmpty())
        assertEquals(DiscoverFeed.BRANCH_44, feed.branchUsed)
        assertEquals(BranchSource.SAVED, feed.branchSource)
    }

    @Test
    fun a_first_start_with_nothing_saved_asks_the_launcher_once() {
        val transport = FakeDiscovery()
        val feed = feed(transport)

        feed.load()

        assertEquals(2, launcherCalls(transport).size)
        assertEquals(BranchSource.LIVE, feed.branchSource)
    }

    @Test
    fun the_token_call_keeps_the_exact_request_shape() {
        val transport = FakeDiscovery()
        feed(
            transport,
            MemoryBranchStore(mutableMapOf("branch" to DiscoverFeed.BRANCH_44))
        ).load()

        val first = tokenCalls(transport).first()
        assertEquals("GET", first.method)
        assertEquals(
            "https://fngw-mcp-gc-livefn.ol.epicgames.com/fortnite/api/discovery/accessToken/" +
                "%2B%2BFortnite%2BRelease-44.00",
            first.url
        )
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), first.headers)
        assertEquals("", first.body)
    }

    @Test
    fun the_browse_surface_keeps_the_exact_request_shape() {
        val transport = FakeDiscovery()
        feed(
            transport,
            MemoryBranchStore(mutableMapOf("branch" to DiscoverFeed.BRANCH_44))
        ).load()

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
        val feed = feed(transport)

        val result = runCatching { feed.load() }
        assertTrue("an empty list is a failed read", result.isFailure)
        assertEquals(BranchSource.NONE, feed.branchSource)
        assertEquals(
            "the live branch and the three that are left",
            4,
            tokenCalls(transport).size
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
