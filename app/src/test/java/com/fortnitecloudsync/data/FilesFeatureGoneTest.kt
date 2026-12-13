package com.fortnitecloudsync.data

import com.fortnitecloudsync.ui.SettingsVoice
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 2: the app has no Files screen, so the Files feature must not stay in the
 * tree. The dead view model and its dead actions are deleted. The cloud file list
 * itself stays, because the settings editor needs it to find the settings file.
 */
class FilesFeatureGoneTest {

    private val ui = File("src/main/java/com/fortnitecloudsync/ui")

    @Test
    fun there_is_no_files_screen() {
        for (name in listOf("FilesScreen.kt", "FilesSections.kt", "FilesDialogs.kt", "FileRow.kt")) {
            assertFalse("$name is still in the app", File(ui, name).exists())
        }
    }

    @Test
    fun there_is_no_files_view_model() {
        assertFalse(
            "MainViewModelFiles.kt is still in the app",
            File(ui, "MainViewModelFiles.kt").exists()
        )
    }

    @Test
    fun no_file_transfer_action_is_left_behind() {
        val source = File(ui, "MainViewModelShell.kt").readText()
        for (gone in listOf("uploadFiles", "downloadAllFiles", "fun deleteFile(", "fun toggleFilter")) {
            assertFalse("$gone is still offered", source.contains(gone))
        }
    }

    @Test
    fun there_is_no_files_tab() {
        val names = ShellTabs.all.map { it.label.lowercase() }
        assertFalse("a Files tab exists", names.contains("files"))
    }

    @Test
    fun the_cloud_file_list_stays_for_the_settings_editor() {
        val source = File(ui, "MainViewModelShell.kt").readText()
        assertTrue("the settings file list is gone", source.contains("refreshFilesInternal"))
        assertTrue("the app does not read the cloud list", source.contains("cloudRepository.listFiles"))
    }

    @Test
    fun the_settings_rows_have_no_files_row() {
        val rows = SettingsVoice.rows(AppSettings()).map { it.name.lowercase() }
        assertTrue("the rows are empty", rows.isNotEmpty())
        assertFalse("a files row is still offered", rows.any { it.contains("files") })
    }
}
