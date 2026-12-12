package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The season's Sprite list, as the Fortnite Wiki gives it.
 *
 * These tests hold the wiki's own numbers, so a wrong rarity or cost fails here
 * before it reaches a screen.
 */
class SpriteReferenceTest {

    private val sprites = SpriteReference.seasonOne()

    @Test
    fun the_ten_sprites_of_infinite_season_one_are_in_wiki_order() {
        assertEquals(
            listOf(
                "Nox", "Specks", "Stitchup", "Fixem", "Burdie",
                "Maddival", "Durrry", "Cammo", "Dirk", "Fin"
            ),
            sprites.map { it.name }
        )
        assertEquals(10, sprites.size)
        assertEquals("10 Sprites in Infinite Season 1.", SpritesText.countLine(sprites.size))
    }

    @Test
    fun every_rarity_matches_the_wiki_table() {
        assertEquals(
            listOf(
                "Legendary", "Rare", "Rare", "Rare", "Epic",
                "Epic", "Epic", "Legendary", "Legendary", "Mythic"
            ),
            sprites.map { it.rarity }
        )
    }

    @Test
    fun every_summon_cost_matches_the_wiki_table() {
        assertEquals(
            listOf(100, 1250, 1250, 1250, 1500, 1500, 1500, 1750, 1750, 2000),
            sprites.map { it.summonCost }
        )
    }

    @Test
    fun a_row_reads_one_sprite_in_one_breath() {
        val nox = sprites.first { it.name == "Nox" }
        assertEquals(
            "Nox, Legendary. All cooldown and recharge times are reduced. " +
                "You get Nox when you first log in. Summon cost 100 Sprite Dust.",
            SpritesText.row(nox)
        )
    }

    @Test
    fun a_cost_of_four_digits_is_grouped_for_speech() {
        assertEquals("100 Sprite Dust", SpritesText.cost(100))
        assertEquals("1,250 Sprite Dust", SpritesText.cost(1250))
        assertEquals("2,000 Sprite Dust", SpritesText.cost(2000))
    }

    @Test
    fun every_row_names_its_cost_and_keeps_no_internal_id() {
        for (sprite in sprites) {
            val row = SpritesText.row(sprite)
            assertTrue(row, row.startsWith("${sprite.name}, ${sprite.rarity}."))
            assertTrue(row, row.contains("Summon cost "))
            assertTrue(row, row.endsWith("Sprite Dust."))
            // No template id, path or deck number is ever read aloud.
            for (banned in listOf(":", "_", "ESD", "ExtractableRelic", "#")) {
                assertFalse("$banned in \"$row\"", row.contains(banned))
            }
        }
    }

    @Test
    fun a_special_variant_costs_what_the_wiki_says() {
        assertEquals(1500, SpriteReference.specialCost("Rare"))
        assertEquals(1800, SpriteReference.specialCost("Epic"))
        assertEquals(2100, SpriteReference.specialCost("Legendary"))
        assertEquals(2400, SpriteReference.specialCost("Mythic"))
        assertEquals(null, SpriteReference.specialCost("Common"))
    }

    @Test
    fun the_screen_says_what_it_cannot_read_and_why() {
        val line = SpritesText.UNREADABLE
        assertTrue(line, line.contains("Sprite collection"))
        assertTrue(line, line.contains("Sprite Dust"))
        assertTrue(line, line.contains("Gizmos"))
        assertTrue(line, line.contains("not yours"))
    }

    @Test
    fun the_level_and_dust_lines_claim_no_number_for_him() {
        assertTrue(SpritesText.LEVELS, SpritesText.LEVELS.contains("4,250 Sprite XP in total"))
        assertTrue(SpritesText.LEVELS, SpritesText.LEVELS.contains("no number"))
        assertTrue(SpritesText.DUST, SpritesText.DUST.contains("half"))
        assertTrue(SpritesText.GIZMOS, SpritesText.GIZMOS.contains("expires"))
    }

    @Test
    fun no_line_uses_a_sight_word_or_an_estimate() {
        val lines = listOf(
            SpritesText.UNREADABLE,
            SpritesText.LEVELS,
            SpritesText.DUST,
            SpritesText.GIZMOS,
            SpritesText.countLine(sprites.size)
        ) + sprites.map { SpritesText.row(it) }
        val banned = listOf("see", "look", "view", "tap", "click", "icon", "colour", "color", "about")
        for (line in lines) {
            for (word in banned) {
                assertFalse(
                    "\"$line\" contains \"$word\"",
                    Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)
                )
            }
        }
    }
}
