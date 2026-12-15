package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SettingsEditorWords
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every event in the settings editor speaks.
 *
 * Before this, opening, changing, discarding and closing only wrote a log line,
 * so a blind player heard nothing at all: no "opened", no "that did not change",
 * no "discarded". Each test here fails on the silent version.
 */
class SettingsEditorSpeechTest {

    private val source: String = File(
        "src/main/java/com/fortnitecloudsync/ui/MainViewModelFortniteSettings.kt"
    ).readText()

    private val flow: String = File(
        "src/main/java/com/fortnitecloudsync/data/SettingsSaveFlow.kt"
    ).readText()

    private fun sentence(text: String): Boolean =
        text.isNotBlank() && text.first().isUpperCase() && text.trim().last() in ".!?" &&
            !text.contains("  ")

    @Test
    fun opening_says_the_file_and_how_much_it_read() {
        val line = SettingsEditorWords.opened(412, 9)
        assertTrue(line.contains("Opened ClientSettings.sav"))
        assertTrue(line.contains("412 settings"))
        assertTrue(line.contains("9 tabs"))
        assertTrue(sentence(line))
        assertTrue("the open is not spoken", source.contains("SettingsEditorWords.opened"))
    }

    @Test
    fun opening_with_one_tab_says_one_tab() {
        assertTrue(SettingsEditorWords.opened(3, 1).contains("1 tab."))
        assertFalse(SettingsEditorWords.opened(3, 1).contains("1 tabs"))
    }

    @Test
    fun every_open_failure_speaks() {
        assertTrue(source.contains("SettingsEditorWords.OPEN_NOT_SIGNED_IN"))
        assertTrue(source.contains("SettingsEditorWords.OPEN_DOWNLOAD_FAILED"))
        assertTrue(source.contains("SettingsEditorWords.OPEN_FAILED"))
        assertTrue(source.contains("SettingsEditorWords.WRONG_FILE"))
        listOf(
            SettingsEditorWords.OPEN_NOT_SIGNED_IN,
            SettingsEditorWords.OPEN_DOWNLOAD_FAILED,
            SettingsEditorWords.OPEN_FAILED,
            SettingsEditorWords.WRONG_FILE
        ).forEach { assertTrue("not a full sentence: $it", sentence(it)) }
    }

    @Test
    fun a_change_that_did_not_happen_says_so() {
        assertTrue(source.contains("SettingsEditorWords.NOT_CHANGED"))
        assertTrue(sentence(SettingsEditorWords.NOT_CHANGED))
        assertTrue(SettingsEditorWords.NOT_CHANGED.contains("did not change"))
    }

    @Test
    fun discarding_says_nothing_was_saved() {
        assertTrue(source.contains("SettingsEditorWords.DISCARDED"))
        assertTrue(source.contains("SettingsEditorWords.DISCARD_FAILED"))
        assertTrue(SettingsEditorWords.DISCARDED.contains("Nothing was saved"))
        assertTrue(sentence(SettingsEditorWords.DISCARDED))
        assertTrue(sentence(SettingsEditorWords.DISCARD_FAILED))
    }

    @Test
    fun closing_with_unsaved_changes_says_they_were_not_saved() {
        assertTrue(source.contains("SettingsEditorWords.CLOSED_UNSAVED"))
        assertTrue(SettingsEditorWords.CLOSED_UNSAVED.contains("were not saved"))
        assertTrue(sentence(SettingsEditorWords.CLOSED_UNSAVED))
        // A close after a proved save must not warn.
        assertTrue(
            "the close after a save still warns",
            source.contains("closeSettingsEditor(afterSave = true)")
        )
    }

    @Test
    fun a_save_with_nothing_changed_says_there_is_nothing_to_save() {
        assertTrue(source.contains("SettingsEditorWords.NOTHING_TO_SAVE"))
        assertTrue(sentence(SettingsEditorWords.NOTHING_TO_SAVE))
    }

    @Test
    fun a_file_that_could_not_be_built_says_nothing_was_saved() {
        assertTrue(flow.contains("SettingsEditorWords.BUILD_FAILED"))
        assertTrue(SettingsEditorWords.BUILD_FAILED.contains("nothing was saved"))
        assertTrue(sentence(SettingsEditorWords.BUILD_FAILED))
    }

    @Test
    fun every_event_sentence_is_a_full_sentence() {
        listOf(
            SettingsEditorWords.opened(12, 3),
            SettingsEditorWords.opened(0, 0),
            SettingsEditorWords.NOT_CHANGED,
            SettingsEditorWords.DISCARDED,
            SettingsEditorWords.DISCARD_FAILED,
            SettingsEditorWords.CLOSED_UNSAVED,
            SettingsEditorWords.NOTHING_TO_SAVE,
            SettingsEditorWords.BUILD_FAILED
        ).forEach { assertTrue("not a full sentence: $it", sentence(it)) }
    }

    @Test
    fun no_event_sentence_speaks_a_code_or_an_id() {
        listOf(
            SettingsEditorWords.NOT_CHANGED,
            SettingsEditorWords.DISCARDED,
            SettingsEditorWords.DISCARD_FAILED,
            SettingsEditorWords.CLOSED_UNSAVED,
            SettingsEditorWords.NOTHING_TO_SAVE,
            SettingsEditorWords.BUILD_FAILED,
            SettingsEditorWords.opened(12, 3)
        ).forEach { line ->
            assertFalse("a code is spoken: $line", Regex("\\d{3,}|[0-9a-f]{16,}").containsMatchIn(line))
        }
    }
}
