package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The guards a save passes, in FA11y's order, and the sentence each one says.
 *
 * Each test fails without its guard: the running check, the hash check, the backup before the
 * upload, the single upload, the stored-hash read-back and the game's own copy.
 */
class SettingsSaveGuardTest {

    private val sha = "112b12cb00000000000000000000000000000000"
    private val other = "9d86df7100000000000000000000000000000000"

    private val viewModel: String by lazy {
        File("src/main/java/com/fortnitecloudsync/ui/MainViewModelFortniteSettings.kt").readText()
    }

    private val flow: String by lazy {
        File("src/main/java/com/fortnitecloudsync/data/SettingsSaveFlow.kt").readText()
    }

    private val source: String by lazy { viewModel + "\n" + flow }

    // The sentences ---------------------------------------------------------------------------

    @Test
    fun the_running_sentence_is_his_word_for_word() {
        assertEquals(
            "Close Fortnite first. While it runs, it would put its own settings back.",
            SettingsSaveGuard.FORTNITE_RUNNING
        )
    }

    @Test
    fun the_changed_sentence_is_his_word_for_word() {
        assertEquals(
            "Your Fortnite settings changed since the editor loaded them. Reload them, then " +
                "make your changes again.",
            SettingsSaveGuard.CHANGED_ON_CLOUD
        )
    }

    @Test
    fun the_not_proved_sentence_is_his_word_for_word() {
        assertEquals(
            "Epic took the upload, but its copy does not match. Reload the settings to see " +
                "what Epic has.",
            SettingsSaveGuard.NOT_PROVEN
        )
    }

    // The guards ------------------------------------------------------------------------------

    @Test
    fun the_game_running_stops_the_save_before_the_hash_is_read() {
        assertEquals(
            SettingsSaveGuard.FORTNITE_RUNNING,
            SettingsSaveGuard.refusal(fortniteRunning = true, loadedSha1 = sha, cloudSha1 = sha)
        )
    }

    @Test
    fun a_cloud_hash_that_differs_stops_the_save() {
        assertEquals(
            SettingsSaveGuard.CHANGED_ON_CLOUD,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = sha, cloudSha1 = other)
        )
    }

    @Test
    fun a_hash_missing_on_either_side_stops_the_save_with_the_not_checked_sentence() {
        assertEquals(
            SettingsSaveGuard.HASH_NOT_CHECKED,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = null, cloudSha1 = sha)
        )
        assertEquals(
            SettingsSaveGuard.HASH_NOT_CHECKED,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = sha, cloudSha1 = null)
        )
        assertEquals(
            SettingsSaveGuard.HASH_NOT_CHECKED,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = "  ", cloudSha1 = sha)
        )
        assertFalse(
            "a missing hash must not claim the settings changed",
            SettingsSaveGuard.HASH_NOT_CHECKED == SettingsSaveGuard.CHANGED_ON_CLOUD ||
                SettingsSaveGuard.HASH_NOT_CHECKED.contains("changed since")
        )
    }

    @Test
    fun the_missing_hash_sentence_is_distinct_and_says_nothing_was_saved() {
        assertTrue(SettingsSaveGuard.HASH_NOT_CHECKED.contains("could not be checked"))
        assertTrue(SettingsSaveGuard.HASH_NOT_CHECKED.contains("nothing was saved"))
        assertEquals(
            SettingsSaveGuard.CHANGED_ON_CLOUD,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = sha, cloudSha1 = other)
        )
    }

    @Test
    fun the_same_hash_lets_the_save_go_on() {
        assertNull(
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = sha, cloudSha1 = sha)
        )
    }

    @Test
    fun the_hash_is_compared_without_case() {
        assertNull(
            SettingsSaveGuard.refusal(
                fortniteRunning = false,
                loadedSha1 = sha.uppercase(),
                cloudSha1 = sha
            )
        )
    }

    @Test
    fun sha1_is_the_hash_epic_lists() {
        assertEquals(
            "a9993e364706816aba3e25717850c26c9cd0d89d",
            SettingsSaveGuard.sha1("abc".toByteArray())
        )
        assertEquals(
            "da39a3ee5e6b4b0d3255bfef95601890afd80709",
            SettingsSaveGuard.sha1(ByteArray(0))
        )
    }

    // The order in the save -------------------------------------------------------------------

    @Test
    fun a_non_running_phone_with_a_loaded_file_is_not_refused_by_the_early_guard() {
        // The early guard must test the running flag alone. Passing two null
        // hashes into refusal() made every save say Fortnite is running.
        val early = viewModel.substringAfter("val running =").substringBefore("val base =")
        assertTrue("the early guard must check if (running)", early.contains("if (running)"))
        assertFalse("the early guard must not pass null hashes to refusal", early.contains("refusal("))
        assertFalse("Fortnite never runs on Android", FortniteRunning.isRunning())
        assertNull(
            "a non-running phone with a valid loaded hash must not be refused here",
            SettingsSaveGuard.refusal(FortniteRunning.isRunning(), sha, sha)
        )
        // The real loaded/cloud hash check stays inside the flow.
        assertTrue(flow.contains("SettingsSaveGuard.refusal("))
        assertTrue(flow.contains("loadedSha1 = loadedSha1"))
        assertTrue(flow.contains("cloudSha1 = cloudSha1"))
    }

    @Test
    fun the_save_runs_the_guards_in_fa11ys_order() {
        val running = viewModel.indexOf("FortniteRunning.isRunning()")
        assertTrue("the running guard is gone", running >= 0)
        val flowRun = viewModel.indexOf("SettingsSaveFlow().run(")
        assertTrue("the save does not run after the running guard", flowRun > running)
        val refusal = flow.indexOf("SettingsSaveGuard.refusal(")
        val build = flow.indexOf("buildBytes()")
        val uploadCall = flow.indexOf("upload(fileName, bytes)")
        val afterList = flow.indexOf("val after = listFiles()")
        val stored = flow.indexOf("storedSha1")
        val saved = flow.indexOf("SettingsEditorWords.savedFrom(")
        assertTrue("the hash guard is gone", refusal >= 0)
        assertTrue("the bytes are built before the hash guard", build > refusal)
        assertTrue("the upload does not follow the built bytes", uploadCall > build)
        assertTrue("the listing is not read after the upload", afterList > uploadCall)
        assertTrue("the stored hash is not read after the listing", stored > afterList)
        assertTrue("the saved sentence is said before the hash check", saved > stored)
        val backup = viewModel.indexOf("SettingsBackupStore(")
        val upload = viewModel.indexOf("cloudRepository.uploadFile(")
        assertTrue("the backup does not follow the hash guard", backup > flowRun)
        assertTrue("the upload does not follow the backup", upload > backup)
        val cache = viewModel.indexOf("SettingsLocalCache.update(")
        assertTrue("the game's own copy is not updated after the save", cache > flowRun)
    }

    @Test
    fun the_upload_is_sent_once() {
        val count = Regex(Regex.escape("cloudRepository.uploadFile(")).findAll(source).count()
        assertEquals("the save sends the upload $count times", 1, count)
        assertEquals(
            "the flow calls upload more than once",
            1,
            Regex(Regex.escape("upload(fileName, bytes)")).findAll(flow).count()
        )
    }

    @Test
    fun the_backup_is_kept_before_the_upload_not_after_it() {
        val backup = viewModel.indexOf("store.save(")
        val upload = viewModel.indexOf("cloudRepository.uploadFile(")
        assertTrue("the backup is gone", backup >= 0)
        assertTrue("the backup is written after the upload", backup < upload)
    }

    @Test
    fun the_stored_hash_is_compared_with_the_bytes_that_were_sent() {
        assertTrue(
            "the stored hash is not compared with the bytes sent",
            flow.contains("SettingsSaveGuard.sha1(bytes)")
        )
        assertTrue(
            "a stored hash that does not match is not refused",
            flow.contains("SettingsSaveGuard.notProven(")
        )
    }

    @Test
    fun the_games_own_copy_is_updated_with_the_account_id_and_the_bytes() {
        assertTrue(viewModel.contains("SettingsLocalCache.update("))
        assertTrue(viewModel.contains("Session.accountId()"))
    }
}
