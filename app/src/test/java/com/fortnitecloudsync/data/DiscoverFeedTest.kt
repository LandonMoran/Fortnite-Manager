package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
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

// The build list the launcher answers with today. The app keeps the whole build
// version: the `-CL-` number is part of the stream the surface needs.
private const val LIVE_BUILD = "++Fortnite+Release-44.00-CL-61384392-Windows"
private const val LIVE_STREAM = "++Fortnite+Release-44.00-CL-61384392"
private const val OLD_BUILD = "++Fortnite+Release-43.00-CL-60000000-Windows"
private const val OLD_STREAM = "++Fortnite+Release-43.00-CL-60000000"

private const val ASSETS_BODY = """{"elements":[
{"appName":"Fortnite","buildVersion":"$OLD_BUILD"},
{"appName":"Fortnite","buildVersion":"$LIVE_BUILD"}]}"""

private const val ASSETS_43 =
    """{"elements":[{"appName":"Fortnite","buildVersion":"$OLD_BUILD"}]}"""

private fun encode(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

// One playlist link, in the shape the live links call sends.
private fun link(mnemonic: String, title: String, tag: String, type: String = "BR:Playlist") =
    """{"linkType":"$type","mnemonic":"$mnemonic","metadata":""" +
        """{"title":"$title","product_tag":"$tag","parent_experience":"experience_br"},""" +
        """"linkState":"ACTIVE"}"""

private fun relatedBody(vararg links: String) = """{"links":[${links.joinToString(",")}]}"""

// The whole Battle Royale family, plus one playlist Epic stops sending.
private val BR_RELATED = relatedBody(
    link("playlist_defaultsolo", "Solo", "Product.BR.Solo"),
    link("playlist_defaultduo", "Duos", "Product.BR.Duo"),
    link("playlist_defaulttrios", "Trios", "Product.BR.Trio"),
    link("playlist_defaultsquad", "Squads", "Product.BR.Squad"),
    link("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
    link("playlist_nobuildbr_duo", "Duos", "Product.BR.NoBuild.Duo"),
    link("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad"),
    link("playlist_retired", "Retired", "Product.BR.Squad")
)

// The next read: the retired playlist is no longer in the family.
private val BR_RELATED_WITHOUT_RETIRED = relatedBody(
    link("playlist_defaultsolo", "Solo", "Product.BR.Solo"),
    link("playlist_defaultduo", "Duos", "Product.BR.Duo"),
    link("playlist_defaulttrios", "Trios", "Product.BR.Trio"),
    link("playlist_defaultsquad", "Squads", "Product.BR.Squad"),
    link("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
    link("playlist_nobuildbr_duo", "Duos", "Product.BR.NoBuild.Duo"),
    link("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad")
)

// Each playlist read on its own, in the shape the live links call sends: one
// BR:Playlist object with metadata.title and metadata.product_tag. The /related
// reply itself holds no BR:Playlist object any more (proved live 2026-12-15).
private val BR_RESOLVED: Map<String, String> = listOf(
    link("playlist_defaultsolo", "Solo", "Product.BR.Build.Solo"),
    link("playlist_defaultduo", "Duo", "Product.BR.Build.Duo"),
    link("playlist_defaulttrios", "Trios", "Product.BR.Trio"),
    link("playlist_defaultsquad", "Squad", "Product.BR.Build.Squad"),
    link("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
    link("playlist_nobuildbr_duo", "Duo", "Product.BR.NoBuild.Duo"),
    link("playlist_nobuildbr_squad", "Squad", "Product.BR.NoBuild.Squad"),
    link("playlist_retired", "Retired", "Product.BR.Squad")
).associateBy { it.substringAfter("\"mnemonic\":\"").substringBefore("\"") }

// Reload's rotation, in the shape proved live: one map, its length and its codes.
// One entry keeps the live map the same at any hour, so the test is stable.
private val RELOAD_PARENT =
    """{"linkType":"valkyrie:application","mnemonic":"experience_reload",""" +
        """"metadata":{"title":"Reload","rotation":[{"subtitle":"Squid Grounds","duration":1200,""" +
        """"sub_link_codes":{""" +
        listOf(
            "playlist_sunflowersolo" to "playlist_squidgroundssolo",
            "playlist_sunflowerduo" to "playlist_squidgroundsduo",
            "playlist_sunflowersquads" to "playlist_squidgroundssquads",
            "playlist_sunflowernobuildsolo" to "playlist_squidgroundsnobuildsolo",
            "playlist_sunflowernobuildduo" to "playlist_squidgroundsnobuildduo",
            "playlist_sunflowernobuildsquads" to "playlist_squidgroundsnobuildsquads",
            "playlist_habanero_sunflower_solo" to "playlist_habanero_squidgrounds_solo",
            "playlist_habanero_sunflower_duos" to "playlist_habanero_squidgrounds_duos",
            "playlist_habanero_sunflower_squads" to "playlist_habanero_squidgrounds_squads",
            "playlist_habanero_nobuild_sunflower_solo" to "playlist_habanero_nobuild_squidgrounds_solo",
            "playlist_habanero_nobuild_sunflower_duos" to "playlist_habanero_nobuild_squidgrounds_duos",
            "playlist_habanero_nobuild_sunflower_squads" to "playlist_habanero_nobuild_squidgrounds_squads"
        ).joinToString(",") { (key, value) -> "\"$key\":\"$value\"" } +
        "}}]}}"

// The one-panel answer the surface sent while the stream had no `-CL-` number:
// 200, one panel named "Live - Battle Royale", and no result at all.
private const val ONE_EMPTY_PANEL = """{"panels":[
{"panelName":"Live - Battle Royale","panelDisplayName":"Live - Battle Royale",""" +
    """"firstPage":{"results":[]}}]}"""

// The shape the Browse surface answers with, cut to the fields the app reads.
private const val SURFACE_BODY = """{"panels":[
{"panelName":"Featured","panelDisplayName":"Featured","firstPage":{"results":[
{"linkCode":"7865-8305-9184","globalCCU":11116},
{"linkCode":"reference_surface_category_br","globalCCU":-1},
{"linkCode":"playlist_nobuildbr_squad","globalCCU":900}]}},
{"panelName":"1v1","panelDisplayName":"1v1","firstPage":{"results":[
{"linkCode":"reference_panel_1v1","globalCCU":-1},
{"linkCode":"playlist_forbiddenfruitnobuildbrsolo","globalCCU":12400}]}}]}"""

/** The kept version, in a map. Two stores over the same map are one app restarted. */
private class MemoryVersionStore(
    private val data: MutableMap<String, String?> = mutableMapOf()
) : VersionStore {
    override fun read(): String? = data["version"]
    override fun write(version: String?) {
        data["version"] = version
    }
}

private class FakeDiscovery(
    private val refusedStreams: Set<String> = emptySet(),
    private val emptyStreams: Set<String> = emptySet(),
    private val launcherStatus: Int = 200,
    private val assetsBody: String = ASSETS_BODY,
    private val relatedBody: String = BR_RELATED,
    private val relatedStatus: Int = 200,
    private val reloadBody: String = RELOAD_PARENT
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

            request.url.contains("/mnemonic/experience_br/related") ->
                DiscoveryResponse(relatedStatus, relatedBody)

            // Reload's map is picked by Epic, so its parent link carries the rotation.
            request.url.endsWith("/mnemonic/experience_reload") ->
                DiscoveryResponse(200, reloadBody)

            // Every other experience is read too, and answers with no playlist.
            request.url.contains("/mnemonic/") && request.url.endsWith("/related") ->
                DiscoveryResponse(200, """{"links":[]}""")

            !request.url.endsWith("/related") && BR_RESOLVED[request.url.substringAfterLast("/")] != null ->
                DiscoveryResponse(200, BR_RESOLVED.getValue(request.url.substringAfterLast("/")))

            request.url.contains("/discovery/accessToken/") -> {
                val refused = refusedStreams.any { stream ->
                    request.url.endsWith(encode(stream))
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
                val empty = emptyStreams.any { stream -> request.url.endsWith(encode(stream)) }
                if (empty) {
                    DiscoveryResponse(200, ONE_EMPTY_PANEL)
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

/** A discovery read whose sign-in is refused once, then answers like the live service. */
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

/** A discovery read whose sign-in is refused every time. */
private class AlwaysRefusedDiscovery : DiscoveryTransport {
    val requests: MutableList<DiscoveryRequest> = Collections.synchronizedList(mutableListOf())

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return when {
            request.url == LauncherClient.TOKEN_URL -> DiscoveryResponse(200, LAUNCHER_TOKEN_BODY)
            request.url == LauncherClient.ASSETS_URL -> DiscoveryResponse(200, ASSETS_BODY)
            request.url.contains("/mnemonic/") && request.url.endsWith("/related") ->
                DiscoveryResponse(200, BR_RELATED)

            request.url.endsWith("/mnemonic/experience_reload") ->
                DiscoveryResponse(200, RELOAD_PARENT)

            request.url.contains("/discovery/accessToken/") ->
                DiscoveryResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")

            BR_RESOLVED[request.url.substringAfterLast("/")] != null ->
                DiscoveryResponse(200, BR_RESOLVED.getValue(request.url.substringAfterLast("/")))

            else -> DiscoveryResponse(401, "{}")
        }
    }
}

/**
 * The version rule and the Battle Royale family.
 *
 * The version that worked last time is tried first, and only when it fails does
 * the app read the newest build version from the launcher and keep that one. The
 * stream keeps the `-CL-` number and loses only `-Windows`. The mode list itself
 * comes from the links call, in his order, and never from a list typed into the
 * app.
 */
class DiscoverFeedTest {

    @Before
    fun forgetTheVersion() {
        DiscoverVersion.reset()
        BattleRoyaleModes.reset()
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

    private fun surfaceCalls(transport: FakeDiscovery) =
        transport.requests.filter { it.url.contains("/discovery/surface/") }

    private fun relatedCalls(transport: FakeDiscovery) =
        transport.requests.filter { it.url.endsWith("/related") }

    @Test
    fun a_first_start_asks_the_launcher_and_keeps_the_whole_build_version() {
        val transport = FakeDiscovery()
        val store = MemoryVersionStore()
        val feed = feed(transport, store)

        feed.load()

        assertEquals("one launcher token and one build list", 2, launcherCalls(transport).size)
        assertEquals(LIVE_BUILD, feed.versionUsed)
        assertEquals(BranchSource.LIVE, feed.branchSource)
        assertEquals("the whole build version is stored", LIVE_BUILD, store.read())
        assertEquals(
            "the access token is asked for with the stream, `-CL-` and all",
            "https://fngw-mcp-gc-livefn.ol.epicgames.com/fortnite/api/discovery/accessToken/" +
                encode(LIVE_STREAM),
            tokenCalls(transport)[0].url
        )
        assertFalse(
            "no seed version is tried first",
            tokenCalls(transport)[0].url.contains(encode("37.30.1-Release"))
        )
    }

    @Test
    fun a_kept_build_version_is_used_with_no_launcher_call() {
        val transport = FakeDiscovery()
        val store = MemoryVersionStore(mutableMapOf("version" to LIVE_BUILD))
        val feed = feed(transport, store)

        feed.load()

        assertTrue("the launcher is never asked", launcherCalls(transport).isEmpty())
        assertEquals(LIVE_BUILD, feed.versionUsed)
        assertEquals(BranchSource.SAVED, feed.branchSource)
        assertTrue(tokenCalls(transport)[0].url.endsWith(encode(LIVE_STREAM)))
    }

    @Test
    fun a_refused_kept_version_asks_the_launcher_once_and_keeps_the_new_one() {
        val transport = FakeDiscovery(refusedStreams = setOf(OLD_STREAM))
        val store = MemoryVersionStore(mutableMapOf("version" to OLD_BUILD))
        val feed = feed(transport, store)

        feed.load()

        assertEquals("one launcher token and one build list", 2, launcherCalls(transport).size)
        assertEquals(LIVE_BUILD, feed.versionUsed)
        assertEquals(BranchSource.LIVE, feed.branchSource)
        assertEquals("the new build version replaced the old one", LIVE_BUILD, store.read())
    }

    @Test
    fun the_new_version_is_kept_and_used_next_time_with_no_launcher_call() {
        val shared = mutableMapOf<String, String?>("version" to OLD_BUILD)
        val first = FakeDiscovery(refusedStreams = setOf(OLD_STREAM))
        feed(first, MemoryVersionStore(shared)).load()
        assertEquals(LIVE_BUILD, shared["version"])

        val second = FakeDiscovery()
        val feed = feed(second, MemoryVersionStore(shared))
        feed.load()

        assertTrue("the second read asks the launcher nothing", launcherCalls(second).isEmpty())
        assertEquals(BranchSource.SAVED, feed.branchSource)
        assertEquals(LIVE_BUILD, feed.versionUsed)
    }

    @Test
    fun the_build_version_keeps_its_cl_in_the_stream_and_loses_only_windows() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val surface = surfaceCalls(transport).single()
        val token = tokenCalls(transport).single()

        assertEquals(
            "https://fn-service-discovery-live-public.ogs.live.on.epicgames.com" +
                "/api/v2/discovery/surface/CreativeDiscoverySurface_Browse" +
                "?appId=Fortnite&stream=" + encode(LIVE_STREAM),
            surface.url
        )
        assertTrue("the stream keeps the -CL- number", surface.url.contains("-CL-61384392"))
        assertFalse("the stream loses -Windows", surface.url.contains("-Windows"))
        assertTrue(token.url.contains("-CL-61384392"))
        assertFalse("the cut-at-CL stream is never sent", surface.url.contains(encode("++Fortnite+Release-44.00&")))
    }

    @Test
    fun the_links_answer_gives_battle_royale_in_his_order() {
        feed(FakeDiscovery()).load()

        val pairs = BattleRoyale.pairs

        assertEquals(
            listOf(
                "playlist_defaultsolo",
                "playlist_defaultduo",
                "playlist_defaulttrios",
                "playlist_defaultsquad",
                "playlist_retired",
                "playlist_nobuildbr_solo",
                "playlist_nobuildbr_duo",
                "playlist_nobuildbr_squad"
            ),
            pairs.take(8).map { it.code }
        )
        assertEquals(
            "Battle Royale first, then Zero Build",
            listOf(
                BattleRoyaleMode.BUILD, BattleRoyaleMode.BUILD,
                BattleRoyaleMode.BUILD, BattleRoyaleMode.BUILD,
                BattleRoyaleMode.BUILD, BattleRoyaleMode.ZERO_BUILD,
                BattleRoyaleMode.ZERO_BUILD, BattleRoyaleMode.ZERO_BUILD
            ),
            pairs.take(8).map { it.mode }
        )
        assertEquals(
            "Reload follows Battle Royale, and only the live map is in the list",
            12,
            pairs.drop(8).size
        )
        assertTrue(
            "every Reload row is the live map's own code",
            pairs.drop(8).all { it.code.contains("squidgrounds") }
        )
        assertEquals(
            listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD),
            pairs.filter { it.mode == BattleRoyaleMode.BUILD }.take(4).map { it.team }
        )
        assertEquals(
            "the name is the experience, the variant and the team size",
            "Battle Royale, Zero Build, Solo",
            BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO)?.title
        )
        assertEquals(
            "the mnemonic is what a tap sends",
            "playlist_nobuildbr_duo",
            BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO)?.code
        )
    }

    @Test
    fun a_playlist_epic_no_longer_returns_is_not_shown() {
        val first = FakeDiscovery()
        feed(first).load()
        assertTrue(
            "the first reply named it",
            BattleRoyale.pairs.any { it.code == "playlist_retired" }
        )

        val second = FakeDiscovery(relatedBody = BR_RELATED_WITHOUT_RETIRED)
        feed(second).load()

        assertFalse(
            "a playlist the live reply dropped is not shown",
            BattleRoyale.pairs.any { it.code == "playlist_retired" }
        )
        assertEquals(19, BattleRoyale.pairs.size)
    }

    @Test
    fun the_one_panel_empty_answer_is_reported_as_empty_not_as_a_list() {
        val transport = FakeDiscovery(emptyStreams = setOf(LIVE_STREAM))
        val feed = feed(transport, MemoryVersionStore(mutableMapOf("version" to LIVE_BUILD)))

        val result = runCatching { feed.load() }

        assertTrue("an empty surface is a failed read", result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertEquals(DiscoverList.EMPTY_SURFACE_SENTENCE, message)
        assertTrue("the call is named", message.contains("surface call"))
        assertTrue("the status is named", message.contains("200"))
        assertEquals(BranchSource.NONE, feed.branchSource)
    }

    @Test
    fun a_links_call_with_no_playlist_says_the_call_and_the_status() {
        val transport = FakeDiscovery(
            relatedBody = """{"links":[]}""",
            reloadBody = """{"metadata":{"rotation":[]}}"""
        )

        val result = runCatching { feed(transport).load() }

        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("the call is named: $message", message.contains("links call"))
        assertTrue("the status is named: $message", message.contains("200"))
        assertTrue("the experience is named: $message", message.contains("experience_br"))
        assertTrue("no version was asked for a call that takes none", tokenCalls(transport).isEmpty())
    }

    @Test
    fun every_experience_is_read_and_only_the_ones_that_answer_are_kept() {
        val transport = FakeDiscovery()
        val feed = feed(transport)

        feed.load()

        assertEquals(
            "Battle Royale and Blitz Royale are read through /related",
            2,
            relatedCalls(transport).size
        )
        assertTrue(
            "Reload is read from its parent link, for the rotation",
            transport.requests.any { it.url.endsWith("/mnemonic/experience_reload") }
        )
        assertEquals(
            "only the answering experience is in the list",
            20,
            BattleRoyale.pairs.size
        )
        assertTrue(
            "a call with no playlist is said in the log",
            feed.notes.isNotEmpty()
        )
    }

    @Test
    fun a_refused_version_and_no_launcher_is_a_failed_read_with_no_list() {
        val transport = FakeDiscovery(
            refusedStreams = setOf(LIVE_STREAM),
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
            refusedStreams = setOf(OLD_STREAM),
            assetsBody = ASSETS_43
        )
        val feed = feed(transport)

        runCatching { feed.load() }

        assertEquals("the launcher is asked once", 2, launcherCalls(transport).size)
        assertEquals(
            listOf(encode(OLD_STREAM)),
            tokenCalls(transport).map { it.url.substringAfterLast("/") }
        )
        assertEquals(BranchSource.NONE, feed.branchSource)
    }

    @Test
    fun the_browse_surface_request_keeps_the_exact_shape() {
        val transport = FakeDiscovery()
        feed(transport).load()

        val surface = surfaceCalls(transport).single()
        assertEquals("POST", surface.method)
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
    fun the_version_maps_to_the_build_stream_the_token_call_wants() {
        assertEquals(
            "++Fortnite+Release-37.30",
            DiscoverVersions.tokenBranchOf("37.30.1-Release")
        )
        assertEquals(
            LIVE_STREAM,
            DiscoverVersions.tokenBranchOf(LIVE_BUILD)
        )
        // The patch number is not part of the branch name of the old short form.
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

        val codes = transport.requests
            .filter { it.url.contains("/links/api/fn/mnemonic/") && !it.url.endsWith("/related") }
            .map { it.url.substringAfterLast("/") }
        for (pair in BattleRoyale.pairs.filter { !it.code.contains("squidgrounds") }) {
            assertTrue("${pair.code} is read from the links call", codes.contains(pair.code))
        }
        assertFalse(
            "a Reload map code is never read on its own",
            codes.any { it.contains("squidgrounds") }
        )
        assertTrue("the retired playlist is read too", codes.contains("playlist_retired"))
    }

    @Test
    fun an_empty_surface_is_a_failed_read_and_is_not_filled_in() {
        val transport = FakeDiscovery(
            emptyStreams = setOf(OLD_STREAM, LIVE_STREAM)
        )
        val feed = feed(
            transport,
            MemoryVersionStore(mutableMapOf("version" to OLD_BUILD))
        )

        val result = runCatching { feed.load() }

        assertTrue("an empty list is a failed read", result.isFailure)
        assertEquals(BranchSource.NONE, feed.branchSource)
        assertEquals("the kept version and the live one, and no more", 2, tokenCalls(transport).size)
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
