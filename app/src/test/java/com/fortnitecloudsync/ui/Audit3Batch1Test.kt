package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source checks for the must-fix flows that need Android and the network. */
class Audit3Batch1Test {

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
    fun the_web_sign_in_screen_closes_when_the_account_is_signed_in() {
        val activity = source("MainActivity.kt")
        assertTrue(
            "showWebLogin is not cleared on sign-in",
            activity.contains("if (state.isAuthenticated) showWebLogin = false")
        )
    }

    @Test
    fun the_picker_blocks_back_and_rows_while_a_file_loads() {
        val screen = source("ui/SettingsScreen.kt")
        val picker = screen
            .substringAfter("private fun SettingsFilePicker(")
            .substringBefore("internal fun settingsSaveName(")
        assertFalse(
            "the picker Back button is still disabled while loading",
            picker.contains("IconButton(onClick = onBack, enabled = !state.isLoading)")
        )
        assertTrue("the picker Back button cancels the pending pick", picker.contains("IconButton(onClick = onBack)"))
        assertTrue("the picker rows are enabled while loading", picker.contains("enabled = !state.isLoading"))

        val vm = source("ui/MainViewModelFortniteSettings.kt")
        val pick = vm.substringAfter("fun chooseSettingsFile(").substringBefore("fun rememberLastSettingsFile(")
        assertTrue("a stale pick is not rejected", pick.contains("request != settingsPickRequest"))
        val close = vm.substringAfter("fun closeSettingsEditor(").substringBefore("fun saveSettings(")
        assertTrue("closing does not invalidate a pending pick", close.contains("settingsPickRequest += 1"))

        val activity = source("MainActivity.kt")
        assertTrue("the system Back guard ignores picker loading", activity.contains("state.settingsLoaded || state.settingsPickerOpen"))
        assertTrue(
            "Back is ignored instead of closing the app while saving",
            activity.contains("if (!settingsSaving) viewModel.closeSettingsEditor()")
        )
    }

    @Test
    fun the_locker_builds_one_owned_list_from_all_three_sources() {
        val vm = source("ui/LockerViewModel.kt")
        assertFalse("the locker still counts only the catalogue", vm.contains("cosmetics?.size ?: cachedItemIds.size"))
        assertTrue(vm.contains("lockerOwnedIds(cosmetics, profile, cachedItemIds).size"))
        assertTrue(vm.contains("val owned = lockerOwnedIds(cosmetics, profile, cachedItemIds)"))
        assertTrue(vm.contains("val ids = lockerOwnedIds(cosmetics, profile, cachedItemIds)"))
    }

    @Test
    fun a_failed_settings_write_is_put_back_for_a_retry() {
        val store = source("data/SettingsDataStore.kt")
        assertTrue("the failed batch is not put back", store.contains("pending.addAll(0, batch)"))
        assertTrue("a failed write retries in a tight loop", store.contains("delay(WRITE_RETRY_MS)"))
    }

    @Test
    fun a_failed_friend_read_clears_the_old_account_rows() {
        val extras = source("ui/PartyExtras.kt")
        assertTrue("the reset method is missing", extras.contains("fun reset()"))
        val open = extras.substringAfter("fun openList()").substringBefore("private fun readList(")
        assertTrue("a failed friend read keeps the old list", open.contains("all = emptyList()") && open.contains("found = emptyList()"))
        val activity = source("MainActivity.kt")
        assertTrue("the friend model is not reset on account change", activity.contains("partyExtrasViewModel.reset()"))
    }

    @Test
    fun logout_resets_presence_and_clears_the_log() {
        val auth = source("ui/MainViewModelAuth.kt")
        val logout = auth.substringAfter("fun logout()")
        assertTrue("presence is not reset on sign-out", logout.contains("PresenceController.reset()"))
        assertTrue("the log is not cleared on sign-out", logout.contains("SessionLog.clear()"))
        assertTrue(
            "the clear must come before the sign-out line",
            logout.indexOf("SessionLog.clear()") in 0 until logout.indexOf("SessionLog.add(\"Signed out.\")")
        )
        assertFalse("the raw Epic success message with the account id is still logged", auth.contains("log(message)"))
        assertTrue(auth.contains("log(\"Sign-in successful.\")"))

        val presence = source("data/PresenceController.kt")
        val reset = presence.substringAfter("fun reset()").substringBefore("fun refresh()")
        assertTrue(reset.contains("stopPolling()"))
        assertTrue(reset.contains("countdown.reset()"))
        assertTrue(reset.contains("authCache.clear()"))
        assertTrue(presence.contains("fun current(): Boolean = generation.get() == gen"))
    }

    @Test
    fun a_shop_refresh_failure_uses_the_clearing_helper() {
        val vm = source("ui/ShopViewModel.kt")
        assertTrue(vm.contains("afterCatalogFailure()"))
        assertFalse("a failed refresh leaves old rows", vm.contains("_state.value = _state.value.copy(busy = false, loadFailed = true)"))
    }

    @Test
    fun every_privacy_write_reads_the_other_permission_fresh() {
        val party = source("ui/MainViewModelParty.kt")
        assertFalse("the cached invite permission is still sent", party.contains("invitePermission ?: readInvitePermission(account)"))
        assertTrue(party.contains("val invite = readInvitePermission(account)"))
        assertFalse("the cached joinability is still sent", party.contains("_state.value.joinability ?: readJoinability(account)"))
        assertTrue(party.contains("val join = readJoinability(account)"))

        val shell = source("ui/MainViewModelShell.kt")
        assertFalse("the mode-change privacy write still uses the cached invite permission", shell.contains("invitePermission ?: readInvitePermission"))
        val privacy = shell.substringAfter("val invite = if (privacy != null)").substringBefore("if (privacy != null && invite == null)")
        assertTrue(privacy.contains("readInvitePermission(account.orEmpty())"))
    }
}
