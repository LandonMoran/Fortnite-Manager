package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerPreset
import com.fortnitecloudsync.locker.byType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A preset the code refused is taken off the list, not left there to fail again. */
class PresetOfferTest {

    private fun preset(name: String) =
        LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 0, name, emptyList())

    private fun typed(type: String, name: String) =
        LockerPreset("CosmeticLoadout:LoadoutSchema_$type", 1, name, emptyList())

    @Test
    fun a_refused_preset_is_removed_from_the_list() {
        val presets = listOf(preset("One"), preset("Two"), preset("Three"))
        val kept = presetsWithout(presets, 1)
        assertEquals(listOf("One", "Three"), kept.map { it.shownName })
    }

    @Test
    fun an_index_outside_the_list_changes_nothing() {
        val presets = listOf(preset("One"))
        assertSame(presets, presetsWithout(presets, 7))
        assertSame(presets, presetsWithout(presets, -1))
    }

    @Test
    fun every_row_draws_the_type_the_list_says() {
        val rows = lockerPresetLines(
            listOf(typed("Character", "PRESET 96"), typed("Platform", "PRESET 45"))
        )
        assertEquals(listOf("Character", "Platform"), rows.map { it.group })
        assertEquals(listOf("PRESET 96", "PRESET 45"), rows.map { it.name })
    }

    @Test
    fun a_refused_preset_leaves_the_spoken_groups_too() {
        val groups = listOf(
            typed("Character", "PRESET 96"),
            typed("Character", "PRESET 97"),
            typed("Platform", "PRESET 45")
        ).byType()
        val after = presetListWithout(presetList(groups), 1)

        assertEquals(2, after.presets.size)
        val said = presetSpeech(after.groups)
        assertTrue(said.contains("PRESET 96."))
        assertFalse("a refused preset is not said again", said.contains("PRESET 97."))
        assertTrue("the count drops with the row", said.startsWith("2 presets, under 2 types."))
    }

    @Test
    fun a_drop_outside_the_list_keeps_the_same_list() {
        val list = presetList(listOf(preset("One")).byType())
        assertSame(list, presetListWithout(list, 5))
    }
}
