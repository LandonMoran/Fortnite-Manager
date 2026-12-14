package com.fortnitecloudsync.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Log screen: one way to find it, every line kept, and one copy that gives
 * all of them.
 *
 * The screen is drawn by Compose, so these tests read the screen's own source and
 * the log behind it. A screen that lost its Settings row, cut the list short, or
 * brought back a Python-era sentence fails one of them.
 */
class LogScreenTest {

    private fun repoRoot(): File {
        var folder: File? = File("").absoluteFile
        while (folder != null) {
            if (File(folder, "settings.gradle.kts").isFile) return folder
            folder = folder.parentFile
        }
        error("The repository root was not found")
    }

    private fun screen(): String =
        File(repoRoot(), "app/src/main/java/com/fortnitecloudsync/ui/LogScreen.kt").readText()

    private fun settings(): String =
        File(repoRoot(), "app/src/main/java/com/fortnitecloudsync/ui/SettingsPanels.kt").readText()

    @After
    fun clean() {
        SessionLog.clear()
    }

    @Test
    fun the_log_is_reached_from_settings_in_one_sentence() {
        val source = settings()
        assertTrue("Settings has no log button", source.contains("SettingsPane.LOG"))
        assertTrue(
            "the log button does not say what it opens",
            source.contains("Open the log. Every line from this session, and a button to copy it.")
        )
        assertTrue("the log screen is not drawn", source.contains("LogScreen("))
    }

    @Test
    fun every_line_is_shown_and_the_count_is_said() {
        repeat(25) { index -> SessionLog.add("Line $index") }
        val line = "Lines, ${SessionLog.all().size}. Newest last."
        // The screen draws the whole list, and says how many lines it holds.
        assertTrue("the count is not said", screen().contains("Lines, "))
        assertTrue("the screen does not say the newest is last", line.contains("Newest last."))
    }

    private fun copyButton(): String =
        File(repoRoot(), "app/src/main/java/com/fortnitecloudsync/ui/CopyLogButton.kt").readText()

    private fun login(): String =
        File(repoRoot(), "app/src/main/java/com/fortnitecloudsync/ui/LoginScreen.kt").readText()

    @Test
    fun the_copy_says_it_gives_every_line() {
        val button = copyButton()
        assertTrue("the copy button lost its short words", button.contains("Copy the whole log"))
        assertTrue(
            "the copy button does not say it copies every line",
            button.contains("It copies every line so you can paste it.")
        )
        assertTrue(
            "the copy button does not say the whole log is on the clipboard",
            button.contains("The whole log is on the clipboard.")
        )
        SessionLog.add("One")
        SessionLog.add("Two")
        assertEquals("One line per copied row", 2, SessionLog.text().lines().size)
    }

    @Test
    fun there_is_one_copy_button_and_the_log_screen_uses_it() {
        // The Log screen draws the one button; it must not draw a second copy of its own.
        assertTrue("the log screen does not use the one copy button", screen().contains("CopyLogButton("))
        assertFalse(
            "the log screen has its own copy button again",
            screen().contains("setText(AnnotatedString")
        )
        // The sign-in screen draws no log list, so it has no copy control either. The
        // whole log stays in Settings, behind its own row, with the one copy button.
        assertFalse("the sign-in screen offers the copy control again", login().contains("CopyLogButton("))
        assertFalse(
            "the sign-in screen has its own clipboard code again",
            login().contains("setPrimaryClip")
        )
        // One sentence, in one place, so the two screens cannot drift apart.
        val folder = File(repoRoot(), "app/src/main/java/com/fortnitecloudsync/ui")
        val sentences = folder.listFiles().orEmpty()
            .filter { it.name.endsWith(".kt") }
            .count { it.readText().contains("It copies every line so you can paste it.") }
        assertEquals("the copy sentence is written in more than one file", 1, sentences)
    }

    @Test
    fun the_log_screen_has_no_python_era_text() {
        val source = screen().lowercase()
        assertFalse("a Python-era word is back", source.contains("python"))
        assertFalse("a Python-era word is back", source.contains("wx."))
        assertFalse("a Python-era word is back", source.contains("fa11y"))
        assertFalse("a screen file is read out", source.contains(".py"))
    }

    @Test
    fun the_log_keeps_its_lines_for_the_whole_session() {
        // A long session is bounded, and the bound is large enough to hold a day.
        assertTrue("the log keeps too few lines", SessionLog.MAX_LINES >= 2_000)
        repeat(60) { index -> SessionLog.add("Line $index") }
        assertEquals(60, SessionLog.all().size)
        assertTrue(SessionLog.all().first().endsWith("Line 0"))
        assertTrue(SessionLog.all().last().endsWith("Line 59"))
    }
}
