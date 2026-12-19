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

private const val TOKEN = "eg1~test-token"

private fun link(mnemonic: String, title: String, tag: String, type: String = "BR:Playlist") =
    """{"linkType":"$type","mnemonic":"$mnemonic","metadata":""" +
        """{"title":"$title","product_tag":"$tag","parent_experience":"experience_br"},""" +
        """"linkState":"ACTIVE"}"""

private fun relatedBody(vararg links: String) = """{"links":[${links.joinToString(",")}]}"""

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

private val BR_RELATED_WITHOUT_RETIRED = relatedBody(
    link("playlist_defaultsolo", "Solo", "Product.BR.Solo"),
    link("playlist_defaultduo", "Duos", "Product.BR.Duo"),
    link("playlist_defaulttrios", "Trios", "Product.BR.Trio"),
    link("playlist_defaultsquad", "Squads", "Product.BR.Squad"),
    link("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo"),
    link("playlist_nobuildbr_duo", "Duos", "Product.BR.NoBuild.Duo"),
    link("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad")
)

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
        ).joinToString(",") { (key, value) -> "\"$key\":\"$value\"" } + "}}]}}"

private class FakeLinks(
    private val relatedStatus: Int = 200,
    private val relatedBody: String = BR_RELATED,
    private val reloadBody: String = RELOAD_PARENT
) : DiscoveryTransport {
    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return when {
            request.url.contains("/mnemonic/experience_br/related") ->
                DiscoveryResponse(relatedStatus, relatedBody)
            request.url.endsWith("/mnemonic/experience_reload") ->
                DiscoveryResponse(200, reloadBody)
            request.url.contains("/mnemonic/") && request.url.endsWith("/related") ->
                DiscoveryResponse(200, """{"links":[]}""")
            BR_RESOLVED[request.url.substringAfterLast("/")] != null ->
                DiscoveryResponse(200, BR_RESOLVED.getValue(request.url.substringAfterLast("/")))
            else -> DiscoveryResponse(404, "{}")
        }
    }
}

private class RefuseOnceLinks : DiscoveryTransport {
    val requests = mutableListOf<DiscoveryRequest>()
    private var refused = false
    private val delegate = FakeLinks()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        if (request.url.contains("/related") && !refused) {
            refused = true
            return DiscoveryResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")
        }
        return delegate.send(request)
    }
}

private class AlwaysRefusedLinks : DiscoveryTransport {
    val requests = mutableListOf<DiscoveryRequest>()
    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return DiscoveryResponse(401, """{"errorCode":"errors.com.epicgames.unauthorized"}""")
    }
}

/** The live mode list comes from the links API only, with no Discover panel read. */
class ModeFeedTest {

    @Before
    fun forget() {
        BattleRoyaleModes.reset()
        ModeNames.reset()
    }

    private fun feed(
        transport: DiscoveryTransport,
        token: String? = TOKEN,
        renew: () -> Boolean = { true }
    ) = ModeFeed(tokenProvider = { token }, transport = transport, renewSignIn = renew)

    @Test
    fun the_links_answer_gives_battle_royale_in_his_order() {
        feed(FakeLinks()).load()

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
            "Reload follows Battle Royale, and only the live map is in the list",
            12,
            pairs.drop(8).size
        )
        assertTrue(
            "every Reload row sends the stable mode code, not the map's own code",
            pairs.drop(8).all { it.code.contains("sunflower") }
        )
        assertTrue(
            "every Reload row still names the live map",
            pairs.drop(8).all { it.title.startsWith("Reload, Squid Grounds") }
        )
        assertFalse(pairs.drop(8).any { it.code.contains("squidgrounds") })
        assertEquals(
            "the mnemonic is what a tap sends",
            "playlist_nobuildbr_duo",
            BattleRoyale.pair(BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO)?.code
        )
    }

    @Test
    fun a_playlist_epic_no_longer_returns_is_not_shown() {
        feed(FakeLinks()).load()
        assertTrue(BattleRoyale.pairs.any { it.code == "playlist_retired" })

        feed(FakeLinks(relatedBody = BR_RELATED_WITHOUT_RETIRED)).load()

        assertFalse(BattleRoyale.pairs.any { it.code == "playlist_retired" })
        assertEquals(19, BattleRoyale.pairs.size)
    }

    @Test
    fun the_mode_list_reads_only_the_links_api_and_no_discover_panel() {
        val transport = FakeLinks()
        feed(transport).load()

        assertTrue(transport.requests.isNotEmpty())
        for (request in transport.requests) {
            val url = request.url
            assertTrue("not a links call: $url", url.startsWith("https://links-public-service-live.ol.epicgames.com"))
            assertFalse("a discovery call was made: $url", url.contains("/discovery/"))
            assertFalse("a search call was made: $url", url.contains("/island-search/"))
        }
        assertEquals(
            "Battle Royale and Blitz Royale are read through /related, Reload from its parent",
            2,
            transport.requests.count { it.url.endsWith("/related") }
        )
        assertTrue(transport.requests.any { it.url.endsWith("/mnemonic/experience_reload") })
    }

    @Test
    fun a_links_call_with_no_playlist_says_the_call_and_the_status() {
        val transport = FakeLinks(
            relatedBody = """{"links":[]}""",
            reloadBody = """{"metadata":{"rotation":[]}}"""
        )

        val result = runCatching { feed(transport).load() }

        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("the call is named: $message", message.contains("links call"))
        assertTrue("the status is named: $message", message.contains("200"))
        assertTrue("the experience is named: $message", message.contains("experience_br"))
    }

    @Test
    fun a_refused_token_is_renewed_once_and_the_read_runs_again() {
        val transport = RefuseOnceLinks()
        var renewals = 0

        val pairs = feed(transport, renew = { renewals++; true }).load()

        assertEquals("one renewal", 1, renewals)
        assertTrue("the list arrived after the repair", pairs.isNotEmpty())
    }

    @Test
    fun a_second_refusal_is_one_sentence_not_an_empty_list() {
        val transport = AlwaysRefusedLinks()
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
        val transport = FakeLinks()
        try {
            feed(transport, token = null).load()
            fail("expected the load to fail")
        } catch (_: IllegalStateException) {
            assertTrue(transport.requests.isEmpty())
        }
    }
}
