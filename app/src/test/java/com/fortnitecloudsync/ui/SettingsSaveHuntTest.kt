package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SettingsEditorWords
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the three settings-save hunt findings. */
class SettingsSaveHuntTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun sentence(text: String): Boolean =
        text.isNotBlank() && text.first().isUpperCase() && text.trim().last() in ".!?" &&
            !text.contains("  ")

    @Test
    fun open_mode_is_refused_while_a_hidden_editor_or_picker_is_busy() {
        assertTrue("the wait sentence is not a full sentence", sentence(SettingsEditorWords.WAIT_FOR_EDITOR))

        val settings = source("ui/MainViewModelAppSettings.kt")
        val open = settings.substringAfter("fun openMode()")
            .substringBefore("fun setAnnounceStatusOnOpen")
        assertTrue("openMode does not check a busy editor or picker", open.contains("if (_state.value.settingsBusy &&"))
        assertTrue("openMode does not speak the wait sentence", open.contains("speak(SettingsEditorWords.WAIT_FOR_EDITOR)"))
        assertTrue("openMode ignores the close result", open.contains("if (!closeHiddenSettingsEditor())"))
        val refuse = open.indexOf("if (!closeHiddenSettingsEditor())")
        val clear = open.indexOf("baseSettingsBytes = null")
        assertTrue("openMode clears fields before the refusal", refuse in 0 until clear)
        assertTrue(open.contains("originalSettingsBytes = null"))
        assertTrue(open.contains("originalSettingsSha1 = null"))

        val hidden = settings.substringAfter("protected open fun closeHiddenSettingsEditor")
            .substringBefore("/** Home's mode button")
        assertTrue("closeHiddenSettingsEditor does not return Boolean", hidden.contains("(): Boolean"))
        assertTrue("the base close does not refuse a busy editor", hidden.contains("return false"))
        assertTrue("the base close never reports success", hidden.contains("return true"))

        val vm = source("ui/MainViewModelFortniteSettings.kt")
        val override = vm.substringAfter("override fun closeHiddenSettingsEditor")
            .substringBefore("fun closeSettingsEditor(")
        assertTrue("the override does not return Boolean", override.contains("(): Boolean"))
        assertTrue("the override does not forward the close result", override.contains("return closeSettingsEditor()"))
        assertTrue("the override never reports a free editor", override.contains("return true"))

        val close = vm.substringAfter("fun closeSettingsEditor")
            .substringBefore("fun saveSettings(")
        assertTrue("closeSettingsEditor does not return Boolean", close.contains("): Boolean"))
        assertTrue("a busy close does not return false", close.contains("return false"))
        assertTrue("a completed close does not return true", close.contains("return true"))
        assertTrue(close.contains("originalSettingsBytes = null"))
        assertTrue(close.contains("originalSettingsSha1 = null"))

        val pick = vm.substringAfter("fun chooseSettingsFile(")
            .substringBefore("fun rememberLastSettingsFile(")
        assertTrue("opening a new file does not clear the unconfirmed flag", pick.contains("settingsSaveUnconfirmed = false"))

        val home = source("ui/HomeScreen.kt")
        val modeButton = home.substringAfter("onClick = actions.openMode")
            .substringBefore(") { Text(\"Change the mode\") }")
        assertTrue("Change the mode is enabled while loading", modeButton.contains("enabled = !state.settingsBusy"))
    }

    @Test
    fun save_settings_is_single_flight_and_confirm_is_disabled_while_loading() {
        val vm = source("ui/MainViewModelFortniteSettings.kt")
        val save = vm.substringAfter("fun saveSettings(context: Context) {")
            .substringBefore("val gen = sessionGeneration")
        val guard = save.indexOf("if (_state.value.settingsBusy) return")
        val nothing = save.indexOf("SettingsEditorWords.NOTHING_TO_SAVE")
        val before = save.indexOf("SettingsEditorWords.beforeSave()")
        assertTrue("saveSettings has no loading guard", guard >= 0)
        assertTrue("the loading guard is after the nothing-to-save speech", guard < nothing)
        assertTrue("the loading guard is after the save warning", guard < before)

        val screen = source("ui/SettingsScreen.kt")
        val dialog = screen.substringAfter("if (showSaveDialog) {")
            .substringBefore("Scaffold(")
        assertTrue("the save confirm button is enabled while loading", dialog.contains("enabled = !state.settingsBusy"))
    }

    @Test
    fun discard_after_unconfirmed_upload_restores_loaded_base_and_says_the_truth() {
        val vm = source("ui/MainViewModelFortniteSettings.kt")
        val pick = vm.substringAfter("fun chooseSettingsFile(")
            .substringBefore("fun rememberLastSettingsFile(")
        assertTrue("the downloaded bytes are not kept separately", pick.contains("originalSettingsBytes = bytes"))
        assertTrue("the downloaded hash is not kept separately", pick.contains("originalSettingsSha1 = loadedSha1"))

        val discard = vm.substringAfter("fun discardSettings()")
            .substringBefore("override fun closeHiddenSettingsEditor")
        assertTrue("discard loses whether an upload was unconfirmed", discard.contains("val hadUnconfirmedUpload = settingsSaveUnconfirmed"))
        assertTrue("discard leaves the unconfirmed flag set", discard.contains("settingsSaveUnconfirmed = false"))
        assertTrue("discard does not restore the downloaded bytes", discard.contains("baseSettingsBytes = originalSettingsBytes"))
        assertTrue("discard does not restore the downloaded hash", discard.contains("baseSettingsSha1 = originalSettingsSha1"))
        assertTrue("discard does not speak the unconfirmed sentence", discard.contains("DISCARDED_UNCONFIRMED"))
        assertTrue("normal discard no longer says nothing was saved", SettingsEditorWords.DISCARDED.contains("Nothing was saved"))

        val words = SettingsEditorWords.DISCARDED_UNCONFIRMED
        assertTrue(words.contains("draft is back to the downloaded file"))
        assertTrue(words.contains("Epic may still hold the earlier upload"))
        assertTrue(words.contains("open the editor again to check your Epic copy"))
        assertFalse("an upload was taken, so discard must not say nothing was saved", words.contains("Nothing was saved"))
        assertTrue("the unconfirmed discard sentence is not a full sentence", sentence(words))
    }
}
