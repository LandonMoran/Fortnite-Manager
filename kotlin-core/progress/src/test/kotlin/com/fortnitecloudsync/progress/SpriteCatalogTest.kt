package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Three entries cut from a real GET https://prod.fn-api.cc/v1/sprites reply,
// with the fields this reader uses and every value kept as the service sent it.
// The reply carried 79 Sprites in all, across CH7S3, Ch7MS, Ch7S4 and Ch8S1.
private const val REPLY = """
{"status":200,"count":79,"data":[
 {"name":"Nox","dexNumber":70,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,
  "description":"All cooldown and recharge times are reduced! Reduction increases with each Level Up!",
  "summonCost":100,"isStarter":true,"rarity":{"displayValue":"Legendary"},
  "perks":[{"name":"Nox Haste","scaling":[
    {"stat":"SpriteDropChance.Percentage","levels":[{"level":1,"value":0.1},{"level":2,"value":0.15},{"level":3,"value":0.2},{"level":4,"value":0.25},{"level":5,"value":0.3}]},
    {"stat":"Heal","levels":[{"level":1,"value":200},{"level":2,"value":200},{"level":3,"value":200},{"level":4,"value":200},{"level":5,"value":200}]},
    {"stat":"CooldownReduction","levels":[{"level":1,"value":0.9},{"level":2,"value":0.875},{"level":3,"value":0.85},{"level":4,"value":0.825},{"level":5,"value":0.8}]}]}],
  "variants":[{"variant":"Base","name":"Nox","minInfiniteLevel":null,"infiniteLevels":null},
              {"variant":"I","name":"Infinite Nox","minInfiniteLevel":null,"infiniteLevels":null},
              {"variant":"SpecialEvent","name":"Nox (Out of Time)","minInfiniteLevel":null,"infiniteLevels":null}],
  "minInfiniteLevel":null,"maxInfiniteLevel":null,"infiniteLevels":null},
 {"name":"Fin","dexNumber":79,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,
  "description":"While you're an Infinite and at max level, you can equip 2 Infinite rarity items. Eliminating other Infinites levels this sprite up to max.",
  "summonCost":2000,"isStarter":false,"rarity":{"displayValue":"Mythic"},
  "perks":[{"name":"Surpassing Infinity","scaling":[]}],
  "variants":[{"variant":"Base","name":"Fin","minInfiniteLevel":null,"infiniteLevels":null},
              {"variant":"I","name":"Infinite Fin","minInfiniteLevel":10,"infiniteLevels":"10+"}],
  "minInfiniteLevel":null,"maxInfiniteLevel":null,"infiniteLevels":null},
 {"name":"Llama Sprite","dexNumber":12,"season":"CH7S3","released":"Chapter 7 Season 3","fromPreviousSeason":true,
  "description":"","summonCost":1750,"isStarter":false,"rarity":{"displayValue":"Legendary"},
  "perks":[],"variants":[],"minInfiniteLevel":null,"maxInfiniteLevel":null,"infiniteLevels":null}
]}
"""

private const val NO_PERK = """
{"status":200,"count":79,"data":[
 {"name":"Specks","dexNumber":71,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,
  "description":"Sprites in your inventory gain a percentage of the Sprite XP you gain. Percentage increases with each Level Up!",
  "summonCost":1250,"isStarter":false,"rarity":{"displayValue":"Rare"},
  "perks":[],"variants":[{"variant":"Base","name":"Specks","minInfiniteLevel":null,"infiniteLevels":null},
                          {"variant":"I","name":"Infinite Specks","minInfiniteLevel":1,"infiniteLevels":"1+"}],
  "minInfiniteLevel":null,"maxInfiniteLevel":null,"infiniteLevels":null}
]}
"""

// A Sprite with no summonCost at all. The service left the field out, so nothing
// is known about what it costs to summon.
private const val NO_COST = """
{"status":200,"count":79,"data":[
 {"name":"Ghost","dexNumber":72,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":false,
  "description":"","isStarter":false,"rarity":{"displayValue":"Rare"},
  "perks":[],"variants":[],"minInfiniteLevel":null,"maxInfiniteLevel":null,"infiniteLevels":null}
]}
"""

private class SpritesScripted(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(404, "{}") else queue.removeAt(0)
    }
}

/** The Sprite service's list, read from real entries of its own reply. */
class SpriteCatalogTest {

    private val season = SpriteCatalog.read(REPLY)!!

    @Test
    fun nox_reads_as_the_service_describes_it() {
        val nox = season.cards.first { it.name == "Nox" }

        assertEquals("Legendary", nox.rarity)
        assertEquals(
            "All cooldown and recharge times are reduced! Reduction increases with each Level Up!",
            nox.description
        )
        assertEquals(100, nox.summonCost)
        assertTrue(nox.isStarter)
        assertEquals("Nox Haste", nox.perkName)
        // The scaling lists levels 1 through 5, so the card knows five of them.
        assertEquals(5, nox.lastLevel)
        // Nox's Infinite variant carries no minInfiniteLevel in the reply.
        assertNull(nox.variantName)
    }

    @Test
    fun fin_carries_its_infinite_variant_and_the_level_it_needs() {
        val fin = season.cards.first { it.name == "Fin" }

        assertEquals("Mythic", fin.rarity)
        assertEquals(2000, fin.summonCost)
        assertEquals(false, fin.isStarter)
        assertEquals("Surpassing Infinity", fin.perkName)
        // Fin's perk lists no scaling, so it claims no level.
        assertEquals(0, fin.lastLevel)
        assertEquals("Infinite Fin", fin.variantName)
        assertEquals(10, fin.variantLevel)
    }

    @Test
    fun the_season_name_is_the_replys_own_words() {
        // The reply marks Ch8S1 as the season played now and calls it
        // `Chapter 8 Season 1`. The read carries those words, so the screen never
        // types a season name of its own.
        assertEquals("Chapter 8 Season 1", season.seasonLabel)

        val noWords = REPLY.replace("\"released\":\"Chapter 8 Season 1\",", "")
        assertNull(
            "a season name the reply did not give",
            SpriteCatalog.read(noWords)?.seasonLabel
        )
    }

    @Test
    fun only_this_seasons_sprites_are_kept() {
        assertEquals(listOf("Nox", "Fin"), season.cards.map { it.name })
        assertEquals(listOf(70, 79), season.cards.map { it.dexNumber })
        assertTrue(season.cards.none { it.name == "Llama Sprite" })
        // The count is the reply's own total, not the number of cards.
        assertEquals(79, season.replyTotal)
        assertEquals(2, season.cards.size)
    }

    @Test
    fun a_sprite_with_no_perk_keeps_its_cost_and_says_no_ability() {
        val specks = SpriteCatalog.read(NO_PERK)!!.cards.single()

        assertEquals("Specks", specks.name)
        assertNull(specks.perkName)
        assertEquals(0, specks.lastLevel)
        assertEquals(1250, specks.summonCost)
        assertTrue(SpritesText.card(specks), !SpritesText.card(specks).contains("Ability"))
        // A variant that needs level 1 is not worth a sentence.
        assertTrue(SpritesText.card(specks), !SpritesText.card(specks).contains("needs level"))
    }

    @Test
    fun the_season_comes_from_the_reply_and_not_from_a_typed_code() {
        // The same three Sprites, with an older season marked as the one played
        // now. The filter follows the mark, so no chapter is typed in here.
        val older = REPLY
            .replace("\"fromPreviousSeason\":false", "\"fromPreviousSeason\":true")
            .replace(
                "\"released\":\"Chapter 7 Season 3\",\"fromPreviousSeason\":true",
                "\"released\":\"Chapter 7 Season 3\",\"fromPreviousSeason\":false"
            )

        val read = SpriteCatalog.read(older)
        assertTrue("the reply was not read", read != null)
        assertEquals(listOf("Llama Sprite"), read!!.cards.map { it.name })
        assertEquals("CH7S3", SpriteCatalog.markedSeason(older))
    }

    @Test
    fun a_reply_that_marks_no_season_names_no_season() {
        val unmarked = REPLY
            .replace(",\"fromPreviousSeason\":false", "")
            .replace(",\"fromPreviousSeason\":true", "")

        assertNull(SpriteCatalog.markedSeason(unmarked))
        assertNull("a season was guessed from the newest number it saw", SpriteCatalog.read(unmarked))
    }

    @Test
    fun an_answer_that_is_not_the_service_shape_reads_as_null() {
        assertNull(SpriteCatalog.read(""))
        assertNull(SpriteCatalog.read("error code: 1010"))
        assertNull(SpriteCatalog.read("""{"status":200}"""))
        assertNull(SpriteCatalog.read("""{"status":200,"data":[]}"""))
    }

    @Test
    fun the_route_sends_the_app_user_agent_and_no_token() {
        val transport = SpritesScripted(PartyResponse(200, REPLY))
        val api = SpriteCatalogApi(transport)

        api.fetch()

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://prod.fn-api.cc/v1/sprites", request.url)
        // The same User-Agent every other call of this app sends.
        assertEquals(EpicUserAgent.VALUE, request.headers["User-Agent"])
        assertNull(request.headers["Authorization"])
        assertNull(request.body)
    }

    @Test
    fun a_sprite_with_no_summon_cost_is_kept_and_says_its_cost_is_not_known() {
        val ghost = SpriteCatalog.read(NO_COST)!!.cards.single()

        assertEquals("Ghost", ghost.name)
        assertNull(ghost.summonCost)
        val line = SpritesText.card(ghost)
        assertTrue(line, line.contains(SpritesText.COST_UNKNOWN))
        // A missing cost is never said as zero and never said as free.
        assertFalse(line, line.contains("0 Sprite Dust"))
        assertFalse(line, line.contains("free", ignoreCase = true))
    }

    @Test
    fun the_list_is_read_once_for_the_session() {
        val transport = SpritesScripted(PartyResponse(200, REPLY))
        val api = SpriteCatalogApi(transport)

        val first = api.fetch()
        val second = api.fetch()

        assertEquals(1, transport.requests.size)
        assertEquals(first, second)
        assertEquals(2, api.cached()!!.cards.size)
    }

    @Test
    fun a_failed_call_answers_null_and_is_not_tried_again() {
        val transport = SpritesScripted(PartyResponse(500, "oops"))
        val api = SpriteCatalogApi(transport)

        assertNull(api.fetch())
        assertNull(api.fetch())
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun an_answer_of_the_wrong_shape_is_a_failure_not_an_empty_season() {
        val transport = SpritesScripted(PartyResponse(200, "<html>Our services are down</html>"))
        val api = SpriteCatalogApi(transport)

        assertNull(api.fetch())
        assertEquals(1, transport.requests.size)
    }
}
