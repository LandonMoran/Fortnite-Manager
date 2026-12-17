package com.fortnitecloudsync.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.data.SettingsSaveGuard
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.token.SignInProof
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Audit 15 checks for sign-out truth, log races, startup failure text, chat key
 * removal, presence reset and the missing-hash save refusal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Audit15AuthStateTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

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
    fun finding_8_a_token_only_forget_failure_does_not_blame_the_key() {
        val auth = source("ui/MainViewModelAuth.kt")
        val words = source("data/SignInWords.kt")
        assertTrue("no separate token-store failure sentence", words.contains("DEVICE_SIGN_IN_NOT_REMOVED"))
        assertTrue(
            "forget failure does not report which clear failed",
            auth.contains("tokensCleared = clear.tokensCleared") &&
                auth.contains("keyCleared = clear.keyCleared")
        )
        assertFalse(
            "forget failure still always uses the key sentence",
            auth.substringAfter("fun forgetDevice()")
                .substringBefore("private var signOutKeepMessage")
                .contains("logout(keepMessage = SignInWords.DEVICE_KEY_NOT_REMOVED)")
        )
    }

    @Test
    fun finding_10_state_writers_cannot_overwrite_a_new_log_line() {
        val vm = MainViewModel(app)
        val stale = vm._state.value
        vm.log("Fresh background line.")
        vm._state.value = stale.copy(isLoading = true)
        assertTrue(
            "a stale state write dropped the log line",
            vm.state.value.statusMessages.any { it.contains("Fresh background line.") }
        )
        assertTrue(
            "the stale write did not apply its own field",
            vm.state.value.isLoading
        )
    }

    @Test
    fun finding_10_a_worker_log_from_the_old_session_is_dropped() {
        val vm = MainViewModel(app)
        val oldGen = vm.sessionGeneration
        vm.logout()
        vm.log("Old account worker line.", oldGen)
        vm.withLogGeneration(oldGen) {
            StatusLog.add("Old account sink line.")
        }
        assertFalse(
            "the late worker line reached the new state",
            vm.state.value.statusMessages.any { it.contains("Old account worker line.") }
        )
        assertFalse(
            "the late sink line reached the new state",
            vm.state.value.statusMessages.any { it.contains("Old account sink line.") }
        )
        assertFalse(
            "the late worker line reached the session log",
            SessionLog.all().any {
                it.contains("Old account worker line.") || it.contains("Old account sink line.")
            }
        )
        val fields = source("ui/MainViewModelFields.kt")
        assertTrue(
            "the state holder does not merge the current log lines on every write",
            fields.contains("newValue.copy(statusMessages = current.statusMessages)")
        )
        assertTrue(
            "log does not reject a write from an old session generation",
            fields.contains("if (gen != sessionGeneration) return") &&
                fields.contains("if (gen != sessionGeneration) {")
        )
        assertTrue(
            "speak still uses a read-copy-write state assignment",
            !fields.substringAfter("internal fun speak").substringBefore("internal fun launchWithLoading")
                .contains("_state.value = _state.value.copy")
        )
    }

    @Test
    fun finding_18_the_startup_store_failure_sentence_reaches_the_login_screen() {
        val activity = source("MainActivity.kt")
        val branch = activity
            .substringAfter("SignInProof.NO_SIGN_IN -> {")
            .substringBefore("}")
        assertTrue(
            "the NO_SIGN_IN branch does not keep the startup sentence",
            branch.contains("sessionSentence = check.sentence ?: sessionSentence")
        )
        assertTrue(
            "the login screen does not fall back to the NOT_READY line",
            activity.contains("state.signInLine.takeIf { it == SignInWords.NOT_READY }")
        )
        val sentence = SessionCheck(SignInProof.NO_SIGN_IN).sentence
        if (!Session.isReady()) {
            assertEquals(
                "the check sentence for an unready store is NOT_READY",
                SignInWords.NOT_READY,
                sentence
            )
        } else {
            assertNull("a ready store has no startup failure sentence", sentence)
        }
    }

    @Test
    fun finding_19_file_chat_key_store_clear_deletes_the_file() {
        val store = FileChatKeyStore(app)
        store.write("""{"account_id":"old","jwt":"old","private_key":"old"}""")
        val file = File(app.filesDir, "chat-key.json")
        assertTrue("the chat key file was not written", file.isFile)
        store.clear()
        assertFalse("the chat key file still exists", file.exists())
        assertEquals(null, store.read())
    }

    @Test
    fun finding_19_sign_out_and_forget_device_delete_the_chat_key() {
        val auth = source("ui/MainViewModelAuth.kt")
        val logout = auth.substringAfter("fun logout(").substringBefore("private fun runSignOutCleanup")
        assertTrue("logout does not clear the chat key store", logout.contains("chatStore.clear()"))
        val forget = auth.substringAfter("fun forgetDevice()").substringBefore("private var signOutKeepMessage")
        assertTrue("forgetDevice does not clear the chat key store", forget.contains("chatStore.clear()"))
        val state = source("ui/MainViewModelState.kt")
        assertTrue("FileChatKeyStore has no clear method", state.contains("override fun clear()") &&
            state.contains("file.delete()"))
    }

    @Test
    fun finding_20_presence_reset_blocks_stale_and_signed_out_reads() {
        val presence = source("data/PresenceController.kt")
        val reset = presence.substringAfter("fun reset()").substringBefore("fun signedIn()")
        assertTrue("reset does not block reads", reset.contains("blocked = true"))
        val signedIn = presence.substringAfter("fun signedIn()").substringBefore("fun refresh()")
        assertTrue("sign-in does not allow reads", signedIn.contains("blocked = false"))
        assertTrue(
            "sign-in does not reset the generation",
            signedIn.contains("generation.incrementAndGet()")
        )
        val refresh = presence.substringAfter("fun refresh()").substringBefore("private fun loop")
        assertTrue(
            "refresh has no sign-out or sign-in guard",
            refresh.contains("if (blocked || !Session.hasSignIn()) return")
        )
        val readNow = presence.substringAfter("private fun readNow()").substringBefore("private fun modeOf")
        assertTrue(
            "current() has no signed-in guard or reset guard",
            readNow.contains("!blocked") && readNow.contains("Session.hasSignIn()")
        )
        val activity = source("MainActivity.kt")
        assertTrue(
            "account change does not reset presence on sign-out",
            activity.contains("PresenceController.reset()")
        )
        assertTrue(
            "account change does not reopen presence on sign-in",
            activity.contains("PresenceController.signedIn()")
        )
    }

    @Test
    fun finding_28_missing_settings_hash_has_its_own_sentence() {
        assertTrue(SettingsSaveGuard.HASH_NOT_CHECKED != SettingsSaveGuard.CHANGED_ON_CLOUD)
        assertTrue(SettingsSaveGuard.HASH_NOT_CHECKED.contains("could not be checked"))
        val flow = source("data/SettingsSaveFlow.kt")
        assertTrue(
            "the failure detail still says a missing hash did not match",
            flow.contains("the settings hash could not be checked")
        )
    }
}
