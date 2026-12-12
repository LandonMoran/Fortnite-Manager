package com.fortnitecloudsync.sprites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The reader of the one inventory answer, held against his real answer. */
class SpriteInventoryTest {

    private val inventory = SpriteInventoryParser.parse(HIS_INVENTORY)!!

    @Test
    fun his_two_sprites_are_read_with_their_xp_and_mastery() {
        assertEquals(listOf("Spitfire_Variation_A", "Water_Variant_Base"), inventory.sprites.map { it.key })
        assertEquals(listOf(0, 0), inventory.sprites.map { it.xp })
        assertEquals(listOf(false, false), inventory.sprites.map { it.mastered })
    }

    @Test
    fun the_dust_is_the_one_currency_count() {
        assertEquals(210, inventory.dust)
    }

    @Test
    fun the_starter_is_the_one_metadata_names() {
        assertEquals("Spitfire_Variation_A", inventory.starterKey)
    }

    @Test
    fun an_agent_refusal_is_never_an_empty_collection() {
        // Cloudflare's five plain words are not this answer.
        assertNull(SpriteInventoryParser.parse("error code: 1010"))
        assertNull(SpriteInventoryParser.parse(""))
        assertNull(SpriteInventoryParser.parse("{\"inventory\":\"none\"}"))
    }

    @Test
    fun a_real_answer_with_no_sprite_entry_is_an_empty_collection() {
        val empty = SpriteInventoryParser.parse("{\"inventory\":[]}")!!
        assertEquals(emptyList<OwnedSprite>(), empty.sprites)
        assertNull(empty.dust)
        assertNull(empty.starterKey)
    }

    @Test
    fun another_module_is_not_read_as_sprites() {
        val other = SpriteInventoryParser.parse(
            """{"inventory":[{"counts":{"Something":1},"moduleId":"05b7e211-c684-4622-a9e2-10e6ede94d60"}]}"""
        )!!
        assertEquals(emptyList<OwnedSprite>(), other.sprites)
    }

    @Test
    fun a_zero_count_and_another_currency_are_not_sprites() {
        val answer = SpriteInventoryParser.parse(
            """{"inventory":[{"counts":{"Nox":0,"Currency_Gizmos":4,"Currency_ExtractionPoints":0,"Nox_Variant_Base":2},
            "entitlementMetadata":{},"metadata":"{}","moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}"""
        )!!
        assertEquals(listOf("Nox_Variant_Base"), answer.sprites.map { it.key })
        assertEquals(0, answer.dust)
        assertNull(answer.starterKey)
    }

    @Test
    fun a_sprite_without_metadata_keeps_a_null_level() {
        val answer = SpriteInventoryParser.parse(
            """{"inventory":[{"counts":{"Nox":1},"moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}"""
        )!!
        assertEquals(listOf<Int?>(null), answer.sprites.map { it.xp })
        assertEquals(listOf<Boolean?>(null), answer.sprites.map { it.mastered })
    }

    @Test
    fun a_raw_key_is_tidied_to_a_word_with_no_underscore() {
        assertEquals("Water", SpriteKey.plain("Water_Variant_Base"))
        assertEquals("Spitfire", SpriteKey.plain("Spitfire_Variation_A"))
        assertEquals("Nox", SpriteKey.plain("Nox"))
        assertEquals("A Sprite", SpriteKey.plain("_Variant_Base"))
    }
}
