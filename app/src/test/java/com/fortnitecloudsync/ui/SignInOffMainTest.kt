package com.fortnitecloudsync.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Sign-in must not block the UI thread with Keystore or store work.
 *
 * The screen froze while signing in because the success path read the encrypted
 * stores and started network work on the main thread. These checks read the
 * source that owns those calls.
 */
class SignInOffMainTest {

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
    fun the_sign_in_success_path_does_its_store_reads_on_a_worker_thread() {
        val auth = source("ui/MainViewModelAuth.kt")
        val success = auth.substringAfter(".onSuccess { message ->")
        assertTrue("the success path has no IO block", success.contains("withContext(Dispatchers.IO)"))
        val io = success.indexOf("withContext(Dispatchers.IO)")
        val key = success.indexOf("Session.hasDeviceKey()")
        assertTrue("the key check must be inside the IO block", key > io)
        assertTrue("the account label must be read off the UI thread", success.contains("accountLabel()"))
        assertTrue("logout clears the encrypted stores off the UI thread",
            auth.contains("withContext(Dispatchers.IO) { authRepository.clearSession() }"))
    }

    @Test
    fun the_party_and_cloud_refresh_read_the_session_off_the_ui_thread() {
        val party = source("ui/MainViewModelParty.kt")
        assertTrue("the party sign-in token must be read in IO",
            party.contains("withContext(Dispatchers.IO) { Session.launchToken() }"))
        assertTrue("the account id must be read in IO",
            party.contains("withContext(Dispatchers.IO) { Session.accountId() }"))
        val files = source("ui/MainViewModelShell.kt")
        assertTrue("the cloud file list must start with an IO switch",
            files.contains("internal suspend fun refreshFilesInternal() = withContext(Dispatchers.IO)"))
    }

    @Test
    fun the_device_key_line_is_posted_to_the_main_thread() {
        val main = source("ui/MainViewModel.kt")
        val listener = main.substringAfter("Session.setDeviceKeyListener")
            .substringBefore("val app")
        assertTrue(
            "the background key worker must not write state or speak directly",
            listener.contains("viewModelScope.launch {") &&
                listener.contains("if (gen == sessionGeneration) speak(line)")
        )
    }

    @Test
    fun the_service_start_does_not_read_the_saved_sign_in_on_the_ui_thread() {
        val link = source("service/LinkService.kt")
        assertTrue("the async start must exist", link.contains("fun startOffMain"))
        assertTrue("the async resume must exist", link.contains("fun resumeOffMain"))
        val worker = link.substringAfter("fun startOffMain")
        assertTrue("the sign-in check must be inside the worker thread",
            worker.contains("Session.hasSignIn()") && worker.contains("Thread({"))
        val activity = source("MainActivity.kt")
        assertTrue("the activity must use the worker start", activity.contains("LinkService.startOffMain"))
        assertTrue("the activity must use the worker resume", activity.contains("LinkService.resumeOffMain"))
    }
}
