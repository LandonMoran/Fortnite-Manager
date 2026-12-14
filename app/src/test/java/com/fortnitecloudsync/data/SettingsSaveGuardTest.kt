package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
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

    private val source: String by lazy {
        File("src/main/java/com/fortnitecloudsync/ui/MainViewModelFortniteSettings.kt").readText()
    }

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
    fun a_hash_missing_on_either_side_stops_the_save() {
        assertEquals(
            SettingsSaveGuard.CHANGED_ON_CLOUD,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = null, cloudSha1 = sha)
        )
        assertEquals(
            SettingsSaveGuard.CHANGED_ON_CLOUD,
            SettingsSaveGuard.refusal(fortniteRunning = false, loadedSha1 = sha, cloudSha1 = null)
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
    fun the_save_runs_the_guards_in_fa11ys_order() {
        val running = source.indexOf("FortniteRunning.isRunning()")
        val refusal = source.indexOf("SettingsSaveGuard.refusal(")
        val backup = source.indexOf("SettingsBackupStore(")
        val upload = source.indexOf("cloudRepository.uploadFile(")
        val stored = source.indexOf("storedSha1")
        val cache = source.indexOf("SettingsLocalCache.update(")
        assertTrue("the running guard is gone", running >= 0)
        assertTrue("the hash guard does not follow the running guard", refusal > running)
        assertTrue("the backup does not follow the hash guard", backup > refusal)
        assertTrue("the upload does not follow the backup", upload > backup)
        assertTrue("the stored hash is not read after the upload", stored > upload)
        assertTrue("the game's own copy is not updated last", cache > stored)
    }

    @Test
    fun the_upload_is_sent_once() {
        val count = Regex(Regex.escape("cloudRepository.uploadFile(")).findAll(source).count()
        assertEquals("the save sends the upload $count times", 1, count)
    }

    @Test
    fun the_backup_is_kept_before_the_upload_not_after_it() {
        val backup = source.indexOf("store.save(")
        val upload = source.indexOf("cloudRepository.uploadFile(")
        assertTrue("the backup is gone", backup >= 0)
        assertTrue("the backup is written after the upload", backup < upload)
    }

    @Test
    fun the_stored_hash_is_compared_with_the_bytes_that_were_sent() {
        assertTrue(
            "the stored hash is not compared with the bytes sent",
            source.contains("SettingsSaveGuard.sha1(bytes)")
        )
        assertTrue(
            "a stored hash that does not match is not refused",
            source.contains("SettingsSaveGuard.NOT_PROVEN")
        )
    }

    @Test
    fun the_games_own_copy_is_updated_with_the_account_id_and_the_bytes() {
        assertTrue(source.contains("SettingsLocalCache.update("))
        assertTrue(source.contains("Session.accountId()"))
    }
}
