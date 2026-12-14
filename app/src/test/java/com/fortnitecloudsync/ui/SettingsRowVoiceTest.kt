package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.Wording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * No Settings row may look editable and do nothing, and no row may leave him
 * guessing: every row says either what changes it or that it is read only.
 */
class SettingsRowVoiceTest {

    private val changes = listOf(
        "Double tap to",
        "Turn it on or off with the switch below.",
        "Choose one of the choices below to change it."
    )

    @Test
    fun every_row_says_what_changes_it_or_that_it_is_read_only() {
        val rows = SettingsVoice.rows(AppSettings())
        assertEquals(
            listOf(
                "Say the status line when the app opens. On. " +
                    "Turn it on or off with the switch below.",
                "Search result detail. Name, team size and players. " +
                    "Choose one of the choices below to change it.",
                "Results per page. 10. Choose one of the choices below to change it.",
                "Ask before switching mode. Off. Turn it on or off with the switch below.",
                "Tell me when someone joins, leaves or gets ready in my party. On. " +
                    "Turn it on or off with the switch below.",
                "Confirm a switch with a short vibration. Off. " +
                    "Turn it on or off with the switch below.",
                "Keep the party link on when the app is away. On. " +
                    "Turn it on or off with the switch below.",
                "Wording. Short lines. Choose one of the choices below to change it.",
                "TalkBack voice and speed. Changed in Android's TalkBack settings, " +
                    "not in this app. Read only."
            ),
            rows.map { it.spoken }
        )
        for (row in rows) {
            val saysChange = changes.any { row.spoken.contains(it) }
            val saysReadOnly = row.spoken.endsWith(SettingsVoice.READ_ONLY)
            assertFalse(
                "a row claims to change and is read only: '${row.spoken}'",
                saysChange && saysReadOnly
            )
        }
    }

    @Test
    fun a_row_that_changes_says_the_control_that_changes_it() {
        val row = SettingsVoice.rows(AppSettings()).first { it.name == "Ask before switching mode" }
        assertTrue(row.editable)
        assertTrue(row.spoken.contains("Turn it on or off with the switch below."))
        assertFalse(row.spoken.contains(SettingsVoice.READ_ONLY))
    }

    @Test
    fun a_row_that_only_reports_says_read_only() {
        val row = SettingsVoice.rows(AppSettings()).first { it.name == "TalkBack voice and speed" }
        assertFalse(row.editable)
        assertTrue(row.spoken.endsWith(SettingsVoice.READ_ONLY))
        assertTrue(SettingsVoice.readOnly("A note.").endsWith(SettingsVoice.READ_ONLY))
    }

    @Test
    fun the_value_of_a_row_is_in_its_sentence() {
        val settings = AppSettings(
            announceStatusOnOpen = false,
            resultDetail = ResultDetail.NAME_ONLY,
            askBeforeSwitch = true,
            wording = Wording.FRIENDLY
        )
        val rows = SettingsVoice.rows(settings).associateBy { it.name }
        assertTrue(rows.getValue("Say the status line when the app opens").spoken.contains("Off."))
        assertTrue(rows.getValue("Search result detail").spoken.contains(ResultDetail.NAME_ONLY.spoken))
        assertTrue(rows.getValue("Ask before switching mode").spoken.contains("On."))
        assertTrue(rows.getValue("Wording").spoken.contains(Wording.FRIENDLY.label))
    }

    @Test
    fun the_dead_files_feature_is_gone() {
        // There is no Files tab, so neither the screen nor its view model stays.
        val ui = File("src/main/java/com/fortnitecloudsync/ui")
        for (name in listOf(
            "FilesScreen.kt",
            "FilesSections.kt",
            "FilesDialogs.kt",
            "FileRow.kt",
            "MainViewModelFiles.kt"
        )) {
            assertFalse("$name is still in the app", File(ui, name).exists())
        }
        // The cloud file list stays: the settings editor needs it.
        assertTrue(
            File(ui, "MainViewModelShell.kt").readText().contains("refreshFilesInternal")
        )
    }
}
