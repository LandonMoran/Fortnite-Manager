package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private const val TOKEN = "eg1~test-token"

private fun link(
    mnemonic: String,
    title: String,
    tag: String,
    type: String = "BR:Playlist",
    state: String = "ACTIVE"
) = """{"linkType":"$type","mnemonic":"$mnemonic","metadata":""" +
    """{"title":"$title","product_tag":"$tag","parent_experience":"experience_br"},""" +
    """"linkState":"$state"}"""

private val BR_BODY = """{"links":[
${link("playlist_defaultsolo", "Solo", "Product.BR.Solo")},
${link("playlist_defaultduo", "Duos", "Product.BR.Duo")},
${link("playlist_defaulttrios", "Trios", "Product.BR.Trio")},
${link("playlist_defaultsquad", "Squads", "Product.BR.Squad")},
${link("playlist_nobuildbr_solo", "Solo", "Product.BR.NoBuild.Solo")},
${link("playlist_nobuildbr_duo", "Duos", "Product.BR.NoBuild.Duo")},
${link("playlist_nobuildbr_squad", "Squads", "Product.BR.NoBuild.Squad")}
]}"""

private class RelatedTransport(
    private val answers: Map<String, Pair<Int, String>>,
    private val default: Pair<Int, String> = 200 to BR_BODY
) : DiscoveryTransport {

    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        val experience = request.url.substringAfter("/mnemonic/").substringBefore("/related")
        val (status, body) = answers[experience] ?: default
        return DiscoveryResponse(status, body)
    }
}

/**
 * The Battle Royale family, read from the links call.
 *
 * The call takes no game version and the app holds no playlist list: every
 * playlist comes from the reply, and a reply with nothing usable says so in one
 * sentence that names the call and the status.
 */
class BattleRoyaleLinksTest {

    @Test
    fun the_related_call_is_one_get_for_the_experience() {
        val request = BattleRoyaleLinks.relatedRequest("experience_br", TOKEN)

        assertEquals("GET", request.method)
        assertEquals(
            "https://links-public-service-live.ol.epicgames.com/links/api/fn/mnemonic/" +
                "experience_br/related",
            request.url
        )
        assertEquals(listOf("Authorization" to "bearer $TOKEN"), request.headers)
        assertEquals("", request.body)
        // No version is sent, and no body: the call takes neither.
        assertFalse(request.url.contains("stream="))
    }

    @Test
    fun the_playlists_come_from_the_reply_with_their_own_name_and_tag() {
        val playlists = BattleRoyaleLinks.playlists(BR_BODY)

        assertEquals(7, playlists.size)
        val solo = playlists.first { it.mnemonic == "playlist_defaultsolo" }
        assertEquals("Solo", solo.name)
        assertEquals("Product.BR.Solo", solo.productTag)
        assertEquals("experience_br", solo.parentExperience)
        assertEquals("ACTIVE", solo.linkState)
        assertEquals(BrPlaylist.BUILD, solo.modeKey)
        assertEquals("solo", solo.teamKey)

        val zeroBuild = playlists.first { it.mnemonic == "playlist_nobuildbr_duo" }
        assertEquals(BrPlaylist.ZERO_BUILD, zeroBuild.modeKey)
        assertEquals("duo", zeroBuild.teamKey)
    }

    @Test
    fun the_list_is_battle_royale_first_then_build_then_zero_build_then_team_size() {
        val placed = BattleRoyaleLinks.place(BattleRoyaleLinks.playlists(BR_BODY))

        assertEquals(
            listOf(
                "playlist_defaultsolo",
                "playlist_defaultduo",
                "playlist_defaulttrios",
                "playlist_defaultsquad",
                "playlist_nobuildbr_solo",
                "playlist_nobuildbr_duo",
                "playlist_nobuildbr_squad"
            ),
            placed.map { it.mnemonic }
        )
        assertEquals(
            listOf(
                BrPlaylist.BUILD, BrPlaylist.BUILD, BrPlaylist.BUILD, BrPlaylist.BUILD,
                BrPlaylist.ZERO_BUILD, BrPlaylist.ZERO_BUILD, BrPlaylist.ZERO_BUILD
            ),
            placed.map { it.modeKey }
        )
        assertEquals(
            listOf("solo", "duo", "trio", "squad", "solo", "duo", "squad"),
            placed.map { it.teamKey }
        )
    }

    @Test
    fun a_link_that_is_not_a_battle_royale_playlist_is_dropped() {
        val body = """{"links":[
        ${link("playlist_defaultsolo", "Solo", "Product.BR.Solo")},
        ${link("creative_island", "Some Island", "Product.Creative", type = "Creative:Island")},
        ${link("", "No mnemonic", "Product.BR.Solo")}
        ]}"""

        assertEquals(
            listOf("playlist_defaultsolo"),
            BattleRoyaleLinks.playlists(body).map { it.mnemonic }
        )
    }

    @Test
    fun a_playlist_sent_twice_is_in_the_list_once() {
        val body = """{"links":[
        ${link("playlist_defaultsolo", "Solo", "Product.BR.Solo")},
        ${link("playlist_defaultsolo", "Solo", "Product.BR.Solo")}
        ]}"""
        val read = BattleRoyaleLinks.read(RelatedTransport(emptyMap(), 200 to body), TOKEN)

        assertEquals(listOf("playlist_defaultsolo"), read.playlists.map { it.mnemonic })
    }

    @Test
    fun only_the_experiences_that_answer_are_in_the_list() {
        val transport = RelatedTransport(
            answers = mapOf(
                "experience_br" to (200 to BR_BODY),
                "experience_reload" to (404 to """{"errorCode":"errors.com.epicgames.not_found"}"""),
                "experience_blastberry" to (200 to """{"links":[]}""")
            ),
            default = 200 to """{"links":[]}"""
        )

        val read = BattleRoyaleLinks.read(transport, TOKEN)

        assertEquals(listOf("experience_br"), read.answered)
        assertEquals(7, read.playlists.size)
        assertEquals(
            BattleRoyaleLinks.EXPERIENCES.size,
            transport.requests.size,
            "every experience is read, so a missing one is known"
        )
        assertEquals(4, read.notes.size)
        assertTrue(read.notes.any { it.contains("experience_reload") && it.contains("404") })
        assertTrue(read.notes.any { it.contains("experience_blastberry") && it.contains("200") })
    }

    @Test
    fun an_empty_200_is_one_sentence_naming_the_call_and_the_status() {
        val transport = RelatedTransport(answers = emptyMap(), default = 200 to """{"links":[]}""")

        val read = BattleRoyaleLinks.read(transport, TOKEN)

        assertTrue(read.isEmpty, "an empty family is not a mode list")
        assertTrue(read.answered.isEmpty())
        val sentence = BattleRoyaleLinks.noPlaylistSentence(read)
        assertTrue(sentence.contains("links call"), sentence)
        assertTrue(sentence.contains("200"), sentence)
        assertTrue(sentence.contains("experience_br"), sentence)
        assertTrue(sentence.endsWith("."), "one sentence, not an empty list: $sentence")

        // No token, and no account id, ever reads out.
        assertFalse(sentence.contains(TOKEN))
    }

    @Test
    fun a_refused_sign_in_is_thrown_so_the_one_repair_can_run() {
        val transport = RelatedTransport(answers = emptyMap(), default = 401 to "{}")

        val error = runCatching { BattleRoyaleLinks.read(transport, TOKEN) }.exceptionOrNull()

        assertTrue(
            error is DiscoveryHttpException,
            "a 401 is an HTTP answer, not a missing family"
        )
        assertEquals(401, (error as DiscoveryHttpException).response.status)
    }

    @Test
    fun a_call_that_does_not_answer_is_said_and_skipped() {
        val transport = RelatedTransport(
            answers = mapOf("experience_br" to (500 to "{}")),
            default = 200 to """{"links":[]}"""
        )

        val read = BattleRoyaleLinks.read(transport, TOKEN)

        assertTrue(read.isEmpty)
        assertEquals(500, read.failure?.status)
        val sentence = BattleRoyaleLinks.noPlaylistSentence(read)
        assertTrue(sentence.contains("500"), sentence)
        assertNull(read.playlists.firstOrNull(), "no playlist was invented")
    }
}
