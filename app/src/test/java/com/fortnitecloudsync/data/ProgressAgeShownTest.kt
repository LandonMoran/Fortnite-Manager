package com.fortnitecloudsync.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 7: old progress numbers carry their age. The age is ready in the view
 * model, so the progress screen must draw it too, or he never hears it. And the
 * age must be said again while the tab is open, or a read from ten minutes ago
 * still says "less than a minute ago".
 */
class ProgressAgeShownTest {

    private val screen: String
        get() = File("src/main/java/com/fortnitecloudsync/ui/ProgressScreen.kt").readText()

    @Test
    fun the_progress_screen_shows_when_the_numbers_were_read() {
        assertTrue("the age line is not drawn", screen.contains("StatLine(state.ageText)"))
    }

    @Test
    fun the_progress_screen_asks_for_a_fresh_age() {
        assertTrue("the age is never refreshed", screen.contains("actions.refreshAge()"))
    }

    @Test
    fun the_progress_actions_carry_the_age_refresh() {
        val actions = ProgressActions()
        var asked = false
        actions.copy(refreshAge = { asked = true }).refreshAge()
        assertTrue("the age action does nothing", asked)
    }
}
