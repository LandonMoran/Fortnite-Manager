package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A control that cannot be pressed says why in its own name.
 *
 * Save and Discard are refused before the file loads and while nothing changed.
 * "Open" and "Invite only" are refused until the party is read. A disabled button
 * with a plain name leaves him pressing a control that never answers.
 */
class RefusedControlNameTest {

    @Test
    fun save_says_why_it_cannot_be_pressed() {
        assertEquals(
            "Save these settings to Epic. Close Fortnite first.",
            settingsSaveName(changes = true, loading = false)
        )
        assertEquals(
            "Save these settings to Epic. There is nothing to save yet; change a setting first.",
            settingsSaveName(changes = false, loading = false)
        )
        assertEquals(
            "Save these settings to Epic. Wait for the settings file to finish loading.",
            settingsSaveName(changes = true, loading = true)
        )
        // The loading reason wins: nothing can be saved while the file is read.
        assertEquals(
            "Save these settings to Epic. Wait for the settings file to finish loading.",
            settingsSaveName(changes = false, loading = true)
        )
    }

    @Test
    fun discard_says_why_it_cannot_be_pressed() {
        assertEquals(
            "Discard all changes. The file returns to how it was downloaded.",
            settingsDiscardName(changes = true, loading = false)
        )
        assertEquals(
            "Discard all changes. There is nothing to discard yet.",
            settingsDiscardName(changes = false, loading = false)
        )
        assertEquals(
            "Discard all changes. Wait for the settings file to finish loading.",
            settingsDiscardName(changes = true, loading = true)
        )
    }

    @Test
    fun every_save_and_discard_name_is_a_full_sentence_with_a_reason() {
        val lines = listOf(
            settingsSaveName(changes = true, loading = false),
            settingsSaveName(changes = false, loading = false),
            settingsSaveName(changes = false, loading = true),
            settingsDiscardName(changes = true, loading = false),
            settingsDiscardName(changes = false, loading = false),
            settingsDiscardName(changes = true, loading = true)
        )
        lines.forEach { line ->
            assertTrue(line, line.contains("."))
            assertTrue("not a full sentence: $line", line.trim().last() in ".!?")
            assertFalse("two spaces in: $line", line.contains("  "))
        }
    }

    @Test
    fun a_join_choice_that_was_not_read_says_so() {
        assertEquals(
            "Let anyone join your party. Not read from the party yet, so it cannot change.",
            joinabilityName(open = true, read = false, selected = false)
        )
        assertEquals(
            "Let only people you invite join your party. Not read from the party yet, " +
                "so it cannot change.",
            joinabilityName(open = false, read = false, selected = false)
        )
    }

    @Test
    fun a_join_choice_that_was_read_keeps_its_own_words() {
        assertEquals(
            "Let anyone join your party, selected",
            joinabilityName(open = true, read = true, selected = true)
        )
        assertEquals(
            "Let anyone join your party",
            joinabilityName(open = true, read = true, selected = false)
        )
        assertEquals(
            "Let only people you invite join your party, selected",
            joinabilityName(open = false, read = true, selected = true)
        )
        assertEquals(
            "Let only people you invite join your party",
            joinabilityName(open = false, read = true, selected = false)
        )
    }
}
