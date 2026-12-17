package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.ChangeStep
import com.fortnitecloudsync.data.ChangeTarget
import com.fortnitecloudsync.data.SearchRow
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.SignInWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the five Audit 11 faults. */
class Audit11FixesTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun resuming_on_the_party_tab_always_refreshes_and_announces() {
        val party = source("ui/MainViewModelParty.kt")
        val resumed = party.substringAfter("fun shellResumed()").substringBefore("fun shellPaused()")
        assertTrue(
            "resuming the Party tab does not announce the refresh",
            resumed.contains("refreshParty(announce = true)")
        )
        assertFalse(
            "a loaded party still skips the resume refresh",
            resumed.contains("if (!_state.value.partyLoaded)")
        )
    }

    @Test
    fun an_unknown_fill_without_a_visible_home_switch_asks_fill_instead_of_dead_ending() {
        val shell = source("ui/MainViewModelShell.kt")
        val change = shell.substringAfter("val chosenFill = if (pending.hasFillStep) {")
            .substringBefore("// A privacy write")
        assertTrue(
            "runChange still refuses without a visible Fill switch",
            change.contains("if (!fillControlVisible(_state.value)) {")
        )
        assertTrue("runChange does not reopen the Fill question", change.contains("askFill(pending)"))
        assertTrue("runChange does not say why the Fill question opened", change.contains("FillForChange.ASK"))
        assertTrue(
            "runChange must point to Home only in the visible-switch branch",
            Regex("""(?s)if \(!fillControlVisible\(_state\.value\)\) \{.*?speak\(FillForChange\.ASK\).*?\} else \{\s+speak\(FillForChange\.MISSING\)""")
                .containsMatchIn(change)
        )

        val keep = shell.substringAfter("fun keepFill()").substringBefore("fun choosePrivacy")
        assertTrue(
            "keepFill does not explain that both answers stay available in the question",
            keep.contains("FillForChange.CHOOSE")
        )
        assertFalse(
            "keepFill still points to the Home switch instead of the question",
            keep.contains("FillForChange.MISSING")
        )

        val facts = source("ui/MainViewModelShellPartyFacts.kt")
        assertTrue("the Home switch visibility check is missing", facts.contains("internal fun fillControlVisible(state: AppState)"))
        assertFalse(
            "the no-switch refuse sentence points to Home",
            FillForChange.CHOOSE.contains("on Home")
        )
        assertTrue(FillForChange.CHOOSE.contains("Choose Fill on or off"))
        assertTrue(FillForChange.ASK.contains("Choose Fill on or off"))
    }

    @Test
    fun a_reopened_fill_question_keeps_the_shortcut_and_sends_without_privacy() {
        val target = ChangeTarget.row(
            SearchRow("playlist_nobuildbr_squad", "Zero Build", teamSize = 4)
        )
        val pending = ShellState().choose(target).startChange("duo").pendingChange!!
        val asked = ShellState().choose(target).askFill(pending)
        assertEquals(ChangeStep.FILL, asked.pendingChange?.step)
        assertTrue("the shortcut's Fill answer must not ask privacy too", asked.pendingChange?.fillOnly == true)
        assertEquals(target, asked.pendingChange?.target)
        assertEquals("duo", asked.pendingChange?.teamKey)

        val shell = source("ui/MainViewModelShell.kt")
        val choose = shell.substringAfter("fun chooseFill(fill: Fill)").substringBefore("fun keepFill()")
        assertTrue("chooseFill ignores fillOnly", choose.contains("if (pending.fillOnly)"))
        assertTrue("chooseFill does not send the shortcut change after Fill", choose.contains("runChange(answered, privacy = null)"))
    }

    @Test
    fun forget_this_device_failure_says_the_key_is_still_on_the_phone() {
        val auth = source("ui/MainViewModelAuth.kt")
        val forget = auth.substringAfter("fun forgetDevice()").substringBefore("private var signOutKeepMessage")
        assertTrue(
            "a failed forget must pass the true failure sentence to logout",
            forget.contains("logout(keepMessage = sentence)") &&
                forget.contains("SignInWords.forgetDeviceFailure(")
        )
        assertFalse(
            "a failed forget must not call logout with no message",
            Regex("""logout\(\)""").containsMatchIn(forget)
        )
        assertFalse(
            "the backwards comment still claims the key was removed",
            forget.contains("The key was removed, but the saved sign-in could not be cleared")
        )
        assertTrue(
            "the failure sentence must say the key was not removed",
            SignInWords.DEVICE_KEY_NOT_REMOVED.contains("not be removed")
        )
        assertTrue(
            "the failure sentence must say the key is still on this phone",
            SignInWords.DEVICE_KEY_NOT_REMOVED.contains("still on this phone")
        )
    }

    @Test
    fun settings_editor_actions_drop_their_result_after_sign_out() {
        val vm = source("ui/MainViewModelFortniteSettings.kt")
        for (name in listOf("chooseSettingsFile", "applySetting", "discardSettings")) {
            val body = vm.substringAfter("fun $name(").substringBefore("\n    fun ")
            assertTrue("$name does not capture the session generation", body.contains("val gen = sessionGeneration"))
            assertTrue(
                "$name does not check the session generation",
                body.contains("if (gen != sessionGeneration) return@launchWithSettingsBusy")
            )
        }
        val choose = vm.substringAfter("fun chooseSettingsFile(")
            .substringBefore("fun rememberLastSettingsFile(")
        assertTrue(
            "chooseSettingsFile checks the generation after the download",
            choose.contains("val download = cloudRepository.downloadFile")
        )
        assertTrue(
            "chooseSettingsFile can still open the old backend draft",
            choose.contains("if (gen != sessionGeneration) null else AppBackend.openFortniteSettings(bytes)")
        )
        assertTrue(
            "chooseSettingsFile does not close a draft opened after sign-out",
            choose.contains("runCatching { AppBackend.closeFortniteSettings() }")
        )
    }

    @Test
    fun sprites_tokens_are_tied_to_the_session_and_account() {
        val service = File(
            "../kotlin-core/sprites/src/main/kotlin/com/fortnitecloudsync/sprites/SpritesService.kt"
        )
        val text = listOf(
            service,
            File("kotlin-core/sprites/src/main/kotlin/com/fortnitecloudsync/sprites/SpritesService.kt")
        ).first { it.isFile }.readText()
        assertTrue(
            "the inventory read does not tie the token to the account",
            text.contains("token.valid(epicAccessToken, accountId, isCurrent)")
        )
        val vm = source("ui/SpritesViewModel.kt")
        val refresh = vm.substringAfter("fun refresh()").substringBefore("private fun present")
        assertTrue(
            "Sprites reads the token and account separately",
            refresh.contains("Session.epicToken() to Session.accountId()")
        )
        assertTrue("Sprites does not pass the paired account", refresh.contains("service.read(epic, account)"))
    }
}
