package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Home screen must give the read's age to its lines, and keep it true.
 *
 * The words are tested in `HomeLinesTest`. This test reads the screen itself,
 * because the fault was that the screen never handed the age over: the level and
 * the XP were said as if they were read a moment ago, whatever the age was.
 */
class HomeAgeShownTest {

    private val screen: String
        get() = File("src/main/java/com/fortnitecloudsync/ui/HomeScreen.kt").readText()

    @Test
    fun the_home_screen_hands_the_age_to_the_lines() {
        assertTrue(
            "Home never passes the age of its read",
            screen.contains("ageText = progress.ageText")
        )
    }

    @Test
    fun the_home_screen_keeps_the_age_true_while_it_is_open() {
        assertTrue(
            "the age is never refreshed on Home",
            screen.contains("progressActions.refreshAge()")
        )
    }

    @Test
    fun the_mode_picker_opens_the_live_mode_list_and_holds_no_list_of_its_own() {
        assertFalse(
            "the picker shows a list the app typed in",
            screen.contains("ModeCatalog") || screen.contains("HomeLines.modePickerRow(")
        )
        assertFalse("Home reads a Discover panel", screen.contains("loadDiscover") || screen.contains("discoverPanels"))
        assertTrue(
            "the mode button does not open the live mode list",
            screen.contains("actions.openMode")
        )
    }
}
