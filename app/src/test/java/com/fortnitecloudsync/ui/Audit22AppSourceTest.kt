package com.fortnitecloudsync.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Audit22AppSourceTest {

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
    fun a_list_read_dropped_by_pause_is_queued_and_drained_on_foreground() {
        val extras = source("ui/PartyExtras.kt")
        assertTrue(extras.contains("if (operation == BusyOperation.LIST) listLoadPending = true"))
        val foreground = extras.substringAfter("fun onForeground()")
            .substringBefore("fun onBackground()")
        assertTrue(foreground.contains("drainPendingRequestsLoad()"))
        assertTrue(foreground.contains("startRequestsLoad()"))
    }

    @Test
    fun speech_from_an_old_account_is_dropped_after_reset() {
        for (path in listOf("ui/LockerViewModel.kt", "ui/ShopViewModel.kt")) {
            val text = source(path)
            val speak = text.substringAfter("private fun speak(sentence: String)")
                .substringBefore("\n    }\n")
            assertTrue("$path does not capture the generation", speak.contains("val gen = generation"))
            assertTrue("$path does not drop stale speech", speak.contains("if (gen != generation) return@launch"))
        }
    }

    @Test
    fun dropped_friends_and_mode_list_reads_restart_on_resume() {
        val party = source("ui/MainViewModelParty.kt")
        assertTrue(party.contains("friendsLoadDropped = true"))
        assertTrue(party.contains("if (friendsLoadDropped)"))

        val shell = source("ui/MainViewModelShell.kt")
        assertTrue(shell.contains("modeListDropped = true"))
        assertTrue(shell.contains("override fun modeListResumed()"))
        assertTrue(shell.contains("if (!_state.value.modeListLoaded) refreshModes()"))
    }

    @Test
    fun a_refused_party_mint_does_not_clear_a_new_sign_in_tokens() {
        val tokens = source("data/token/PartyTokens.kt")
        assertTrue(
            tokens.contains(
                "if (!startedAccount.isNullOrBlank() && !startedRefresh.isNullOrBlank())"
            )
        )
        assertTrue(tokens.contains("clearSaved(startedAccount, startedRefresh)"))
    }
}
