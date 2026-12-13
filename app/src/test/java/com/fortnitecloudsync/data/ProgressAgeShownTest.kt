package com.fortnitecloudsync.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 7: old progress numbers carry their age. The age is ready in the view
 * model, so the progress screen must draw it too, or he never hears it.
 */
class ProgressAgeShownTest {

    @Test
    fun the_progress_screen_shows_when_the_numbers_were_read() {
        val source = File("src/main/java/com/fortnitecloudsync/ui/ProgressScreen.kt").readText()
        assertTrue("the age line is not drawn", source.contains("StatLine(state.ageText)"))
    }
}
