package com.fortnitecloudsync.data

import com.fortnitecloudsync.ui.isSettingsFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The settings editor changes data outside the app, so its words are checked
 * here: the file order, full sentences, and the two warnings said before every save.
 */
class SettingsEditorWordsTest {

    private fun sentence(text: String): Boolean =
        text.isNotBlank() &&
            text.first().isUpperCase() &&
            text.trim().last() in ".!?" &&
            !text.contains("  ")

    @Test
    fun every_settings_file_name_is_known_and_the_switch_file_is_not() {
        assertTrue(isSettingsFileName("ClientSettings.Sav"))
        assertTrue("the service may use another case", isSettingsFileName("CLIENTSETTINGS.SAV"))
        assertTrue(
            "the console file the game writes is a settings file",
            isSettingsFileName("ClientSettingsXSX.Sav")
        )
        assertTrue(isSettingsFileName("ClientSettingsAndroid.Sav"))
        assertFalse(
            "the Switch file has another format and is never written",
            isSettingsFileName("ClientSettingsSwitch.Sav")
        )
        assertFalse(isSettingsFileName(""))
        assertFalse(isSettingsFileName("profile"))
    }

    @Test
    fun every_editor_sentence_is_a_full_sentence() {
        listOf(
            SettingsEditorWords.LOOKING_FOR_ANY,
            SettingsEditorWords.NOT_FOUND_ANY,
            SettingsEditorWords.NONE_READ,
            SettingsEditorWords.PICKER_HINT,
            SettingsEditorWords.chooseOne(8),
            SettingsEditorWords.chooseOne(1),
            SettingsEditorWords.LIST_FAILED,
            SettingsEditorWords.CACHED_LIST_NOTE,
            SettingsEditorWords.NOT_IN_LIST,
            SettingsEditorWords.ONLY_THIS_FILE,
            SettingsEditorWords.WRONG_FILE,
            SettingsEditorWords.openedFrom("ClientSettingsXSX.Sav", 676, 8),
            SettingsEditorWords.savedFrom("ClientSettingsXSX.Sav", 4096),
            SettingsEditorWords.CLOSE_FORTNITE,
            SettingsEditorWords.REPLACES,
            SettingsEditorWords.SAVE_FAILED,
            SettingsEditorWords.beforeSave(),
            SettingsEditorWords.notProven(),
            SettingsEditorWords.saved(4096),
            SettingsEditorWords.change("Anti-Aliasing", "low", "high"),
            SettingsEditorWords.NO_BACKUP,
            SettingsEditorWords.backupAt("ClientSettings-20261213-185703-112b12cb.Sav")
        ).forEach { text ->
            assertTrue("not a full sentence: $text", sentence(text))
        }
    }

    @Test
    fun the_open_promises_a_list_and_a_choice_never_an_automatic_open() {
        val line = SettingsEditorWords.LOOKING_FOR_ANY
        assertTrue(line.contains("Epic cloud storage"))
        assertTrue(line.contains("settings files"))
        assertTrue("must promise a list", line.contains("lists"))
        assertTrue("must promise his choice", line.contains("choose one"))
        assertFalse("must not promise to open a file by itself", line.contains("newest one"))
        assertFalse("must not promise to open a file by itself", line.contains("opens the"))
    }

    @Test
    fun every_picker_sentence_says_he_chooses_and_never_that_a_file_opens_by_itself() {
        listOf(
            SettingsEditorWords.LOOKING_FOR_ANY,
            SettingsEditorWords.PICKER_HINT,
            SettingsEditorWords.chooseOne(8),
            SettingsEditorWords.chooseOne(1),
            SettingsEditorWords.CACHED_LIST_NOTE
        ).forEach { text ->
            assertFalse("promises an automatic open: $text", text.contains("opens the newest"))
            assertFalse("promises an automatic open: $text", text.contains("opens it"))
        }
        assertTrue(SettingsEditorWords.PICKER_HINT.contains("Choose the one to edit"))
        assertTrue(SettingsEditorWords.CACHED_LIST_NOTE.contains("Choose a file to edit"))
        assertTrue(SettingsEditorWords.CACHED_LIST_NOTE.contains("try again"))
        assertTrue(SettingsEditorWords.CACHED_LIST_NOTE.contains("last check"))
    }

    @Test
    fun no_settings_file_at_all_says_so_and_says_nothing_opened() {
        val line = SettingsEditorWords.NOT_FOUND_ANY
        assertTrue(line.contains("No Fortnite settings file"))
        assertTrue("must say nothing opened", line.contains("did not open"))
        assertTrue("must say how to get one", line.contains("Open Fortnite once"))
    }

    @Test
    fun a_name_that_is_not_a_settings_file_never_offers_a_second_path() {
        val line = SettingsEditorWords.ONLY_THIS_FILE
        assertTrue(line.contains("Only a Fortnite settings file"))
        assertTrue(line.contains("no other file"))
    }

    @Test
    fun every_save_says_close_fortnite_and_the_replacement_note() {
        val before = SettingsEditorWords.beforeSave()
        assertTrue(
            "the close-Fortnite warning is missing",
            before.contains("Close Fortnite before you save, or Fortnite writes its own copy over your change.")
        )
        assertTrue("the replacement note is missing", before.contains(SettingsEditorWords.REPLACES))
    }

    @Test
    fun a_file_with_one_setting_says_one_setting_and_not_one_settings() {
        assertEquals(
            "Opened ClientSettings.sav. It holds 1 setting in 1 tab.",
            SettingsEditorWords.openedFrom("ClientSettings.sav", 1, 1)
        )
        assertEquals(
            "Opened ClientSettings.sav. It holds 2 settings in 1 tab.",
            SettingsEditorWords.openedFrom("ClientSettings.sav", 2, 1)
        )
    }

    @Test
    fun a_change_names_the_setting_and_both_values() {
        val line = SettingsEditorWords.change("Show FPS", "on", "off")
        assertEquals("Show FPS. It was on. It is now off.", line)
        assertTrue(sentence(line))
    }

    @Test
    fun a_change_with_no_value_read_says_so_and_never_guesses() {
        val line = SettingsEditorWords.change("Show FPS", "", "")
        assertTrue(line.contains("not read"))
        assertFalse(line.contains("was  was"))
    }

    @Test
    fun an_unproved_save_is_never_called_saved() {
        val line = SettingsEditorWords.notProven()
        assertFalse("an unproved save claimed success", line.contains("Saved."))
        assertTrue(line.contains("not confirmed"))
    }

    @Test
    fun a_proved_save_says_the_size_in_words() {
        assertEquals("Saved. Epic now holds your edited file, 2.0 kilobytes.", SettingsEditorWords.saved(2048))
        assertTrue(SettingsEditorWords.saved(1).contains("1 byte"))
        assertFalse(SettingsEditorWords.saved(4096).contains("4096"))
    }

    @Test
    fun the_editor_opens_only_the_file_he_picks_and_saves_it_back() {
        val source = File(
            "src/main/java/com/fortnitecloudsync/ui/MainViewModelFortniteSettings.kt"
        ).readText()
        val flow = File(
            "src/main/java/com/fortnitecloudsync/data/SettingsSaveFlow.kt"
        ).readText()
        // The doc comment may name the console file as history; only code counts.
        val code = source.lines()
            .filterNot { line ->
                val t = line.trimStart()
                t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
            }
            .joinToString("\n")
        assertTrue("the picker is not opened", code.contains("settingsPickerOpen = true"))
        assertTrue("the picked file is not opened", code.contains("fun chooseSettingsFile("))
        assertTrue(
            "a name that is not a settings file is not refused",
            code.contains("isSettingsFileName(fileName)")
        )
        assertTrue(
            "a file that cannot be read is refused without a word",
            code.contains("SettingsEditorWords.WRONG_FILE")
        )
        assertTrue(
            "the opened file is not remembered for the save",
            code.contains("settingsFileName = file.uniqueFilename")
        )
        assertTrue(
            "the save does not write the file that was read",
            code.contains("_state.value.settingsFileName.ifBlank")
        )
        assertTrue("the save warns first", code.contains("SettingsEditorWords.beforeSave()"))
        assertTrue(
            "the read-back is not checked",
            flow.contains("SettingsSaveGuard.notProven(")
        )
        assertTrue(
            "the stored hash is not compared with the bytes sent",
            flow.contains("SettingsSaveGuard.sha1(bytes)")
        )
        assertFalse("a console file is hard-coded again", code.contains("ClientSettingsXSX"))
    }

    @Test
    fun a_failed_save_says_nothing_in_his_account_changed() {
        val line = SettingsEditorWords.SAVE_FAILED
        assertTrue(line.contains("nothing in your Epic account was changed"))
        assertTrue(line.contains("still here"))
    }
}
