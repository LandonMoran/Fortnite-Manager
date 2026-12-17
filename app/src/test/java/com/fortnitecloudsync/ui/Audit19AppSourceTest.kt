package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 19 source checks for the app pause, state and session-sentence fixes. */
class Audit19AppSourceTest {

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
    fun finding_17_chat_pause_restarts_the_load_and_clears_a_confirmed_draft() {
        val chat = source("ui/MainViewModelChat.kt")
        val party = source("ui/MainViewModelParty.kt")

        val open = chat.substringAfter("internal fun openChat(").substringBefore("internal fun chatLines(")
        assertTrue("chat open has no dropped-load marker", chat.contains("private var chatLoadDropped = false"))
        assertTrue("a paused load is not remembered", open.contains("chatLoadDropped = true"))
        assertTrue("there is no chat resume hook", chat.contains("internal override fun chatResumed()"))
        val resumed = chat.substringAfter("internal override fun chatResumed()").substringBefore("internal fun chatLines(")
        assertTrue(
            "the resume hook does not restart the dropped load",
            resumed.contains("if (!chatLoadDropped) return") &&
                resumed.contains("openChat(target, partyChat = target.friendId == null, clearDraft = false)")
        )
        assertTrue("the shell resume does not call the chat resume hook", party.substringAfter("fun shellResumed()").contains("chatResumed()"))

        val send = chat.substringAfter("fun sendChat()")
        val draftClear = send.indexOf("chatText = if (stillDraft)")
        val speechGate = send.indexOf("if (live()) {\n                        speak(\"Message sent.\")")
        assertTrue("the send does not apply the confirmed draft before the live gate", draftClear >= 0 && speechGate > draftClear)
        assertTrue(
            "a confirmed send during pause does not mark the chat for reload",
            send.contains("} else {\n                        chatLoadDropped = true\n                    }")
        )
        assertFalse("the old paused send guard is still before the draft clear", send.substringBefore("chatText = if (stillDraft)").contains("if (!live()) return@launch"))
    }

    @Test
    fun finding_8_set_fill_updates_the_visible_usual_mode() {
        val party = source("ui/MainViewModelParty.kt")
        val setFill = party.substringAfter("fun setFill(").substringBefore("fun setJoinability(")
        val update = setFill.indexOf("usual = usual.copy(fill = fill.on)")
        val state = setFill.indexOf("_state.value = _state.value.copy(usualMode = usual)")
        assertTrue("setFill does not update the usual mode", update >= 0 && state > update)
    }

    @Test
    fun finding_10_session_sentence_survives_process_recreation() {
        val activity = source("MainActivity.kt")
        assertTrue(
            "sessionSentence is still only remember, not rememberSaveable",
            activity.contains("var sessionSentence by rememberSaveable { mutableStateOf<String?>(null) }")
        )
        assertFalse(
            "the old remember-only sentence is still present",
            activity.contains("var sessionSentence by remember { mutableStateOf<String?>(null) }")
        )
    }

    @Test
    fun finding_11_party_extras_capture_pause_and_skip_stale_results() {
        val extras = source("ui/PartyExtras.kt")
        assertTrue("no foreground flag", extras.contains("@Volatile private var inFront = false"))
        assertTrue("no pause epoch", extras.contains("@Volatile private var pauseEpoch = 0L"))
        assertTrue("no live guard", extras.contains("private fun live(gen: Long, pauseAtStart: Long): Boolean ="))
        assertTrue("the lifecycle observer does not call onForeground", extras.contains("Lifecycle.Event.ON_RESUME -> viewModel.onForeground()"))
        assertTrue("the lifecycle observer does not call onBackground", extras.contains("Lifecycle.Event.ON_PAUSE -> viewModel.onBackground()"))
        for (name in listOf("fun ask(", "private fun startRequestsLoad(", "private fun respond(", "private fun startListLoad(")) {
            val body = extras.substringAfter(name).take(700)
            assertTrue("$name does not capture the pause epoch", body.contains("val pauseAtStart = pauseEpoch"))
        }
        val respond = extras.substringAfter("private fun respond(").substringBefore("private fun friendSentence")
        assertTrue("respond does not check live after its waits", respond.contains("if (!live(gen, pauseAtStart))"))
        assertTrue("a stale result is not dropped quietly", extras.contains("private fun clearBusyAfterPause("))
    }
}
