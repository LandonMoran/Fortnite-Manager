package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 10 Passes and Settings findings. */
class Audit10PassesSettingsTest {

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
    fun passes_refresh_keeps_the_real_sign_in_failure_instead_of_a_connection_message() {
        val passes = source("ui/PassesViewModel.kt")
        val refresh = passes.substringAfter("fun refresh()").substringBefore("fun choose(")
        val branch = refresh
            .substringAfter("if (account == null || bearer == null || answer == null) {")
            .substringBefore("val athena")
        val missing = branch
            .substringAfter("val failure = if (account == null || bearer == null) {")
            .substringBefore("} else {")
        assertTrue(
            "missing account/token does not keep the real sign-in sentence",
            missing.contains("Session.lastFailureSentence()")
        )
        assertTrue(
            "missing account/token has no signed-out sentence",
            missing.contains("Not signed in. Sign in to read your passes.")
        )
        assertFalse(
            "missing account/token still falls back to the connection sentence",
            missing.contains("profileFailure")
        )
        assertFalse(
            "missing account/token still says Epic did not answer",
            missing.contains("Epic did not answer")
        )
        assertTrue(
            "a real profile answer failure keeps the profile sentence",
            branch.contains("SignInWords.profileFailure(")
        )
    }

    @Test
    fun passes_watch_read_checks_generation_and_profile_epoch_at_every_apply_point() {
        val passes = source("ui/PassesViewModel.kt")
        val watch = passes
            .substringAfter("private suspend fun readProfileForQuests()")
            .substringBefore("private fun completeIds()")
        assertTrue("the watch read does not capture generation", watch.contains("val gen = generation"))
        assertTrue("the watch read does not capture profileEpoch", watch.contains("val epoch = profileEpoch"))
        val guard = "if (gen != generation || epoch != profileEpoch) return"
        assertTrue(
            "the watch read does not check generation/epoch after the account read",
            watch.substringAfter("val account =").substringBefore("val bearer =").contains(guard)
        )
        assertTrue(
            "the watch read does not check generation/epoch after the token read",
            watch.substringAfter("val bearer =").substringBefore("val athena =").contains(guard)
        )
        assertTrue(
            "the watch read does not check generation/epoch after the profile read",
            watch.substringAfter("val athena =").substringBefore("progress = athena").contains(guard)
        )
        assertTrue(
            "the watch read does not check generation/epoch after quest text work",
            watch.substringAfter("progress = athena").contains(guard)
        )

        val claim = passes.substringAfter("fun confirmClaim()").substringBefore("companion object")
        val bump = claim.indexOf("profileEpoch += 1")
        val afterRead = claim.indexOf("AthenaQuery.read")
        assertTrue("a claim must bump profileEpoch before its read-back", bump >= 0 && afterRead > bump)
    }

    @Test
    fun settings_store_completes_waiters_after_a_committed_write_even_if_backup_throws() {
        val store = source("data/SettingsDataStore.kt")
        val drain = store
            .substringAfter("private suspend fun drainWrites()")
            .substringBefore("private fun storedMap(")
        val backup = drain.indexOf("updateBackupAfterWrite(app, batch)")
        val finallyAt = drain.indexOf("} finally {", backup)
        val complete = drain.indexOf("doneWaiters.forEach { it.second.complete(true) }", backup)
        assertTrue("the backup step is missing", backup >= 0)
        assertTrue("the waiter completion is not after the backup step", finallyAt > backup)
        assertTrue("the waiter completion is not in the finally block", complete > finallyAt)
        assertTrue(
            "a backup exception is still logged",
            drain.contains("Saved settings backup could not be updated.")
        )
    }

    @Test
    fun partially_readable_settings_file_speaks_opened_and_partial_in_one_notice() {
        val vm = source("ui/MainViewModelFortniteSettings.kt")
        val pick = vm
            .substringAfter("fun chooseSettingsFile(")
            .substringBefore("fun rememberLastSettingsFile(")
        val tail = pick.substringAfter("val opened =")
        assertTrue("the opened sentence is missing", tail.isNotBlank())
        assertTrue("the partial detail is not built", tail.contains("val partial ="))
        assertTrue(
            "the opened and partial sentences are not spoken in one notice",
            tail.contains("speak(if (partial.isBlank()) opened else \"\$opened \$partial\")")
        )
        assertEquals(
            "a second speak call can replace the opened announcement",
            1,
            Regex("""\bspeak\(""").findAll(tail).count()
        )
    }
}
