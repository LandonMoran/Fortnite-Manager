package com.fortnitecloudsync.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The saved settings cache: memory-first reads, queued writes, skipped no-ops,
 * legacy migration and recovery from a damaged DataStore file.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsDataStoreTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private val dataFile: File
        get() = File(app.filesDir, "datastore/fortnite-settings.preferences_pb")

    @Before
    fun setUp() {
        SessionLog.clear()
        SettingsDataStore.resetForTest()
        File(app.filesDir, "datastore").deleteRecursively()
        SettingsDataStore.backupFileForTest(app).delete()
        for (name in listOf("app-settings", "status-cache", "start-guard", "countdown-speech", "quest_filter", "party-link")) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @After
    fun tearDown() {
        SettingsDataStore.resetForTest()
        SessionLog.clear()
    }

    @Test
    fun values_survive_a_reload_and_unchanged_writes_are_skipped() {
        runBlocking { SettingsDataStore.preload(app) }
        assertNull(SettingsDataStore.readString(app, "app-settings", "wording"))

        SettingsDataStore.writeString(app, "app-settings", "wording", "friendly")
        runBlocking { SettingsDataStore.flush() }
        val afterFirst = SettingsDataStore.writeCountForTest()
        assertTrue("the changed write did not reach DataStore", afterFirst >= 1L)

        // A second write of the same value must not reach DataStore again.
        SettingsDataStore.writeString(app, "app-settings", "wording", "friendly")
        runBlocking { SettingsDataStore.flush() }
        assertEquals(
            "an unchanged write reached DataStore",
            afterFirst,
            SettingsDataStore.writeCountForTest()
        )

        SettingsDataStore.writeFile(
            app,
            "app-settings",
            mapOf("wording" to "friendly", "ask" to "true")
        )
        runBlocking { SettingsDataStore.flush() }
        val afterFile = SettingsDataStore.writeCountForTest()
        assertTrue("the changed file write did not reach DataStore", afterFile > afterFirst)
        SettingsDataStore.writeFile(
            app,
            "app-settings",
            mapOf("wording" to "friendly", "ask" to "true")
        )
        runBlocking { SettingsDataStore.flush() }
        assertEquals(
            "an unchanged file write reached DataStore",
            afterFile,
            SettingsDataStore.writeCountForTest()
        )

        SettingsDataStore.writeString(app, "app-settings", "wording", "plain")
        runBlocking { SettingsDataStore.flush() }

        // A fresh process loads the saved values from DataStore.
        SettingsDataStore.resetForTest()
        runBlocking { SettingsDataStore.preload(app) }
        assertEquals("plain", SettingsDataStore.readString(app, "app-settings", "wording"))
        assertTrue(SettingsDataStore.readBoolean(app, "app-settings", "ask", false))
    }

    @Test
    fun a_read_before_preload_returns_at_once_and_keeps_the_new_write() {
        assertNull(SettingsDataStore.readString(app, "status-cache", "line"))
        val started = System.nanoTime()
        SettingsDataStore.writeString(app, "status-cache", "line", "Ready now.")
        assertEquals("Ready now.", SettingsDataStore.readString(app, "status-cache", "line"))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L
        assertTrue("the cache read waited on disk for ${elapsedMs}ms", elapsedMs < 1_500L)

        runBlocking {
            SettingsDataStore.preload(app)
            SettingsDataStore.flush()
        }
        SettingsDataStore.resetForTest()
        runBlocking { SettingsDataStore.preload(app) }
        assertEquals("Ready now.", SettingsDataStore.readString(app, "status-cache", "line"))
    }

    @Test
    fun legacy_shared_preferences_are_migrated_and_cleared() {
        app.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
            .edit()
            .putString("wording", "friendly")
            .commit()

        runBlocking {
            SettingsDataStore.preload(app)
            SettingsDataStore.flush()
        }
        assertEquals("friendly", SettingsDataStore.readString(app, "app-settings", "wording"))
        assertNull(
            "the old file was not cleared",
            app.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
                .getString("wording", null)
        )

        SettingsDataStore.resetForTest()
        runBlocking { SettingsDataStore.preload(app) }
        assertEquals("friendly", SettingsDataStore.readString(app, "app-settings", "wording"))
    }

    @Test
    fun a_damaged_file_is_restored_from_the_last_good_backup_with_one_log_line() {
        runBlocking { SettingsDataStore.preload(app) }
        SettingsDataStore.writeFile(
            app,
            "app-settings",
            mapOf("wording" to "friendly", "ask" to "true")
        )
        runBlocking { SettingsDataStore.flush() }
        val backup = SettingsDataStore.backupFileForTest(app)
        assertTrue("the last good backup was not written", backup.isFile && backup.length() > 0L)

        SettingsDataStore.resetForTest()
        assertTrue("the DataStore file was not written", dataFile.isFile)
        dataFile.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12))
        SessionLog.clear()

        runBlocking { SettingsDataStore.preload(app) }
        assertEquals("friendly", SettingsDataStore.readString(app, "app-settings", "wording"))
        assertEquals("true", SettingsDataStore.readString(app, "app-settings", "ask"))
        val lines = SessionLog.all().map { it.substringAfter("] ") }
        assertEquals(
            "one plain recovery line was expected",
            1,
            lines.count { it.startsWith("Saved settings were damaged") }
        )
        assertTrue(lines.contains("Saved settings were damaged. The last good copy was restored."))
    }

    @Test
    fun a_damaged_file_with_no_usable_backup_resets_to_defaults_and_says_so() {
        runBlocking { SettingsDataStore.preload(app) }
        SettingsDataStore.writeString(app, "quest_filter", "chosen", "ALL")
        runBlocking { SettingsDataStore.flush() }
        // Keep the file present but empty, then damage DataStore.
        val backup = SettingsDataStore.backupFileForTest(app)
        assertNotNull(backup)
        assertTrue(backup.delete())
        SettingsDataStore.resetForTest()
        if (dataFile.isFile) dataFile.writeBytes(byteArrayOf(9, 9, 9, 9, 9))
        SessionLog.clear()

        runBlocking { SettingsDataStore.preload(app) }
        assertNull(SettingsDataStore.readString(app, "quest_filter", "chosen"))
        val lines = SessionLog.all().map { it.substringAfter("] ") }
        assertTrue(lines.contains("Saved settings were damaged and reset to defaults."))
        assertFalse(lines.any { it.contains("the last good copy", ignoreCase = true) })
    }
}
