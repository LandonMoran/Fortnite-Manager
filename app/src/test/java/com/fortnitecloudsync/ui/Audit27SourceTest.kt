package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source checks for Audit 27 findings in the Android app. */
class Audit27SourceTest {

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
    fun finding_1_countdown_speech_waits_for_the_stored_setting() {
        val setting = source("data/CountdownSetting.kt")
        assertTrue(
            "countdown starts on before the saved switch is read",
            setting.contains("var enabled: Boolean = false")
        )
        assertFalse(
            "countdown still starts true before attach",
            setting.contains("var enabled: Boolean = true")
        )
        val shell = source("ui/ShellScreen.kt")
        val announce = shell
            .substringAfter("LaunchedEffect(presence.countdownId)")
            .substringBefore("state.shell.choosingTarget")
        assertTrue(
            "the countdown announcement ignores the saved switch",
            announce.contains("CountdownSetting.enabled")
        )
        val presence = source("data/PresenceController.kt")
        assertTrue(
            "presence still gates on the saved switch",
            presence.contains("line.takeIf { CountdownSetting.enabled }")
        )
    }

    @Test
    fun finding_2_saved_mode_keeps_the_canonical_spoken_name() {
        val shell = source("ui/MainViewModelShell.kt")
        val run = shell
            .substringAfter("internal fun runChange")
            .substringBefore("private fun readBackNow")
        val save = run
            .substringAfter("val code = target.code")
            .substringBefore("_state.value = _state.value.copy(usualMode = usual")
        assertTrue("saved usual mode does not use modeName", save.contains("name = modeName"))
        assertFalse("saved usual mode still uses the search row title", save.contains("name = target.name"))
    }

    @Test
    fun finding_3_saved_fill_keeps_the_fill_that_was_sent() {
        val shell = source("ui/MainViewModelShell.kt")
        val run = shell
            .substringAfter("internal fun runChange")
            .substringBefore("private fun readBackNow")
        val save = run
            .substringAfter("val code = target.code")
            .substringBefore("_state.value = _state.value.copy(usualMode = usual")
        assertTrue(
            "saved usual fill ignores the chosen fill sent",
            save.contains("fill = chosenFill?.on ?: usual.fill")
        )
        assertFalse(
            "saved usual fill still uses the old pending answer",
            save.contains("pending.fill?.on")
        )
    }

    @Test
    fun finding_4_party_chat_tracks_the_current_party_conversation() {
        val chat = source("ui/MainViewModelChat.kt")
        val send = chat.substringAfter("fun sendChat()").substringBefore("internal fun chatSentence")
        assertTrue(
            "refusal does not use the current party conversation id",
            send.contains("partyConversationId = state.chatConversationId")
        )
        assertFalse(
            "send still falls back to the old target conversation id",
            send.contains("target.conversationId ?: _state.value.chatConversationId")
        )
        assertTrue(
            "send does not read the current party conversation id",
            send.contains("val id = _state.value.chatConversationId")
        )
        assertTrue(
            "party changes do not notify the open chat",
            chat.contains("internal override fun partyChatChanged(conversationId: String)")
        )
        val party = source("ui/MainViewModelParty.kt")
        assertTrue(
            "party read does not notify the chat layer",
            party.contains("partyChatChanged(facts.chatConversationId)")
        )
        assertTrue(
            "party watch does not notify the chat layer",
            party.contains("partyChatChanged(state.party?.chatConversationId.orEmpty())")
        )
    }
}
