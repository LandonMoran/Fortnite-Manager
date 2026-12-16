package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source checks for batch 3 (findings 19-24) that need Android or the network. */
class Audit3Batch3Test {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun core(path: String): String {
        val candidates = listOf(
            File("kotlin-core/$path"),
            File("../kotlin-core/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun a_mode_change_does_not_repeat_the_current_tab_announcement() {
        val shell = source("ui/ShellScreen.kt")
        assertFalse("the tab effect still keys on the live mode", shell.contains("LaunchedEffect(state.shell.tab, playMode)"))
        assertTrue("the tab effect is not keyed on the tab only", shell.contains("LaunchedEffect(state.shell.tab)"))
        assertTrue("there is no separate mode effect", shell.contains("LaunchedEffect(playMode)"))
        assertTrue("the mode effect does not check the selected tab", shell.contains("state.shell.tab == ShellTab.SPRITES"))
        val tabBlock = shell.substringAfter("LaunchedEffect(state.shell.tab)").substringBefore("var lastMode")
        assertTrue("the unusable line is still in the tab effect", tabBlock.contains("TabSpeech.unusable"))
        val modeBlock = shell.substringAfter("LaunchedEffect(playMode)").substringBefore("// And every result")
        assertTrue("the mode effect does not announce only the unusable line", modeBlock.contains("TabSpeech.unusable"))
        assertFalse("the mode effect repeats the tab announcement", modeBlock.contains("TabSpeech.announcement"))
    }

    @Test
    fun the_settings_menu_and_account_screen_can_scroll() {
        val settings = source("ui/SettingsPanels.kt")
        assertTrue("settings import verticalScroll", settings.contains("import androidx.compose.foundation.verticalScroll"))
        assertTrue("settings import rememberScrollState", settings.contains("import androidx.compose.foundation.rememberScrollState"))
        val choice = settings.substringAfter("private fun SettingsChoiceTab(").substringBefore("private fun CountdownSwitch(")
        assertTrue("the settings menu cannot scroll", choice.contains(".verticalScroll(rememberScrollState())"))

        val account = source("ui/AccountPanel.kt")
        assertTrue("account imports verticalScroll", account.contains("import androidx.compose.foundation.verticalScroll"))
        assertTrue("account imports rememberScrollState", account.contains("import androidx.compose.foundation.rememberScrollState"))
        val panel = account.substringAfter("internal fun AccountTab(")
        assertTrue("the account screen cannot scroll", panel.contains(".verticalScroll(rememberScrollState())"))
    }

    @Test
    fun party_reads_and_live_search_retry_once_with_a_fresh_token() {
        val read = core("eosparties/src/main/kotlin/com/fortnitecloudsync/eosparties/LegacyPartyRead.kt")
        assertTrue("no renewal hook", read.contains("private val renewToken: (() -> String?)? = null"))
        assertTrue("no 401-only retry check", read.contains("response.status == 401"))
        val retry = read.substringAfter("if (response.status == 401)").substringBefore("if (response.status == 404)")
        assertFalse("a 403 must not be retried", retry.contains("403"))
        assertTrue("the retry does not use a fresh token", read.contains("fresh != token"))
        assertTrue("the retry does not resend once", read.contains("response = send(url, token)"))

        val party = source("ui/MainViewModelParty.kt")
        assertTrue("a party read site has no renewal", party.split("LegacyPartyRead(").size == party.split("renewToken = { Session.freshEpicToken() }").size)

        val shell = source("ui/MainViewModelShell.kt")
        assertTrue("a shell party read site has no renewal", shell.split("LegacyPartyRead(").size == shell.split("renewToken = { Session.freshEpicToken() }").size)
        val search = shell.substringAfter("fun searchLive()").substringBefore("// The Mode screen's live list")
        assertTrue("live search does not retry only on 401", search.contains("error.response.status != 401"))
        assertFalse("live search retries on 403", search.contains("error.response.status != 403"))
        assertTrue("live search does not get a fresh token", search.contains("val fresh = Session.freshEpicToken()"))
        assertTrue("live search does not send again", search.contains("ModeSearch(DiscoveryTransport(), fresh, account).search(query)"))

        val service = source("service/PartyLinkService.kt")
        assertTrue("the link party read has no renewal", service.split("LegacyPartyRead(").size == service.split("renewToken = { Session.freshEpicToken() }").size)

        val extras = source("ui/PartyExtras.kt")
        assertTrue("accept/decline do not retry with a fresh token", extras.contains("Session.freshEpicToken()") && extras.contains("fun respond("))
    }

    @Test
    fun one_locker_api_keeps_the_renewed_token() {
        val access = source("ui/LockerAccess.kt")
        assertTrue("no atomic holder", access.contains("import java.util.concurrent.atomic.AtomicReference"))
        assertTrue("the holder is not per API object", access.contains("val current = AtomicReference<String?>(bearer)"))
        assertTrue("accessToken does not read the holder", access.contains("accessToken = { current.get() }"))
        assertTrue("renewal does not update the holder", access.contains("current.set(renewed)"))
        assertFalse("the old bearer is still captured", access.contains("accessToken = { bearer }"))
    }

    @Test
    fun choosing_a_style_compares_the_channel_and_the_tag() {
        val vm = source("ui/LockerViewModel.kt")
        assertTrue(
            "styles are rebuilt from the updated group for every channel",
            vm.contains("lockerStyleChoices(record)")
        )
        assertFalse("the old tag-only compare is still there", vm.contains("choice.copy(selected = choice.tag == tag)"))
    }

    @Test
    fun back_returns_from_a_shop_entry_before_leaving_the_app() {
        val shop = source("ui/ShopScreen.kt")
        assertTrue("no BackHandler import", shop.contains("import androidx.activity.compose.BackHandler"))
        assertTrue("no BackHandler for an open offer", shop.contains("BackHandler(enabled = state.openOfferId != null)"))
        val back = shop.substringAfter("BackHandler(enabled = state.openOfferId != null)").substringBefore("if (state.askingBuy) BuyConfirmDialog")
        assertTrue("Back does not close the open offer", back.contains("actions.close()"))
        assertTrue("Back does not close the buy question first", back.contains("actions.cancelBuy()"))
        assertTrue("Back does not close the refund question first", back.contains("actions.cancelRefund()"))
    }
}
