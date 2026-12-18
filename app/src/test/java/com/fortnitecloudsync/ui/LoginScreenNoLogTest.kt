package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.token.SessionKeeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The sign-in screen says one thing, and the start check never locks him out.
 *
 * He is blind and lands on this screen when he wants to sign in. The step log is
 * not drawn here: it stays in the Log screen in Settings, behind its own row, with
 * its Copy control. And the start check cannot disable the only way in.
 */
class LoginScreenNoLogTest {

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
    fun theSignInScreenDrawsNoLogList() {
        val screen = source("ui/LoginScreen.kt")
        for (word in listOf("LazyColumn", "statusMessages", "logListState", "CopyLogButton")) {
            assertFalse("the sign-in screen still draws $word", screen.contains(word))
        }
    }

    @Test
    fun theSignInScreenKeepsOneStateLineAndTheButton() {
        val screen = source("ui/LoginScreen.kt")
        assertTrue("the state line is gone", screen.contains("login_state_signed_out"))
        assertTrue("the button is gone", screen.contains("R.string.login_button)"))
        assertTrue("the one error sentence is gone", screen.contains("signInError"))
    }

    @Test
    fun theStartCheckNeverDisablesTheSignInButton() {
        val viewModel = source("ui/MainViewModel.kt")
        val check = viewModel
            .substringAfter("val ready = Session.isReady()")
            .substringBefore("val signInLine = when {")
        assertFalse("the start check sets isLoading", check.contains("isLoading = true"))
        assertTrue("the start check has no limit", check.contains("withTimeoutOrNull(START_CHECK_LIMIT_MS)"))
        assertTrue("the limit is not 20 seconds", viewModel.contains("START_CHECK_LIMIT_MS = 20_000L"))
        assertEquals(20_000L, MainViewModel.START_CHECK_LIMIT_MS)
    }

    @Test
    fun theTwoLimitsFitTogether() {
        // The check gives up first, and the screen's guard is the backstop after it.
        assertTrue(SessionKeeper.PROVE_LIMIT_MS < MainViewModel.START_CHECK_LIMIT_MS)
    }

    @Test
    fun aSilentEpicSaysWhatToDoAndNotWhatFailed() {
        val line = SignInWords.NOT_ANSWERED_YET
        assertEquals("Epic did not answer yet. Choose Sign in to try again.", line)
        assertTrue("the line must name the button", line.contains("Sign in"))
        assertFalse("the line must not ask for a new code", line.contains("code", ignoreCase = true))
    }
}
