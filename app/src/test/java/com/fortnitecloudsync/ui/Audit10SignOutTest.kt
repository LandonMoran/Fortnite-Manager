package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 10 checks for sign-out retry, marker retention and the device-key worker. */
class Audit10SignOutTest {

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
    fun a_failure_without_a_marker_keeps_the_true_retry_words_and_message() {
        val auth = source("ui/MainViewModelAuth.kt")
        assertTrue("no sign-out retry method", auth.contains("fun retrySignOut()"))
        assertTrue("no disk check for the marker", auth.contains("Session.hasSignOutMarker(app)"))
        assertTrue("no retry wording", auth.contains("SIGN_OUT_NOT_FINISHED_RETRY"))
        assertTrue("the keep message is lost on failure", auth.contains("if (message != null) \"\$message \$failed\" else failed"))
        assertFalse(
            "the retry sentence must not tell the user to restart",
            MainViewModelAuth.SIGN_OUT_NOT_FINISHED_RETRY.contains("Close the app")
        )
        assertTrue(
            "the retry sentence must say to try again",
            MainViewModelAuth.SIGN_OUT_NOT_FINISHED_RETRY.contains("Try signing out again")
        )
        assertTrue(
            "the marker sentence is still the restart instruction",
            MainViewModelAuth.SIGN_OUT_NOT_FINISHED.contains("Close the app and open it again")
        )
        val activity = source("MainActivity.kt")
        assertTrue("the signing-out screen has no retry wiring", activity.contains("viewModel.retrySignOut()"))
        assertTrue("retry is offered only after a failure", activity.contains("onRetry = if (state.signInError != null)"))
    }

    @Test
    fun forget_this_device_keeps_the_marker_until_the_clear_is_confirmed() {
        val session = source("data/Session.kt")
        val forget = session.substringAfter("fun forgetDevice()")
            .substringBefore("/** Clear the saved sign-in")
        val keeperCall = forget.indexOf("keeper?.forgetDevice()")
        val clearMarker = forget.indexOf("clearSignOutPending")
        assertTrue("the keeper call is missing", keeperCall >= 0)
        assertTrue("the marker is removed before the keeper confirms the clear", clearMarker > keeperCall)
        assertTrue("a failed clear is not propagated", forget.contains("throw e"))
        val keeper = source("data/token/SessionKeeper.kt")
        val keeperForget = keeper.substringAfter("fun forgetDevice()").take(420)
        assertTrue(
            "forgetDevice ignores a failed signOut or key clear",
            keeperForget.contains("if (!result.tokensCleared || !result.keyCleared)")
        )
        assertTrue(
            "forgetDevice does not report which clear failed",
            keeperForget.contains("throw ForgetDeviceClearException(result.tokensCleared, result.keyCleared)")
        )
    }

    @Test
    fun a_failed_token_store_write_restores_the_in_memory_value() {
        val store = source("data/token/SharedPreferencesTokenStore.kt")
        assertTrue("the old value is not kept for rollback", store.contains("val previous = runCatching"))
        assertTrue("a failed commit does not roll back memory", store.contains("rollback.commit()"))
    }
}
