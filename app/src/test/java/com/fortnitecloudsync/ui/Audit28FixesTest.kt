package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Focused checks for Audit 28 findings 1, 2, 3, 4, 7, 8, 9, 13 and 14. */
class Audit28FixesTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun repoFile(path: String): File? =
        listOf(File("../$path"), File(path)).firstOrNull { it.isFile }

    private fun setting(
        kind: String,
        value: String,
        display: String = "",
        choices: List<SettingChoice> = emptyList()
    ) = FortniteSetting(
        id = "Mouse and Keyboard/FPSMultiplier",
        section = "Mouse and Keyboard",
        key = "FPSMultiplier",
        label = "First Person Mode",
        description = "",
        showDescription = false,
        kind = kind,
        value = value,
        display = display,
        choices = choices,
        gameDefault = null,
        min = 0.0,
        max = 0.0,
        step = 1.0,
        decimals = 0,
        changed = false
    )

    @Test
    fun finding_1_static_shortcut_is_gone_and_pinned_shortcut_stays() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml")?.readText().orEmpty()
        assertTrue("the launch activity is missing", manifest.contains("MainActivity"))
        assertFalse("static shortcut meta-data is still declared", manifest.contains("android.app.shortcuts"))
        assertFalse("static shortcut resource is still declared", manifest.contains("@xml/shortcuts"))
        assertTrue(
            "shortcuts.xml must be deleted",
            repoFile("app/src/main/res/xml/shortcuts.xml") == null
        )
        val activity = source("MainActivity.kt")
        assertTrue(
            "the runtime pinned shortcut is gone",
            activity.contains("ShortcutManagerCompat.requestPinShortcut")
        )
    }

    @Test
    fun finding_2_reload_switch_loads_the_live_list_before_resolving() {
        val shell = source("ui/MainViewModelShell.kt")
        val launch = shell
            .substringAfter("internal fun launchSwitch")
            .substringBefore("private fun launchResolvedSwitch")
        assertTrue("the cold-start rows check is missing", launch.contains("BattleRoyale.rows.isEmpty()"))
        assertTrue("Reload codes are not recognised", launch.contains("BattleRoyale.isReloadCode(code)"))
        assertTrue("the live list is not read on IO", launch.contains("withContext(Dispatchers.IO)"))
        assertTrue(
            "ModeFeed is not loaded once",
            launch.contains("ModeFeed(tokenProvider = { Session.epicToken() }).load()")
        )
        assertTrue(
            "the saved code is not resolved after the read",
            launch.contains("BattleRoyale.currentReloadCode(code)")
        )
        assertTrue(
            "an unresolved Reload code does not speak its sentence",
            launch.contains("speak(RELOAD_MAP_NOT_RESOLVED)")
        )
        assertTrue("a resolved switch is awaited before returning", launch.contains("return@launch"))
        assertTrue("the unresolved switch does not stop before sending", launch.contains("return\n"))
        assertTrue("the sentence does not say nothing was sent", RELOAD_MAP_NOT_RESOLVED.contains("nothing was sent"))
        assertTrue("the sentence is not complete", RELOAD_MAP_NOT_RESOLVED.endsWith("."))
    }

    @Test
    fun finding_3_keybind_dialog_uses_the_display_name() {
        val rows = source("ui/SettingsScreenRows.kt")
        assertTrue(
            "the keybind row does not use display",
            rows.contains("setting.kind == \"keybind\" && setting.display.isNotBlank() -> setting.display")
        )
        val dialogs = source("ui/SettingsChoiceDialogs.kt")
        val textDialog = dialogs.substringAfter("internal fun TextSettingDialog")
        assertTrue("the keybind dialog does not use display", textDialog.contains("setting.display"))
    }

    @Test
    fun finding_4_blank_number_or_text_value_is_said_as_game_default() {
        assertEquals("Game default", spokenSettingValue(setting("number", ""), ""))
        assertEquals("Game default", spokenSettingValue(setting("text", ""), ""))
        assertEquals("5", spokenSettingValue(setting("number", "5"), "5"))
        val choice = setting(
            "choice",
            "Off",
            choices = listOf(
                SettingChoice("On", "On"),
                SettingChoice("Off", "Off")
            )
        )
        assertEquals("Off", spokenSettingValue(choice, "Off"))
    }

    @Test
    fun finding_7_shop_list_back_returns_home() {
        val shell = source("ui/ShellScreen.kt")
        assertTrue("there is no Back handler on the shell", shell.contains("BackHandler("))
        val back = shell.substringAfter("BackHandler(").substringBefore("Column(modifier = Modifier.fillMaxSize())")
        assertTrue(
            "Back on the Shop list is not enabled",
            back.contains("state.shell.tab == ShellTab.SHOP && shop.openOfferId == null")
        )
        assertTrue("Back on the Shop list does not return Home", back.contains("actions.selectTab(ShellTab.HOME)"))
        val shop = source("ui/ShopScreen.kt")
        assertTrue("an open offer no longer closes on Back", shop.contains("BackHandler(enabled = state.openOfferId != null)"))
    }

    @Test
    fun finding_8_chat_message_count_is_singular_for_one() {
        assertEquals("1 message", chatMessageCount(1))
        assertEquals("0 messages", chatMessageCount(0))
        assertEquals("2 messages", chatMessageCount(2))
        val sections = source("ui/PartyChatSections.kt")
        assertTrue("the chat line does not use the count helper", sections.contains("chatMessageCount(state.chatMessages.size)"))
    }

    @Test
    fun finding_9_unarchive_count_is_singular_for_one() {
        assertEquals("Unarchive all 1 archived item", unarchiveAllLabel(1))
        assertEquals("Unarchive all 3 archived items", unarchiveAllLabel(3))
        assertEquals("Unarchiving 1 archived item now.", lockerUnarchivingSentence(1))
        assertEquals("Unarchiving 4 archived items now.", lockerUnarchivingSentence(4))
    }

    @Test
    fun finding_13_shortcut_failure_is_spoken_and_label_matches() {
        val panel = source("ui/AccountPanel.kt")
        assertTrue(
            "the shortcut label is wrong",
            panel.contains("Add a home screen shortcut. Opening it switches your party to your saved mode.")
        )
        val activity = source("MainActivity.kt")
        assertTrue("the shortcut request does not return a result", activity.contains("private fun addHomeScreenShortcut(): Boolean"))
        assertTrue("the shortcut result is not read", activity.contains("return pinned.getOrDefault(false)"))
        assertTrue("the shortcut failure is not checked", activity.contains("if (!addHomeScreenShortcut())"))
        val branch = activity
            .substringAfter("if (!addHomeScreenShortcut())")
            .substringBefore("},")
        assertTrue("a failed shortcut says nothing", branch.contains("viewModel.speak("))
        assertNotNull("the failure sentence is missing", Regex("\"[^\\\"]*shortcut[^\\\"]*not added[^\\\"]*\"").find(branch))
    }

    @Test
    fun finding_14_file_list_failure_uses_the_real_sign_in_sentence() {
        val open = source("ui/MainViewModelFortniteSettings.kt")
            .substringAfter("fun openSettingsEditor(")
            .substringBefore("fun chooseSettingsFile(")
        val failure = open.substringAfter("val all = listed.getOrNull()?.first")
        assertTrue(
            "a refused list does not use downloadFailureSentence",
            failure.contains("downloadFailureSentence(failure)")
        )
        assertTrue(
            "a dead saved sign-in does not use lastFailureSentence",
            failure.contains("Session.lastFailureSentence()")
        )
        val reasonAt = failure.indexOf("downloadFailureSentence(")
        val sessionAt = failure.indexOf("Session.lastFailureSentence()")
        val genericAt = failure.indexOf("SettingsEditorWords.LIST_FAILED")
        assertTrue("the refusal sentence is not before LIST_FAILED", reasonAt >= 0 && genericAt > reasonAt)
        assertTrue("the sign-in sentence is not before LIST_FAILED", sessionAt >= 0 && genericAt > sessionAt)
        assertTrue(
            "the real failure sentence is not spoken",
            failure.substringBefore("SettingsEditorWords.LIST_FAILED").contains("speak(reason)")
        )
    }
}
