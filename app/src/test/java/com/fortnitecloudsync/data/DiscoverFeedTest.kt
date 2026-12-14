package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.DiscoveryRequest
import com.fortnitecloud.discovery.DiscoveryResponse
import com.fortnitecloud.discovery.DiscoveryTransport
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

// A build list whose live version is the one that is refused.
// The build the launcher answers with today. The app keeps the branch part:
// the launcher sends `++Fortnite+Release-44.00-CL-61384392-Windows`.
private const val LIVE_VERSION = "++Fortnite+Release-44.00"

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
 * The kept version, in a map. Two stores over the same map are one app that
 * stopped and started again.
 */
private class MemoryVersionStore(
    private val data: MutableMap<String, String?> = mutableMapOf()
) : VersionStore {
    override fun read(): String? = data["version"]
    override fun write(version: String?) {
        data["version"] = version
    }
}

private class FakeDiscovery(
    private val refusedVersions: Set<String> = emptySet(),
    private val emptyVersions: Set<String> = emptySet(),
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
                val refused = refusedVersions.any { version ->
                    request.url.endsWith(encode(DiscoverVersions.tokenBranchOf(version)))
                }
                if (refused) {
                    DiscoveryResponse(
                        403,
                        """{"errorCode":"errors.com.epicgames.fortnite.operation_forbidden"}"""
                    )
                } else {
                    DiscoveryResponse(200, """{"token":"discovery-token"}""")
                }
            }

            request.url.contains("/discovery/surface/") -> {
                val empty = emptyVersions.any { version ->
                    request.url.endsWith(encode(version))
                }
                if (empty) {
                    DiscoveryResponse(200, """{"panels":[]}""")
                } else {
                    DiscoveryResponse(200, SURFACE_BODY)
                }
            }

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

/** A discovery read that refuses the token once, then answers like the live service. */
private class RefuseOnceDiscovery : DiscoveryTransport {
    val requests: MutableList<DiscoveryRequest> = Collections.synchronizedList(mutableListOf())
    private var refused = false

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        if (request.url.contains("/discovery/accessToken/") && !refused) {
            refused = true
            return DiscoveryResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")
        }
        return FakeDiscovery().send(request).let { response ->
            if (request.url.contains("/discovery/accessToken/")) {
                DiscoveryResponse(200, """{"token":"discovery-token"}""")
            } else {
                response
            }
        }
    }
}

/** A discovery read whose token is refused every time. */
private class AlwaysRefusedDiscovery : DiscoveryTransport {
    val requests: MutableList<DiscoveryRequest> = Collections.synchronizedList(mutableListOf())

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return when {
            // The launcher answers, so a version is tried and refused every time.
            request.url == LauncherClient.TOKEN_URL -> DiscoveryResponse(200, LAUNCHER_TOKEN_BODY)
            request.url == LauncherClient.ASSETS_URL -> DiscoveryResponse(200, ASSETS_BODY)
            request.url.contains("/discovery/accessToken/") ->
                DiscoveryResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")
            else -> DiscoveryResponse(401, "{}")
        }
    }
}

/**
 * The version rule he set: the version that worked last time is tried first, and
 * only when it fails does the app read the newest version from the Epic Games
 * Store launcher and keep that one. There is no list of modes inside the app to
 * fall back to.
 */
class DiscoverFeedTest {

    @Before
    fun forgetTheVersion() {
        DiscoverVersion.reset()
    }

    private fun feed(
        transport: DiscoveryTransport,
        store: VersionStore = MemoryVersionStore(),
        token: String? = TOKEN,
        renew: () -> Boolean = { true }
    ) = DiscoverFeed(
        tokenProvider = { token },
        accountId = { ACCOUNT },
        transport = transport,
        store = store,
        renewSignIn = renew
    )

    private fun tokenCalls(transport: FakeDiscovery) =
        transport.requests.filter { it.url.contains("/discovery/accessToken/") }

    private fun launcherCalls(transport: FakeDiscovery) =
        transport.requests.filter {
            it.url == LauncherClient.TOKEN_URL || it.url == LauncherClient.ASSETS_URL
        }

    @Test
    fun a_first_start_asks_the_launcher_and_keeps_what_it_returns() {
        val transport = FakeDiscovery()
        val store = MemoryVersionStore()
        val feed = feed(transport, store)

        feed.load()

        assertEquals("one launcher token and one build list", 2, launcherCalls(transport).size)
        assertEquals(LIVE_VERSION, feed.versionUsed)
        assertEquals(BranchSource.LIVE, feed.branchSource)
        assertEquals("the launcher's version is stored", LIVE_VERSION, store.read())
        assertEquals(1, tokenCalls(transport).size)
        assertEquals(
            "the access token is asked for with the build branch the launcher named",
            "https://fngw-mcp-gc-livefn.ol.epicgames.com/fortnite/api/discovery/accessToken/" +
                encode(LIVE_VERSION),
            tokenCalls(transport)[0].url
        )
        assertFalse(
            "no seed version is tried first",
            tokenCalls(transport)[0].url.contains(encode("37.30.1-Release"))
        )
    }

    @Test
    fun a_kept_version_is_used_with_no_launcher_call() {
        val transport = FakeDiscovery()
        val store = MemoryVersionStore(mutableMapOf("version" to "++Fortnite+Release-44.00"))
        val feed = feed(transport, store)

        feed.load()

        assertTrue("the launcher is never asked", launcherCalls(transport).isEmpty())
        assertEquals("++Fortnite+Release-44.00", feed.versionUsed)
        assertEquals(BranchSource.SAVED, feed.branchSource)
        assertTrue(
            tokenCalls(transport)[0].url.endsWith(encode("++Fortnite+Release-44.00"))
        )
    }

    @Test
    fun a_refused_kept_version_asks_the_launcher_once_and_keeps_the_new_one() {
        // What an old build kept: a branch Epic refuses now.
        val transport = FakeDiscovery(refusedVersions = setOf("++Fortnite+Release-43.00"))
        val store = MemoryVersionStore(mutableMapOf("version" to "++Fortnite+Release-43.00"))
        val feed = feed(transport, store)

        feed.load()

        assertEquals("one launcher token and one build list", 2, launcherCalls(transport).size)
        assertEquals("++Fortnite+Release-44.00", feed.versionUsed)
        assertEquals(BranchSource.LIVE, feed.branchSource)
        assertEquals(
            "the new version replaced the old one",
            "++Fortnite+Release-44.00",
            store.read()
        )
    }

    @Test
    fun the_new_version_is_kept_and_used_next_time_with_no_launcher_call() {
        val shared = mutableMapOf<String, String?>("version" to "++Fortnite+Release-43.00")
        val first = FakeDiscovery(refusedVersions = setOf("++Fortnite+Release-43.00"))
        feed(first, MemoryVersionStore(shared)).load()
        assertEquals("++Fortnite+Release-44.00", shared["version"])

        val second = FakeDiscovery()
        val feed = feed(second, MemoryVersionStore(shared))
        feed.load()

        assertTrue("the second read asks the launcher nothing", launcherCalls(second).isEmpty())
        assertEquals(BranchSource.SAVED, feed.branchSource)
        assertEquals("++Fortnite+Release-44.00", feed.versionUsed)
    }

    @Test
    fun a_refused_version_and_no_launcher_is_a_failed_read_with_no_list() {
        val transport = FakeDiscovery(
            refusedVersions = setOf(LIVE_VERSION),
            launcherStatus = 403
        )
        val feed = feed(transport)

        val result = runCatching { feed.load() }

        assertTrue("a read with no rows is a failure", result.isFailure)
        assertEquals(BranchSource.NONE, feed.branchSource)
        assertTrue("no list of the app's own was drawn", feed.versionUsed == null)
        assertEquals("one launcher token try, and no build list", 1, launcherCalls(transport).size)
    }

    @Test
    fun a_live_version_that_also_fails_does_not_loop() {
        val transport = FakeDiscovery(
            refusedVersions = setOf("++Fortnite+Release-43.00"),
            assetsBody = ASSETS_43
        )
        val feed = feed(transport)

        runCatching { feed.load() }

        assertEquals("the launcher is asked once", 2, launcherCalls(transport).size)
        assertEquals(
            listOf(encode("++Fortnite+Release-43.00")),
            tokenCalls(transport).map { it.url.substringAfterLast("/") }
        )
        assertEquals(BranchSource.NONE, feed.branchSource)
    }

    @Test
    fun the_browse_surface_request_keeps_the_exact_shape_and_sends_the_version() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val surface = transport.requests.first { it.url.contains("/discovery/surface/") }
        assertEquals("POST", surface.method)
        assertEquals(
            "https://fn-service-discovery-live-public.ogs.live.on.epicgames.com" +
                "/api/v2/discovery/surface/CreativeDiscoverySurface_Browse" +
                "?appId=Fortnite&stream=" + encode(LIVE_VERSION),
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
    fun the_version_maps_to_the_build_branch_the_token_call_wants() {
        assertEquals(
            "++Fortnite+Release-37.30",
            DiscoverVersions.tokenBranchOf("37.30.1-Release")
        )
        assertEquals(
            "++Fortnite+Release-44.00",
            DiscoverVersions.tokenBranchOf("++Fortnite+Release-44.00")
        )
        // The patch number is not part of the branch name.
        assertEquals(
            "++Fortnite+Release-37.30",
            DiscoverVersions.tokenBranchOf("37.30.7-Release")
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
    fun an_empty_surface_is_a_failed_read_and_is_not_filled_in() {
        val transport = FakeDiscovery(
            emptyVersions = setOf("++Fortnite+Release-43.00", "++Fortnite+Release-44.00")
        )
        val feed = feed(
            transport,
            MemoryVersionStore(mutableMapOf("version" to "++Fortnite+Release-43.00"))
        )

        val result = runCatching { feed.load() }

        assertTrue("an empty list is a failed read", result.isFailure)
        assertEquals(BranchSource.NONE, feed.branchSource)
        assertEquals("the kept version and the live one, and no more", 2, tokenCalls(transport).size)
    }

    @Test
    fun the_surface_stream_is_the_build_branch_not_the_version_string() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val surface = transport.requests.first { it.url.contains("/discovery/surface/") }
        assertTrue(
            "the stream is the branch Epic proved live",
            surface.url.endsWith("&stream=" + encode(DiscoverVersions.tokenBranchOf(LIVE_VERSION)))
        )
        assertFalse(surface.url.contains("&stream=" + encode("37.30.1-Release")))
    }

    @Test
    fun a_refused_token_is_renewed_once_and_the_read_runs_again() {
        val transport = RefuseOnceDiscovery()
        var renewals = 0

        val panels = feed(transport, renew = { renewals++; true }).load()

        assertEquals("one renewal", 1, renewals)
        assertTrue("the list arrived after the repair", panels.isNotEmpty())
        assertEquals(
            "the token was read twice: refused, then repaired",
            2,
            transport.requests.count { it.url.contains("/discovery/accessToken/") }
        )
    }

    @Test
    fun a_second_refusal_is_one_sentence_not_an_empty_list() {
        val transport = AlwaysRefusedDiscovery()
        var renewals = 0

        val result = runCatching { feed(transport, renew = { renewals++; true }).load() }

        assertEquals("one repair, then the sentence", 1, renewals)
        assertEquals(
            com.fortnitecloudsync.data.token.TokenRepair.REFUSED_AGAIN,
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun a_surface_with_nothing_to_start_says_epic_sent_none() {
        val transport = FakeDiscovery(emptyVersions = setOf(LIVE_VERSION))

        val result = runCatching { feed(transport).load() }

        assertEquals(DiscoverList.NO_ROWS_SENTENCE, result.exceptionOrNull()?.message)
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
}
