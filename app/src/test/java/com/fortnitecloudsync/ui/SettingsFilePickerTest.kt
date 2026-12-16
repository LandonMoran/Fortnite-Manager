package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SettingsEditorWords
import com.fortnitecloudsync.data.model.CloudFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The settings file picker: the list he hears, and the rule that nothing opens until he picks.
 *
 * His account holds eight settings files, and the game writes one for each platform. The
 * editor must not choose for him: it lists them, he picks one, and only that file is read
 * and written back.
 */
class SettingsFilePickerTest {

    private fun file(name: String, length: Long, written: String?) = CloudFile(name, length, written)

    private val shared = file("ClientSettings.Sav", 17_865, "2024-03-02T19:15:47.919Z")
    private val xbox = file("ClientSettingsXSX.Sav", 24_632, "2026-12-12T18:49:49.149Z")
    private val android = file("ClientSettingsAndroid.Sav", 17_641, "2026-05-28T06:05:27.764Z")

    private fun rows(files: List<CloudFile>, lastUsed: String? = null) =
        settingsFileRows(files, lastUsed, "ClientSettings.Sav")

    @Test
    fun the_file_he_used_last_is_first_and_is_said_so() {
        val rows = rows(listOf(shared, xbox, android), "ClientSettingsAndroid.Sav")
        assertEquals("ClientSettingsAndroid.Sav", rows.first().name)
        assertTrue(rows.first().lastUsed)
        assertTrue(rows.first().spoken.contains("The file you used last."))
        assertFalse(rows[1].lastUsed)
        assertFalse(rows[1].spoken.contains("The file you used last."))
    }

    @Test
    fun without_a_last_file_the_newest_comes_first() {
        assertEquals(
            listOf("ClientSettingsXSX.Sav", "ClientSettingsAndroid.Sav", "ClientSettings.Sav"),
            rows(listOf(shared, xbox, android)).map { it.name },
        )
    }

    @Test
    fun a_row_says_the_name_the_size_and_the_day_in_words() {
        val line = rows(listOf(xbox)).first().spoken
        assertEquals(
            "ClientSettingsXSX.Sav. 24.1 kilobytes. Written on 12 December 2026.",
            line,
        )
        assertFalse("a raw byte count is spoken", line.contains("24632"))
        assertFalse("a hash is spoken", Regex("[0-9a-f]{16,}").containsMatchIn(line))
    }

    @Test
    fun a_file_with_no_date_says_the_date_is_unknown() {
        val line = settingsFileRowLine(file("ClientSettingsGFNMobile.Sav", 14_721, null), null)
        assertTrue(line.contains("Written at a time Epic did not say"))
    }

    @Test
    fun every_row_is_a_full_sentence() {
        rows(listOf(shared, xbox, android)).forEach { row ->
            assertTrue("not a full sentence: ${row.spoken}", row.spoken.first().isUpperCase())
            assertTrue("not a full sentence: ${row.spoken}", row.spoken.trim().endsWith("."))
            assertFalse("not a full sentence: ${row.spoken}", row.spoken.contains("  "))
        }
    }

    @Test
    fun the_list_is_shown_before_anything_is_opened() {
        val open = openCode()
        assertTrue("the picker is not opened", open.contains("settingsPickerOpen = true"))
        assertTrue("the files are not listed", open.contains("settingsFileChoices = settingsFiles"))
        assertFalse("a file is downloaded before he picks one", open.contains("downloadFile("))
        assertFalse("the editor is opened before he picks one", open.contains("openFortniteSettings("))
        assertTrue("a failed list is not said", open.contains("SettingsEditorWords.LIST_FAILED"))
    }

    @Test
    fun a_failed_fresh_read_keeps_the_cached_settings_list_and_try_again() {
        val open = openCode()
        assertTrue(
            "the cached files from Home are not used",
            open.contains("_state.value.cloudFiles")
        )
        assertTrue(
            "the cached files are not filtered as settings files",
            open.contains("settingsFilesForPicker(_state.value.cloudFiles)")
        )
        assertTrue("the cached list is not put in the picker", open.contains("settingsFileChoices = cachedFiles"))
        assertTrue("the cached list note is missing", open.contains("SettingsEditorWords.CACHED_LIST_NOTE"))
        assertTrue("the cached list failure is spoken", open.contains("speak(com.fortnitecloudsync.data.SettingsEditorWords.CACHED_LIST_NOTE)"))
        assertTrue("the failure reason is not logged", open.contains("failure?.message"))
        assertTrue("the picker is not kept open", open.contains("settingsPickerOpen = true"))
        assertFalse("a file is downloaded from a cached list by itself", open.contains("downloadFile("))
        assertFalse("a file is opened from a cached list by itself", open.contains("openFortniteSettings("))
    }

    @Test
    fun the_picker_shows_a_cached_list_note_and_try_again_with_the_rows() {
        val picker = File("src/main/java/com/fortnitecloudsync/ui/SettingsScreen.kt")
            .readText()
            .substringAfter("private fun SettingsFilePicker(")
            .substringBefore("internal fun settingsSaveName(")
        assertTrue(
            "a non-empty list hides the note",
            picker.contains("rows.isEmpty() || state.settingsPickerNote.isNotBlank()")
        )
        assertTrue("the rows are missing", picker.contains("if (rows.isNotEmpty())"))
        assertTrue("Try again is missing", picker.contains("onClick = onRetryFiles"))
    }

    @Test
    fun a_refused_file_keeps_the_list_and_does_not_open_the_editor() {
        val beforeOpen = pickCode().substringBefore("baseSettingsBytes = bytes")
        assertTrue("the refusal does not name the file", beforeOpen.contains("was not opened."))
        assertTrue("the refusal is not said", beforeOpen.contains("SettingsEditorWords.WRONG_FILE"))
        assertTrue("the refusal does not stop", beforeOpen.contains("return@launchWithSettingsBusy"))
        assertFalse("the editor is marked open", beforeOpen.contains("settingsLoaded = true"))
        assertFalse("the list is closed", beforeOpen.contains("settingsPickerOpen = false"))
    }

    @Test
    fun the_file_he_picked_is_the_file_saved_back_to() {
        assertTrue(pickCode().contains("settingsFileName = file.uniqueFilename"))
        val save = editorCode().substringAfter("fun saveSettings(")
        val flow = flowCode()
        assertTrue(
            "the save does not write the picked file",
            save.contains("_state.value.settingsFileName.ifBlank"),
        )
        assertTrue("the save does not name the file", flow.contains("SettingsEditorWords.savedFrom("))
        assertTrue("the save does not warn first", save.contains("SettingsEditorWords.beforeSave()"))
        assertTrue(
            "the stored hash is not checked",
            flow.contains("SettingsSaveGuard.sha1(bytes)")
        )
    }

    @Test
    fun the_picker_says_how_many_files_it_found() {
        assertTrue(SettingsEditorWords.chooseOne(8).contains("8 settings files"))
        assertTrue(SettingsEditorWords.chooseOne(1).contains("1 settings file"))
        assertTrue(SettingsEditorWords.chooseOne(8).contains("The file you used last is first."))
    }

    private fun editorCode(): String = File(
        "src/main/java/com/fortnitecloudsync/ui/MainViewModelFortniteSettings.kt"
    ).readText()

    private fun flowCode(): String = File(
        "src/main/java/com/fortnitecloudsync/data/SettingsSaveFlow.kt"
    ).readText()

    private fun openCode(): String = editorCode()
        .substringAfter("fun openSettingsEditor(")
        .substringBefore("fun chooseSettingsFile(")

    private fun pickCode(): String = editorCode()
        .substringAfter("fun chooseSettingsFile(")
        .substringBefore("fun rememberLastSettingsFile(")
}
