package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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

private val BLITZ_LINKS = listOf(
    "playlist_forbiddenfruitoldnobuildbrsolo" to "Solo",
    "playlist_forbiddenfruitoldnobuildbrduo" to "Duo",
    "playlist_forbiddenfruitoldnobuildbrsquad" to "Squad",
    "playlist_forbiddenfruitoldnobuildbrstack" to "Six Stack"
)

// One map of Reload's rotation, in the shape proved live: subtitle, duration and
// the generic names mapped to that map's own codes.
private fun reloadEntry(
    map: String,
    slug: String,
    duration: Int = 1200,
    altSubtitle: String? = null
): String {
    val pairs = listOf(
        "playlist_sunflowersolo" to "playlist_${slug}solo",
        "playlist_sunflowerduo" to "playlist_${slug}duo",
        "playlist_sunflowersquads" to "playlist_${slug}squads",
        "playlist_sunflowernobuildsolo" to "playlist_${slug}nobuildsolo",
        "playlist_sunflowernobuildduo" to "playlist_${slug}nobuildduo",
        "playlist_sunflowernobuildsquads" to "playlist_${slug}nobuildsquads",
        "playlist_habanero_sunflower_solo" to "playlist_habanero_${slug}_solo",
        "playlist_habanero_sunflower_duos" to "playlist_habanero_${slug}_duos",
        "playlist_habanero_sunflower_squads" to "playlist_habanero_${slug}_squads",
        "playlist_habanero_nobuild_sunflower_solo" to "playlist_habanero_nobuild_${slug}_solo",
        "playlist_habanero_nobuild_sunflower_duos" to "playlist_habanero_nobuild_${slug}_duos",
        "playlist_habanero_nobuild_sunflower_squads" to "playlist_habanero_nobuild_${slug}_squads"
    )
    val alt = if (altSubtitle == null) "" else ",\"alt_subtitle\":\"$altSubtitle\""
    return """{"subtitle":"$map"$alt,"duration":$duration,"modes":["ranked","unranked"],""" +
        """"sub_link_codes":{${pairs.joinToString(",") { (key, value) -> "\"$key\":\"$value\"" }}}}"""
}

private val RELOAD_PARENT =
    """{"linkType":"valkyrie:application","mnemonic":"experience_reload",""" +
        """"metadata":{"title":"Reload","rotation":[""" +
        listOf(
            reloadEntry("Squid Grounds", "squidgrounds"),
            reloadEntry("Surf City Remix", "surfcityremix"),
            reloadEntry("Springfield", "springfield")
        ).joinToString(",") + "]}}"

// Proved live on 2026-12-18: one slot, subtitle Doomsday, alt_subtitle present,
// duration 0 (no timed rotation), and 12 canonical keys mapped to omegaentrust map codes.
private val DOOMSDAY_RELOAD_PARENT =
    """{"linkType":"valkyrie:application","mnemonic":"experience_reload",""" +
        """"metadata":{"title":"Reload","rotation":[""" +
        reloadEntry("Doomsday", "omegaentrust", duration = 0, altSubtitle = "Doomsday") + "]}}"

private val PARENTS: Map<String, String> = mapOf(
    "experience_br" to parent("experience_br", BR_LINKS),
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
    for ((mnemonic, title) in BLITZ_LINKS) {
        out[mnemonic] = br(mnemonic, title, "Product.ForbiddenFruit.NoBuild", parent = "experience_blitz")
    }
    return out
}

private class FixtureTransport(
    private val parents: Map<String, String> = PARENTS,
    private val resolved: Map<String, String> = resolved(),
    private val reloadBody: String = RELOAD_PARENT,
    private val fail: Map<String, Int> = emptyMap()
) : DiscoveryTransport {

    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        val path = request.url.substringAfter("/links/api/fn/mnemonic/")
        if (path == "experience_reload") {
            fail[path]?.let { return DiscoveryResponse(it, "{}") }
            return DiscoveryResponse(200, reloadBody)
        }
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
 *
 * Reload is the one exception. The player cannot pick its map, so its rows come
 * from the live entry of its parent link's `metadata.rotation`, and its 36 map
 * codes are never read.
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
        assertEquals(19, read.playlists.size, "15 Battle Royale and 4 Blitz Royale")
        assertEquals(BR_LINKS.toSet(), read.playlists.filter { it.experienceKey == "experience_br" }
            .map { it.mnemonic }.toSet())
        assertEquals(3, read.reload!!.slots.size)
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
        val reload = transport.requests.first { it.url.endsWith("/mnemonic/experience_reload") }
        assertEquals("GET", reload.method)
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
    fun a_three_slot_rotation_gives_the_right_index_at_the_boundaries() {
        val rotation = ReloadRotation(BattleRoyaleLinks.rotation(RELOAD_PARENT))

        assertEquals(3600, rotation.totalSeconds)
        val cases = listOf(
            0L to 0, 1199L to 0, 1200L to 1, 2399L to 1, 2400L to 2, 3599L to 2, 3600L to 0
        )
        for ((seconds, index) in cases) {
            val live = rotation.liveAt(seconds)!!
            assertEquals(rotation.slots[index].map, live.slot.map, "at $seconds")
        }
    }

    @Test
    fun the_remaining_time_is_right() {
        val rotation = ReloadRotation(BattleRoyaleLinks.rotation(RELOAD_PARENT))

        assertEquals(1200, rotation.liveAt(0)!!.remainingSeconds)
        assertEquals(1, rotation.liveAt(1199)!!.remainingSeconds)
        assertEquals(1200, rotation.liveAt(1200)!!.remainingSeconds)
        assertEquals(1, rotation.liveAt(2399)!!.remainingSeconds)
        // 51:26 into the hour: the third slot, 8 minutes and 34 seconds left.
        val late = rotation.liveAt(3086)!!
        assertEquals("Springfield", late.slot.map)
        assertEquals(514, late.remainingSeconds)
        assertEquals("Squid Grounds", late.next!!.map)
        assertEquals(3600, late.nextStartUnix)
    }

    @Test
    fun a_reload_row_sends_the_stable_key_and_keeps_the_live_map_name() {
        val read = read()
        val live = read.reload!!.liveAt(0)!!

        assertEquals("Squid Grounds", live.slot.map)
        assertEquals(12, live.slot.codes.size)
        val solo = live.slot.codes.first { it.variant == BrPlaylist.BUILD && it.teamKey == "solo" }
        assertEquals("playlist_sunflowersolo", solo.mnemonic)
        assertEquals("Reload, Squid Grounds, Solo", solo.spokenName)
        val zeroBuild = live.slot.codes.first {
            it.variant == BrPlaylist.ZERO_BUILD && it.teamKey == "duo"
        }
        assertEquals("playlist_sunflowernobuildduo", zeroBuild.mnemonic)
        assertEquals("Reload, Squid Grounds, Zero Build, Duo", zeroBuild.spokenName)
        assertFalse(live.slot.codes.any { it.mnemonic.contains("squidgrounds") })
        assertFalse(live.slot.codes.any { it.spokenName == "Solo" }, "no row is a bare Solo")
    }

    @Test
    fun the_ranked_zero_build_squad_row_uses_the_stable_ranked_no_build_squad_key() {
        val read = read()
        val live = read.reload!!.liveAt(3086)!!

        assertEquals("Springfield", live.slot.map)
        val row = live.slot.codes.first {
            it.variant == BrPlaylist.RANKED_ZERO_BUILD && it.teamKey == "squad"
        }
        assertEquals("playlist_habanero_nobuild_sunflower_squads", row.mnemonic)
        assertEquals("Reload, Springfield, Ranked Zero Build, Squad", row.spokenName)
    }

    @Test
    fun reload_codes_are_never_read_one_by_one() {
        val transport = FixtureTransport()
        read(transport)

        assertFalse(transport.requests.any { it.url.contains("playlist_sunflower") })
        assertFalse(transport.requests.any { it.url.contains("playlist_squidgrounds") })
        assertFalse(transport.requests.any { it.url.contains("experience_reload/related") })
    }

    @Test
    fun the_live_doomsday_rotation_with_duration_zero_gives_its_map_and_rows() {
        val read = BattleRoyaleLinks.read(
            FixtureTransport(reloadBody = DOOMSDAY_RELOAD_PARENT),
            TOKEN
        )

        assertEquals(listOf("experience_br", "experience_reload", "experience_blitz"), read.answered)
        assertTrue(read.notes.isEmpty(), read.notes.toString())
        val rotation = read.reload!!
        assertEquals(1, rotation.slots.size)
        val slot = rotation.slots.single()
        assertEquals("Doomsday", slot.map)
        assertEquals(0, slot.durationSeconds)
        assertEquals(12, slot.codes.size)
        assertEquals("playlist_sunflowersolo", slot.codes.first { it.variant == BrPlaylist.BUILD && it.teamKey == "solo" }.mnemonic)
        assertEquals("playlist_sunflowernobuildduo", slot.codes.first { it.variant == BrPlaylist.ZERO_BUILD && it.teamKey == "duo" }.mnemonic)
        assertEquals("playlist_habanero_sunflower_duos", slot.codes.first { it.variant == BrPlaylist.RANKED && it.teamKey == "duo" }.mnemonic)
        assertTrue(slot.codes.none { it.mnemonic.contains("omegaentrust") }, "a row sends the stable key, not the map value")

        for (seconds in listOf(0L, 3086L, 1_797_303_540L)) {
            val live = rotation.liveAt(seconds)!!
            assertEquals("Doomsday", live.slot.map, "at $seconds")
            assertFalse(live.hasTiming, "at $seconds")
            assertNull(live.next, "at $seconds")
        }
        val solo = slot.codes.first { it.variant == BrPlaylist.BUILD && it.teamKey == "solo" }
        assertEquals("Reload, Doomsday, Solo", solo.spokenName)
        assertEquals(19, read.playlists.size, "Reload rows come from the rotation")
    }

    @Test
    fun a_zero_duration_rotation_without_codes_is_still_not_known() {
        val body = """{"linkType":"valkyrie:application","mnemonic":"experience_reload",""" +
            """"metadata":{"title":"Reload","rotation":[{"subtitle":"Doomsday","duration":0,"sub_link_codes":{}}]}}"""

        val read = BattleRoyaleLinks.read(FixtureTransport(reloadBody = body), TOKEN)

        assertNull(read.reload)
        assertEquals(BattleRoyaleLinks.NO_ROTATION_SENTENCE, read.reloadNote)
    }

    @Test
    fun a_missing_rotation_is_one_sentence_and_no_slot() {
        val transport = FixtureTransport(
            reloadBody = """{"linkType":"valkyrie:application","mnemonic":"experience_reload",""" +
                """"metadata":{"title":"Reload"}}"""
        )

        val read = read(transport)

        assertNull(read.reload)
        assertEquals(BattleRoyaleLinks.NO_ROTATION_SENTENCE, read.reloadNote)
        assertEquals(listOf("experience_br", "experience_blitz"), read.answered)
        assertTrue(read.notes.contains(read.reloadNote))
        assertEquals(19, read.playlists.size, "no Reload code stands in for the missing map")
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
        assertEquals(19, read.playlists.size)
    }

    @Test
    fun a_mnemonic_that_answers_404_is_skipped_and_named_in_the_note() {
        val transport = FixtureTransport(fail = mapOf("playlist_habanerotrio" to 404))
        val read = read(transport)

        assertEquals(18, read.playlists.size)
        assertFalse(read.playlists.any { it.mnemonic == "playlist_habanerotrio" })
        val note = read.notes.single { it.contains("playlist_habanerotrio") }
        assertTrue(note.contains("404"), note)
        assertTrue(note.contains("links call"), note)
        assertTrue(note.endsWith("."), note)
        assertFalse(note.contains(TOKEN))
    }

    @Test
    fun no_two_playlists_read_the_same() {
        val read = read()
        val names = BattleRoyaleLinks.place(
            read.playlists + read.reload!!.liveAt(0)!!.slot.codes
        ).map { it.spokenName }

        assertEquals(31, names.size)
        assertEquals(names.size, names.distinct().size, "two rows share one spoken line")
        assertTrue(names.all { it.isNotBlank() })
    }

    @Test
    fun the_whole_list_in_his_order() {
        val read = read()
        val names = BattleRoyaleLinks.place(
            read.playlists + read.reload!!.liveAt(0)!!.slot.codes
        ).map { it.spokenName }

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
Reload, Squid Grounds, Solo
Reload, Squid Grounds, Duo
Reload, Squid Grounds, Squad
Reload, Squid Grounds, Zero Build, Solo
Reload, Squid Grounds, Zero Build, Duo
Reload, Squid Grounds, Zero Build, Squad
Reload, Squid Grounds, Ranked, Solo
Reload, Squid Grounds, Ranked, Duo
Reload, Squid Grounds, Ranked, Squad
Reload, Squid Grounds, Ranked Zero Build, Solo
Reload, Squid Grounds, Ranked Zero Build, Duo
Reload, Squid Grounds, Ranked Zero Build, Squad
Blitz Royale, Solo
Blitz Royale, Duo
Blitz Royale, Squad
Blitz Royale, Six Stack
""".trim().lines(),
            names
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
        val transport = FixtureTransport(
            parents = PARENTS.mapValues { (_, body) ->
                body.replace(Regex("\"ccu_source_links\":\\[[^]]*\\]"), "\"ccu_source_links\":[]")
            },
            reloadBody = """{"linkType":"valkyrie:application","mnemonic":"experience_reload",""" +
                """"metadata":{"title":"Reload","rotation":[]}}"""
        )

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
