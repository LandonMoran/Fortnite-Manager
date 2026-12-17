package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source checks for batch 2 (findings 10-18) that need Android or the network. */
class Audit3Batch2Test {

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
    fun float_look_and_turn_rows_get_decimal_metadata() {
        val bridge = source("data/bridge/SettingsBridge.kt")
        assertTrue("no decimal metadata helper", bridge.contains("private fun decimalEntry("))
        assertTrue("turn speed rows have no decimals", bridge.contains("id.startsWith(\"turn/speed:\") -> 1L"))
        assertTrue("look rows do not read their option kind", bridge.contains("SettingsGamepad.LOOK_OPTIONS"))
        assertTrue("float look rows are not mapped to 4 decimals", bridge.contains("\"float\" -> 4L"))
        assertTrue("uint look rows are not mapped to 0 decimals", bridge.contains("\"uint\" -> 0L"))
        assertTrue("decimals are not added to the row", bridge.contains("out[\"decimals\"] = decimals"))
    }

    @Test
    fun closing_or_opening_a_chat_clears_the_unread_count() {
        val vm = source("ui/MainViewModelChat.kt")
        val close = vm.substringAfter("fun closeChat()").substringBefore("fun chatDraft(")
        assertTrue("closing a chat keeps the unread count", close.contains("chatUnread = null"))
        val open = vm.substringAfter("internal fun openChat(").substringBefore("internal fun chatLines(")
        assertTrue("opening a chat keeps the old unread count", open.contains("chatUnread = null"))
        assertTrue("opening a chat does not set loading", open.contains("chatLoading = true"))
    }

    @Test
    fun chat_loading_and_failure_are_not_shown_as_an_empty_chat() {
        val state = source("ui/MainViewModelState.kt")
        for (field in listOf("val chatLoading", "val chatLoaded", "val chatFailed", "val chatFailure")) {
            assertTrue("$field is missing", state.contains(field))
        }
        val sections = source("ui/PartyChatSections.kt")
        assertTrue("no loading sentence", sections.contains("Reading the messages."))
        assertTrue("the old empty line is always shown", sections.contains("state.chatLoading || !state.chatLoaded && !state.chatFailed"))
        assertTrue("Send is not blocked by load state", sections.contains("enabled = canSend"))
        assertTrue("Send label does not change while loading", sections.contains("\"Loading messages\""))
        assertTrue("Send label does not change on failure", sections.contains("\"Chat unavailable\""))
        val vm = source("ui/MainViewModelChat.kt")
        assertTrue("sending is not blocked while loading", vm.contains("if (state.chatLoading || !state.chatLoaded)"))
    }

    @Test
    fun a_conversation_list_failure_keeps_the_messages_and_leaves_unread_unknown() {
        val vm = source("ui/MainViewModelChat.kt")
        val open = vm.substringAfter("internal fun openChat(").substringBefore("internal fun chatLines(")
        val messages = open.indexOf("val messages = tools.chat.messages(id, type)")
        val conversations = open.indexOf("val unread = runCatching {")
        assertTrue("messages are not read first", messages >= 0)
        assertTrue("conversations are not read in their own runCatching", conversations > messages)
        assertTrue("a failed conversation list does not become null unread", open.contains("}.getOrNull()"))
    }

    @Test
    fun the_timeout_notice_uses_its_own_non_ongoing_id() {
        val service = source("service/PartyLinkService.kt")
        val handler = service.substringAfter("private fun handleTimeout()").substringBefore("override fun onDestroy()")
        assertTrue("the timeout handler does not show its own notice", handler.contains("showTimeoutNotice(line)"))
        assertFalse("the timeout handler still posts the ongoing notice", handler.contains("showNotice(line)"))
        assertTrue("no timeout notice id", service.contains("TIMEOUT_NOTIFICATION_ID = 4_103"))
        assertTrue("the timeout notice is still ongoing", service.contains(".setOngoing(ongoing)"))
        assertTrue("the timeout notice is not dismissable", service.contains(".setAutoCancel(!ongoing)"))
        val stop = service.substringAfter("private fun stopAndClear()").substringBefore("private fun showNotice(")
        assertTrue("stopAndClear cancels the timeout notice", !stop.contains("TIMEOUT_NOTIFICATION_ID"))
    }

    @Test
    fun a_silent_saved_check_offers_a_retry_on_the_sign_in_screen() {
        val vm = source("ui/MainViewModel.kt")
        assertTrue("no retry method", vm.contains("fun retrySavedSignIn()"))
        assertTrue("the unreachable check does not offer a retry", vm.contains("savedSignInRetry = canRetry"))
        assertTrue("the timed out check does not offer a retry", vm.contains("savedSignInRetry = saved"))
        val screen = source("ui/LoginScreen.kt")
        assertTrue("the sign-in screen has no retry control", screen.contains("onRetrySavedSignIn"))
        assertTrue("the retry control is not a button", screen.contains("TextButton("))
        val activity = source("MainActivity.kt")
        assertTrue("the activity does not wire the retry", activity.contains("onRetrySavedSignIn = if (state.savedSignInRetry"))
    }

    @Test
    fun the_launch_proof_does_not_wait_for_first_run_key_creation() {
        val keeper = source("data/token/SessionKeeper.kt")
        val branch = keeper.substringAfter("200 -> {").substringBefore("400, 401, 403 ->")
        assertTrue(
            "key creation is not started in the background",
            branch.indexOf("createDeviceKeyInBackground(token, account)") in 0 until
                branch.indexOf("SignInProof.WORKING")
        )
        val worker = keeper
            .substringAfter("private fun createDeviceKeyInBackground")
            .substringBefore("fun forgetDevice")
        assertTrue("key creation is not on a background thread", worker.contains("Thread({"))
        assertTrue("the key thread is not started", worker.contains("worker.start()"))
        assertTrue("the key thread is not a daemon", worker.contains("worker.isDaemon = true"))
        assertTrue("the key worker does not hold the renewal lock", worker.contains("synchronized(renewLock)"))
        assertTrue("the key worker does not re-check the sign-in", worker.contains("if (!hasSignIn()) return@synchronized"))
        assertTrue("the key worker does not re-check the account", worker.contains("saved.accountId != accountId"))
        assertFalse(
            "key creation is still awaited before WORKING",
            branch.contains("if (!account.isNullOrBlank() && !device.hasKey(account)) {\n                    device.ensure(token, account)")
        )
    }

    @Test
    fun the_home_shortcut_uses_one_activity_and_on_new_intent() {
        val activity = source("MainActivity.kt")
        assertTrue("import missing", activity.contains("import androidx.compose.runtime.saveable.rememberSaveable"))
        assertTrue(
            "shortcut request state missing",
            activity.contains("quickSwitchRequest by mutableStateOf(0)")
        )
        assertTrue(
            "the shortcut is not handled in onNewIntent",
            activity.contains("override fun onNewIntent(intent: Intent)")
        )
        assertTrue(
            "quickSwitchHandled is not saved",
            activity.contains("quickSwitchHandled by rememberSaveable { mutableStateOf(0) }")
        )
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        val manifest = candidates.firstOrNull { it.isFile }
        assertTrue("AndroidManifest.xml was not found", manifest != null)
        assertTrue(
            "MainActivity is not singleTop",
            manifest!!.readText().contains("android:launchMode=\"singleTop\"")
        )
    }

    @Test
    fun the_home_fill_switch_is_hidden_in_solo() {
        val home = source("ui/HomeScreen.kt")
        assertTrue(
            "Home still shows Fill in Solo",
            home.contains("state.partyId.isNotBlank() &&")
        )
        assertTrue(
            "Home hides Fill when the team is unknown",
            home.contains("(state.partyTeam.isNullOrBlank() || FillSwitch.visible(state.partyTeam))")
        )
    }
}
