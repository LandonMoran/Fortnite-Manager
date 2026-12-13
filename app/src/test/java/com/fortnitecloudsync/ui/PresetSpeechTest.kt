package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerPreset
import com.fortnitecloudsync.locker.PresetGroup
import com.fortnitecloudsync.locker.PresetWords
import com.fortnitecloudsync.locker.byType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What he hears when the preset list loads.
 *
 * The count comes first, then each type, then its presets by the name the game
 * gave them. A number built from the index is said only for a preset the game
 * left unnamed.
 */
class PresetSpeechTest {

    private val character = "CosmeticLoadout:LoadoutSchema_Character"
    private val platform = "CosmeticLoadout:LoadoutSchema_Platform"

    private fun preset(type: String, index: Int?, name: String) =
        LockerPreset(type, index, name, emptyList())

    @Test
    fun the_count_comes_first_then_each_type_then_the_presets_by_the_game_name() {
        val groups = listOf(
            preset(character, 1, "PRESET 96"),
            preset(character, 14, ""),
            preset(platform, 1, "PRESET 45")
        ).byType()

        val said = presetSpeech(groups)

        assertTrue(said.startsWith("3 presets, under 2 types."))
        assertTrue(said.contains("Character, 2 presets."))
        assertTrue(said.contains("PRESET 96."))
        assertTrue(said.contains("Platform, 1 preset."))
        assertTrue(said.contains("PRESET 45."))
    }

    @Test
    fun only_an_unnamed_preset_says_a_number_from_its_index() {
        val groups = listOf(
            preset(character, 1, "PRESET 96"),
            preset(character, 14, "")
        ).byType()

        val said = presetSpeech(groups)

        assertTrue("the unnamed preset must still be named", said.contains("Preset 15."))
        assertFalse("the game's own name was replaced by a number", said.contains("Preset 2."))
    }

    @Test
    fun an_empty_list_says_the_game_has_none_and_not_a_failure() {
        assertEquals("The game has no saved presets.", presetSpeech(emptyList()))
    }

    @Test
    fun no_line_reads_a_code_or_an_id_aloud() {
        val groups = listOf(
            preset(character, 1, "PRESET 96"),
            preset(platform, 1, "")
        ).byType()

        val said = presetSpeech(groups)

        assertFalse("a schema code was read out", said.contains("LoadoutSchema"))
        assertFalse("a type prefix was read out", said.contains("CosmeticLoadout"))
        assertFalse("an underscore was read out", said.contains("_"))
        assertTrue("every line is a sentence", said.trim().endsWith("."))
    }

    @Test
    fun a_failed_read_has_its_own_sentence() {
        assertEquals("The preset list could not be read.", PresetWords.READ_FAILED)
        assertFalse(PresetWords.READ_FAILED.contains("0"))
    }

    @Test
    fun the_schema_label_drops_the_prefix_and_keeps_the_words() {
        assertEquals("Character", PresetWords.schemaLabel(character))
        assertEquals("Emotes", PresetWords.schemaLabel("CosmeticLoadout:LoadoutSchema_Emotes"))
    }

    @Test
    fun groups_keep_the_types_in_the_order_the_game_sent_them() {
        val groups = listOf(
            preset(platform, 1, "PRESET 45"),
            preset(character, 1, "PRESET 96")
        ).byType()

        assertEquals(listOf("Platform", "Character"), groups.map { it.label })
    }

    @Test
    fun every_group_is_a_readable_pair_of_label_and_presets() {
        val groups = listOf(preset(character, 1, "PRESET 96")).byType()
        assertEquals(1, groups.size)
        assertEquals(PresetGroup(character, "Character", groups.first().presets), groups.first())
    }
}
