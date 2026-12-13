package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** A preset the code refused is taken off the list, not left there to fail again. */
class PresetOfferTest {

    private fun preset(name: String) =
        LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 0, name, emptyList())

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
}
