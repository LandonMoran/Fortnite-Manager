package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private const val TOKEN = "eg1~test-token"

// The parent reply, in the shape proved live on 2026-12-15: one parent object of
// linkType valkyrie:application and the live playlists in metadata.ccu_source_links.
private fun parent(experience: String, links: List<String>) =
    """{"parentLinks":[],"links":{"$experience":{"namespace":"fn","mnemonic":"$experience",""" +
        """"linkType":"valkyrie:application","metadata":{"title":"$experience","product_tag":"Product.X",""" +
        """"ccu_source_links":[${links.joinToString(",") { "\"$it\"" }}]}}}}"""

// One resolved playlist, in the shape the links call sends for a single mnemonic.
private fun br(mnemonic: String, title: String, tag: String, parent: String? = "experience_br") =
    """{"linkType":"BR:Playlist","mnemonic":"$mnemonic","metadata":{"title":"$title",""" +
        """"product_tag":"$tag","parent_experience":${if (parent == null) "null" else "\"$parent\""}},""" +
        """"linkState":"ACTIVE"}"""

private val BR_LINKS = listOf(
    "playlist_defaultsolo",
    "playlist_defaultduo",
    "playlist_trios",
    "playlist_defaultsquad",
    "playlist_nobuildbr_solo",
    "playlist_nobuildbr_duo",
    "playlist_nobuildbr_trio",
    "playlist_nobuildbr_squad",
    "playlist_habanerosolo",
    "playlist_habaneroduo",
    "playlist_habanerotrio",
    "playlist_habanerosquad",
    "playlist_nobuildbr_habanero_solo",
    "playlist_nobuildbr_habanero_duo",
    "playlist_nobuildbr_habanero_squad"
)

private val RELOAD_LINKS = listOf("timberstake", "piperboot", "ropesmile").flatMap { map ->
    listOf(
        "playlist_${map}solo" to "Product.BlastBerry.Build",
        "playlist_${map}duo" to "Product.BlastBerry.Build",
        "playlist_${map}squad" to "Product.BlastBerry.Build",
        "playlist_${map}nobuildsolo" to "Product.BlastBerry.NoBuild",
        "playlist_${map}nobuildduo" to "Product.BlastBerry.NoBuild",
        "playlist_${map}nobuildsquad" to "Product.BlastBerry.NoBuild",
        "playlist_habanero_${map}_solo" to "Product.BlastBerry.Habanero",
        "playlist_habanero_${map}_duos" to "Product.BlastBerry.Habanero",
        "playlist_habanero_${map}_squads" to "Product.BlastBerry.Habanero",
        "playlist_habanero_nobuild_${map}_solo" to "Product.BlastBerry.Habanero",
        "playlist_habanero_nobuild_${map}_duos" to "Product.BlastBerry.Habanero",
        "playlist_habanero_nobuild_${map}_squads" to "Product.BlastBerry.Habanero"
    )
}

private val BLITZ_LINKS = listOf(
    "playlist_forbiddenfruitoldnobuildbrsolo" to "Solo",
    "playlist_forbiddenfruitoldnobuildbrduo" to "Duo",
    "playlist_forbiddenfruitoldnobuildbrsquad" to "Squad",
    "playlist_forbiddenfruitoldnobuildbrstack" to "Six Stack"
)

private val PARENTS: Map<String, String> = mapOf(
    "experience_br" to parent("experience_br", BR_LINKS),
    "experience_reload" to parent("experience_reload", RELOAD_LINKS.map { it.first }),
    "experience_blitz" to parent("experience_blitz", BLITZ_LINKS.map { it.first })
)

private fun resolved(): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    out["playlist_defaultsolo"] = br("playlist_defaultsolo", "Solo", "Product.BR.Build.Solo")
    out["playlist_defaultduo"] = br("playlist_defaultduo", "Duo", "Product.BR.Build.Duo")
    out["playlist_trios"] = br("playlist_trios", "Trio", "Product.BR.Build.Trio")
    out["playlist_defaultsquad"] = br("playlist_defaultsquad", "Squad", "Product.BR.Build.Squad")
    out["playlist_nobuildbr_solo"] = br("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo")
    out["playlist_nobuildbr_duo"] = br("playlist_nobuildbr_duo", "Duo", "Product.BR.NoBuild.Duo")
    out["playlist_nobuildbr_trio"] = br("playlist_nobuildbr_trio", "Trio", "Product.BR.NoBuild.Trio")
    out["playlist_nobuildbr_squad"] = br("playlist_nobuildbr_squad", "Squad", "Product.BR.NoBuild.Squad")
    out["playlist_habanerosolo"] = br("playlist_habanerosolo", "Solo", "Product.BR.Habanero.Build.Solo")
    out["playlist_habaneroduo"] = br("playlist_habaneroduo", "Duo", "Product.BR.Habanero.Build.Duo")
    out["playlist_habanerotrio"] = br("playlist_habanerotrio", "Trio", "Product.BR.Habanero.Build")
    out["playlist_habanerosquad"] = br("playlist_habanerosquad", "Squad", "Product.BR.Habanero.Build.Squad")
    out["playlist_nobuildbr_habanero_solo"] =
        br("playlist_nobuildbr_habanero_solo", "Solo", "Product.BR.Habanero.NoBuild.Solo")
    out["playlist_nobuildbr_habanero_duo"] =
        br("playlist_nobuildbr_habanero_duo", "Duo", "Product.BR.Habanero.NoBuild.Duo")
    // No parent_experience on this one: it is placed by its mnemonic all the same.
    out["playlist_nobuildbr_habanero_squad"] =
        br("playlist_nobuildbr_habanero_squad", "Squad", "Product.BR.Habanero.NoBuild", parent = null)
    for ((mnemonic, tag) in RELOAD_LINKS) {
        val title = when {
            mnemonic.endsWith("squads") || mnemonic.endsWith("squad") -> "Squad"
            mnemonic.endsWith("duos") || mnemonic.endsWith("duo") -> "Duo"
            else -> "Solo"
        }
        out[mnemonic] = br(mnemonic, title, tag, parent = "experience_reload")
    }
    for ((mnemonic, title) in BLITZ_LINKS) {
        out[mnemonic] = br(mnemonic, title, "Product.ForbiddenFruit.NoBuild", parent = "experience_blitz")
    }
    return out
}

private class FixtureTransport(
    private val parents: Map<String, String> = PARENTS,
    private val resolved: Map<String, String> = resolved(),
    private val fail: Map<String, Int> = emptyMap()
) : DiscoveryTransport {

    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        val path = request.url.substringAfter("/links/api/fn/mnemonic/")
        if (path.endsWith("/related")) {
            val experience = path.removeSuffix("/related")
            fail[experience]?.let { return DiscoveryResponse(it, "{}") }
            // experience_blastberry, experience_nobuildbr and the rest answer 404 live.
            val body = parents[experience]
                ?: return DiscoveryResponse(404, """{"errorCode":"errors.com.epicgames.links.no_active_version"}""")
            return DiscoveryResponse(200, body)
        }
        fail[path]?.let { return DiscoveryResponse(it, "{}") }
        val body = resolved[path]
            ?: return DiscoveryResponse(404, """{"errorCode":"errors.com.epicgames.links.not_found"}""")
        return DiscoveryResponse(200, body)
    }
}

/**
 * The Battle Royale list, read from the links call that is live today.
 *
 * The `/related` reply holds one parent of `linkType` `valkyrie:application` and
 * no `BR:Playlist` object at all: the playlists are named in its
 * `metadata.ccu_source_links`, and each one is resolved on its own. The app holds
 * no playlist list, so a playlist Epic drops leaves the list.
 */
class BattleRoyaleLinksTest {

    private fun read(transport: FixtureTransport = FixtureTransport()): BrRead =
        BattleRoyaleLinks.read(transport, TOKEN)

    @Test
    fun a_related_reply_with_only_a_parent_and_ccu_source_links_gives_the_full_list() {
        // Proved live: experience_br has no BR:Playlist object in its /related reply.
        assertFalse(PARENTS.getValue("experience_br").contains("BR:Playlist"))
        assertEquals(BR_LINKS, BattleRoyaleLinks.sourceLinks(PARENTS.getValue("experience_br")))

        val read = read()

        assertEquals(listOf("experience_br", "experience_reload", "experience_blitz"), read.answered)
        assertEquals(55, read.playlists.size, "15 Battle Royale, 36 Reload and 4 Blitz Royale")
        assertEquals(BR_LINKS.toSet(), read.playlists.filter { it.experienceKey == "experience_br" }
            .map { it.mnemonic }.toSet())
        assertTrue(read.notes.isEmpty(), read.notes.toString())
    }

    @Test
    fun the_related_and_resolve_calls_are_one_get_each_with_the_token() {
        val transport = FixtureTransport()
        read(transport)

        val first = transport.requests.first()
        assertEquals("GET", first.method)
        assertEquals(
            "https://links-public-service-live.ol.epicgames.com/links/api/fn/mnemonic/experience_br/related",
            first.url
        )
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), first.headers)
        assertEquals("", first.body)
        val resolve = transport.requests.first { it.url.endsWith("/mnemonic/playlist_trios") }
        assertEquals("GET", resolve.method)
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), resolve.headers)
    }

    @Test
    fun playlist_trios_is_named_trio_and_playlist_defaulttrio_is_never_asked_for() {
        val transport = FixtureTransport()
        val read = read(transport)

        val trio = read.playlists.first { it.mnemonic == "playlist_trios" }
        assertEquals("Trio", trio.title)
        assertEquals("trio", trio.teamKey)
        assertEquals("Battle Royale, Trio", trio.spokenName)
        assertFalse(
            transport.requests.any { it.url.contains("playlist_defaulttrio") },
            "the 404 name playlist_defaulttrio is never asked for"
        )
    }

    @Test
    fun a_reload_playlist_whose_tag_has_no_team_size_is_placed_by_its_mnemonic() {
        val read = read()

        val solo = read.playlists.first { it.mnemonic == "playlist_timberstakesolo" }
        assertEquals("Solo", solo.title)
        assertEquals("Product.BlastBerry.Build", solo.productTag)
        assertEquals("solo", solo.teamKey)
        assertEquals("Timber Stake", solo.mapName)
        assertEquals("Reload, Timber Stake, Solo", solo.spokenName)

        val zeroBuild = read.playlists.first { it.mnemonic == "playlist_piperbootnobuildduo" }
        assertEquals("duo", zeroBuild.teamKey)
        assertEquals("Reload, Piper Boot, Zero Build, Duo", zeroBuild.spokenName)

        val ranked = read.playlists.first { it.mnemonic == "playlist_habanero_ropesmile_solo" }
        assertEquals("Reload, Rope Smile, Ranked, Solo", ranked.spokenName)

        val rankedZero = read.playlists.first { it.mnemonic == "playlist_habanero_nobuild_timberstake_squads" }
        assertEquals("Reload, Timber Stake, Ranked Zero Build, Squad", rankedZero.spokenName)

        assertFalse(read.playlists.any { it.spokenName == "Solo" }, "no row is a bare Solo")
    }

    @Test
    fun blitz_stack_is_named_six_stack() {
        val read = read()

        val stack = read.playlists.first { it.mnemonic == "playlist_forbiddenfruitoldnobuildbrstack" }
        assertEquals("Six Stack", stack.title)
        assertEquals("stack", stack.teamKey)
        assertEquals("Blitz Royale, Six Stack", stack.spokenName)
        assertEquals("solo", read.playlists.first { it.mnemonic == "playlist_forbiddenfruitoldnobuildbrsolo" }.teamKey)
    }

    @Test
    fun blastberry_and_nobuildbr_are_not_called_and_a_404_cannot_empty_the_list() {
        val transport = FixtureTransport()
        val read = read(transport)

        assertEquals(listOf("experience_br", "experience_reload", "experience_blitz"), BattleRoyaleLinks.EXPERIENCES)
        assertFalse(transport.requests.any { it.url.contains("experience_blastberry") })
        assertFalse(transport.requests.any { it.url.contains("experience_nobuildbr") })
        assertFalse(transport.requests.any { it.url.contains("experience_habanero") })
        assertEquals(55, read.playlists.size)
    }

    @Test
    fun a_mnemonic_that_answers_404_is_skipped_and_named_in_the_note() {
        val transport = FixtureTransport(fail = mapOf("playlist_habanerotrio" to 404))
        val read = read(transport)

        assertEquals(54, read.playlists.size)
        assertFalse(read.playlists.any { it.mnemonic == "playlist_habanerotrio" })
        val note = read.notes.single { it.contains("playlist_habanerotrio") }
        assertTrue(note.contains("404"), note)
        assertTrue(note.contains("links call"), note)
        assertTrue(note.endsWith("."), note)
        assertFalse(note.contains(TOKEN))
    }

    @Test
    fun no_two_playlists_read_the_same() {
        val names = read().playlists.map { it.spokenName }

        assertEquals(names.size, names.distinct().size, "two rows share one spoken line")
        assertTrue(names.all { it.isNotBlank() })
    }

    @Test
    fun the_whole_list_in_his_order() {
        assertEquals(
            """
Battle Royale, Solo
Battle Royale, Duo
Battle Royale, Trio
Battle Royale, Squad
Battle Royale, Zero Build, Solo
Battle Royale, Zero Build, Duo
Battle Royale, Zero Build, Trio
Battle Royale, Zero Build, Squad
Battle Royale, Ranked, Solo
Battle Royale, Ranked, Duo
Battle Royale, Ranked, Trio
Battle Royale, Ranked, Squad
Battle Royale, Ranked Zero Build, Solo
Battle Royale, Ranked Zero Build, Duo
Battle Royale, Ranked Zero Build, Squad
Reload, Timber Stake, Solo
Reload, Piper Boot, Solo
Reload, Rope Smile, Solo
Reload, Timber Stake, Duo
Reload, Piper Boot, Duo
Reload, Rope Smile, Duo
Reload, Timber Stake, Squad
Reload, Piper Boot, Squad
Reload, Rope Smile, Squad
Reload, Timber Stake, Zero Build, Solo
Reload, Piper Boot, Zero Build, Solo
Reload, Rope Smile, Zero Build, Solo
Reload, Timber Stake, Zero Build, Duo
Reload, Piper Boot, Zero Build, Duo
Reload, Rope Smile, Zero Build, Duo
Reload, Timber Stake, Zero Build, Squad
Reload, Piper Boot, Zero Build, Squad
Reload, Rope Smile, Zero Build, Squad
Reload, Timber Stake, Ranked, Solo
Reload, Piper Boot, Ranked, Solo
Reload, Rope Smile, Ranked, Solo
Reload, Timber Stake, Ranked, Duo
Reload, Piper Boot, Ranked, Duo
Reload, Rope Smile, Ranked, Duo
Reload, Timber Stake, Ranked, Squad
Reload, Piper Boot, Ranked, Squad
Reload, Rope Smile, Ranked, Squad
Reload, Timber Stake, Ranked Zero Build, Solo
Reload, Piper Boot, Ranked Zero Build, Solo
Reload, Rope Smile, Ranked Zero Build, Solo
Reload, Timber Stake, Ranked Zero Build, Duo
Reload, Piper Boot, Ranked Zero Build, Duo
Reload, Rope Smile, Ranked Zero Build, Duo
Reload, Timber Stake, Ranked Zero Build, Squad
Reload, Piper Boot, Ranked Zero Build, Squad
Reload, Rope Smile, Ranked Zero Build, Squad
Blitz Royale, Solo
Blitz Royale, Duo
Blitz Royale, Squad
Blitz Royale, Six Stack
""".trim().lines(),
            read().playlists.map { it.spokenName }
        )
    }

    @Test
    fun a_dropped_playlist_leaves_the_list() {
        val today = read().playlists.map { it.mnemonic }.toSet()
        val shorter = FixtureTransport(
            parents = PARENTS + ("experience_blitz" to parent("experience_blitz", listOf("playlist_forbiddenfruitoldnobuildbrsolo")))
        )
        val next = BattleRoyaleLinks.read(shorter, TOKEN).playlists.map { it.mnemonic }.toSet()

        assertTrue(today.contains("playlist_forbiddenfruitoldnobuildbrstack"))
        assertFalse(next.contains("playlist_forbiddenfruitoldnobuildbrstack"))
        assertTrue(next.contains("playlist_forbiddenfruitoldnobuildbrsolo"))
    }

    @Test
    fun an_empty_200_is_one_sentence_naming_the_call_and_the_status() {
        val transport = FixtureTransport(parents = PARENTS.mapValues { (_, body) ->
            body.replace(Regex("\"ccu_source_links\":\\[[^]]*\\]"), "\"ccu_source_links\":[]")
        })

        val read = BattleRoyaleLinks.read(transport, TOKEN)

        assertTrue(read.isEmpty, "an empty family is not a mode list")
        assertTrue(read.answered.isEmpty())
        val sentence = BattleRoyaleLinks.noPlaylistSentence(read)
        assertTrue(sentence.contains("links call"), sentence)
        assertTrue(sentence.contains("200"), sentence)
        assertTrue(sentence.contains("experience_br"), sentence)
        assertTrue(sentence.endsWith("."), sentence)
        assertFalse(sentence.contains(TOKEN))
    }

    @Test
    fun a_refused_sign_in_is_thrown_so_the_one_repair_can_run() {
        val transport = FixtureTransport(fail = mapOf("experience_br" to 401))

        val error = runCatching { BattleRoyaleLinks.read(transport, TOKEN) }.exceptionOrNull()

        assertTrue(error is DiscoveryHttpException, "a 401 is an HTTP answer, not a missing family")
        assertEquals(401, (error as DiscoveryHttpException).response.status)
    }

    @Test
    fun a_refused_playlist_read_is_thrown_too() {
        val transport = FixtureTransport(fail = mapOf("playlist_trios" to 401))

        val error = runCatching { BattleRoyaleLinks.read(transport, TOKEN) }.exceptionOrNull()

        assertTrue(error is DiscoveryHttpException)
        assertEquals(401, (error as DiscoveryHttpException).response.status)
    }
}
