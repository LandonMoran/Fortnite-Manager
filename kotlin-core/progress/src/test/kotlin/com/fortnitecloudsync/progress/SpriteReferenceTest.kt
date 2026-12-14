package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words the Sprites screen says, held against the Sprite service's own
 * values for Nox and Fin.
 */
class SpriteReferenceTest {

    private val nox = SpriteCard(
        name = "Nox",
        dexNumber = 70,
        rarity = "Legendary",
        description = "All cooldown and recharge times are reduced! " +
            "Reduction increases with each Level Up!",
        perkName = "Nox Haste",
        lastLevel = 5,
        variantName = "Infinite Nox",
        variantLevel = null,
        summonCost = 100,
        isStarter = true
    )

    private val fin = SpriteCard(
        name = "Fin",
        dexNumber = 79,
        rarity = "Mythic",
        description = "While you're an Infinite and at max level, you can equip 2 Infinite " +
            "rarity items. Eliminating other Infinites levels this sprite up to max.",
        perkName = "Surpassing Infinity",
        lastLevel = 0,
        variantName = "Infinite Fin",
        variantLevel = 10,
        summonCost = 2000,
        isStarter = false
    )

    @Test
    fun nox_is_said_in_one_breath() {
        assertEquals(
            "Nox, Legendary. All cooldown and recharge times are reduced! " +
                "Reduction increases with each Level Up! Ability Nox Haste, with levels 1 to 5. " +
                "Starter Sprite. Summon cost 100 Sprite Dust.",
            SpritesText.card(nox)
        )
    }

    @Test
    fun fin_names_its_infinite_variant_and_the_level_it_needs() {
        assertEquals(
            "Fin, Mythic. While you're an Infinite and at max level, you can equip 2 Infinite " +
                "rarity items. Eliminating other Infinites levels this sprite up to max. " +
                "Ability Surpassing Infinity; Infinite Fin needs level 10. " +
                "Summon cost 2,000 Sprite Dust.",
            SpritesText.card(fin)
        )
    }

    @Test
    fun a_cost_of_four_digits_is_grouped_for_speech() {
        assertEquals("100 Sprite Dust", SpritesText.cost(100))
        assertEquals("1,250 Sprite Dust", SpritesText.cost(1250))
        assertEquals("2,000 Sprite Dust", SpritesText.cost(2000))
    }

    @Test
    fun a_real_zero_cost_still_says_zero() {
        assertEquals("Summon cost 0 Sprite Dust.", SpritesText.costLine(0))
        assertTrue(SpritesText.card(nox.copy(summonCost = 0)).endsWith("Summon cost 0 Sprite Dust."))
    }

    @Test
    fun a_cost_the_reply_did_not_name_is_said_as_not_known() {
        assertEquals("Summon cost not known.", SpritesText.costLine(null))
        val line = SpritesText.card(nox.copy(summonCost = null))
        assertTrue(line, line.endsWith("Summon cost not known."))
        // An unknown cost is never a zero and never a free summon.
        assertFalse(line, line.contains("0 Sprite Dust"))
        assertFalse(line, line.contains("free", ignoreCase = true))
    }

    @Test
    fun a_card_keeps_no_internal_id_and_no_scaling_number() {
        for (card in listOf(nox, fin)) {
            val line = SpritesText.card(card)
            assertTrue(line, line.startsWith("${card.name}, ${card.rarity}."))
            assertTrue(line, line.contains("Summon cost "))
            assertTrue(line, line.endsWith("Sprite Dust."))
            // No template id, path or dex number is ever read aloud.
            for (banned in listOf(":", "_", "ESD", "ExtractableRelic", "#")) {
                assertFalse("$banned in \"$line\"", line.contains(banned))
            }
            // The perk's scaling values stay out: the service gives no unit.
            for (banned in listOf("0.9", "0.1", "200 ", "Percentage")) {
                assertFalse("$banned in \"$line\"", line.contains(banned))
            }
        }
    }

    @Test
    fun the_screen_says_what_the_list_is_and_never_claims_it_is_not_his() {
        val line = SpritesText.UNREADABLE
        assertTrue(line, line.contains("Sprite service's list"))
        // His own Sprites are read from his account, in this same tab.
        assertTrue(line, line.contains("read from your Epic account"))
        // The false claim he heard on the phone is gone.
        assertFalse(line, line.contains("not yours"))
        assertFalse(line, line.contains("does not publish"))
    }

    @Test
    fun the_count_is_the_count_it_is_given_and_the_season_is_the_one_the_reply_named() {
        assertEquals("1 Sprite in Chapter 8 Season 1.", SpritesText.countLine(1, "Chapter 8 Season 1"))
        assertEquals("10 Sprites in Chapter 8 Season 1.", SpritesText.countLine(10, "Chapter 8 Season 1"))
        // The season is the reply's own words, so a different reply says its own.
        assertEquals("12 Sprites in Chapter 7 Season 3.", SpritesText.countLine(12, "Chapter 7 Season 3"))
    }

    @Test
    fun no_season_name_in_the_reply_says_this_season_and_never_a_typed_one() {
        assertEquals("79 Sprites this season.", SpritesText.countLine(79, null))
        assertEquals("1 Sprite this season.", SpritesText.countLine(1, "   "))
        assertFalse(
            "a typed season name: " + SpritesText.countLine(79, null),
            SpritesText.countLine(79, null).contains("Infinite Season 1")
        )
    }

    @Test
    fun the_dust_and_gizmo_notes_are_labelled_as_the_apps_own_reference() {
        val note = "This app's own reference note, not Epic's:"
        assertTrue(SpritesText.DUST, SpritesText.DUST.startsWith(note))
        assertTrue(SpritesText.GIZMOS, SpritesText.GIZMOS.startsWith(note))
        // The useful words stay: the note is labelled, not deleted.
        assertTrue(SpritesText.DUST, SpritesText.DUST.contains("half as much to summon"))
        assertTrue(SpritesText.GIZMOS, SpritesText.GIZMOS.contains("expires at the end of the season"))
    }

    @Test
    fun a_failed_read_says_one_sentence_and_does_not_blame_him() {
        assertTrue(SpritesText.FAILED, SpritesText.FAILED.contains("did not load"))
        assertTrue(SpritesText.FAILED, !SpritesText.FAILED.contains("Epic"))
        // He is already in this tab when he hears it, so the sentence names a
        // control that is on the screen.
        assertTrue(SpritesText.FAILED, SpritesText.FAILED.contains("Refresh"))
        assertFalse(SpritesText.FAILED, SpritesText.FAILED.contains("Open this tab again"))
    }

    @Test
    fun the_level_and_dust_lines_claim_no_number_for_him() {
        val withCap = SpritesText.levels(5)
        assertTrue(withCap, withCap.contains("Every Sprite has 5 levels"))
        assertTrue(withCap, withCap.contains("no XP number is said"))
        assertFalse("a typed-in XP step: $withCap", withCap.contains("2,100"))
        val without = SpritesText.levels(null)
        assertTrue(without, without.contains("did not say how many levels"))
        assertFalse("a ceiling the read did not give: $without", without.contains("Every Sprite has"))
        assertFalse(without, without.contains("of 5"))
        assertTrue(SpritesText.DUST, SpritesText.DUST.contains("half"))
        assertTrue(SpritesText.GIZMOS, SpritesText.GIZMOS.contains("expires"))
    }

    @Test
    fun no_line_uses_a_sight_word_or_an_estimate() {
        val lines = listOf(
            SpritesText.UNREADABLE,
            SpritesText.FAILED,
            SpritesText.READING,
            SpritesText.levels(5),
            SpritesText.levels(null),
            SpritesText.DUST,
            SpritesText.GIZMOS,
            SpritesText.countLine(10, "Chapter 8 Season 1"),
            SpritesText.countLine(10, null),
            SpritesText.card(nox),
            SpritesText.card(fin)
        )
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
