package com.fortnitecloudsync.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloud.cloudsync.EpicCloudFailure
import com.fortnitecloudsync.data.model.CloudFile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** Audit 19: settings save/backup/local-cache failure truth. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Audit19SettingsDataTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private val fileName = "ClientSettingsXSX.Sav"
    private val oldBytes = "OLD-SETTINGS".toByteArray()
    private val newBytes = "NEW-SETTINGS".toByteArray()
    private val oldHash = SettingsSaveGuard.sha1(oldBytes)
    private val newHash = SettingsSaveGuard.sha1(newBytes)

    private fun cloudFile(hash: String) = CloudFile(
        uniqueFilename = fileName,
        length = newBytes.size.toLong(),
        lastModified = "2026-12-15T00:00:00Z",
        hash = hash
    )

    private fun runFailedUpload(
        upload: suspend () -> Result<String>
    ): SettingsSaveOutcome = runBlocking {
        var listings = 0
        SettingsSaveFlow().run(
            fileName = fileName,
            loadedSha1 = oldHash,
            listFiles = {
                listings += 1
                Result.success(
                    listOf(cloudFile(if (listings == 1) oldHash else newHash)) to 0
                )
            },
            buildBytes = { newBytes },
            upload = { _, _ -> upload() },
            beforeUpload = {}
        )
    }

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
    fun a_500_upload_is_unconfirmed_and_keeps_the_sent_bytes() {
        val failure = EpicCloudFailure(
            method = "PUT",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 500,
            errorCode = "errors.com.epicgames.common.server_error",
            source = "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put"
        )
        val outcome = runFailedUpload {
            Result.failure(CloudCallException("Upload failed: 500", failure))
        }

        assertFalse(outcome.saved)
        assertTrue("a 500 was called proven not sent", outcome.uploaded)
        assertArrayEquals("the sent bytes were dropped", newBytes, outcome.bytes)
        assertEquals(newHash, outcome.sentSha1)
        assertTrue("the status text is missing: ${outcome.sentence}", outcome.sentence.contains("500"))
        assertTrue("the failure does not say unconfirmed: ${outcome.sentence}", outcome.sentence.contains("not confirmed"))
    }

    @Test
    fun a_408_upload_is_unconfirmed_and_keeps_the_sent_bytes() {
        val failure = EpicCloudFailure(
            method = "PUT",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 408,
            source = "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put"
        )
        val outcome = runFailedUpload {
            Result.failure(CloudCallException("Upload timed out", failure))
        }

        assertFalse(outcome.saved)
        assertTrue("a 408 was called proven not sent", outcome.uploaded)
        assertArrayEquals("the sent bytes were dropped", newBytes, outcome.bytes)
        assertEquals(newHash, outcome.sentSha1)
        assertTrue("the status text is missing: ${outcome.sentence}", outcome.sentence.contains("408"))
        assertTrue("the failure does not say unconfirmed: ${outcome.sentence}", outcome.sentence.contains("not confirmed"))
    }

    @Test
    fun a_403_refusal_is_proven_not_sent_and_drops_the_sent_bytes() {
        val failure = EpicCloudFailure(
            method = "PUT",
            path = "/fortnite/api/cloudstorage/user/{account}/$fileName",
            status = 403,
            errorCode = "errors.com.epicgames.common.missing_permission",
            source = "FortniteCloudStorage.uploadFileBytes -> CloudHttpClient.put"
        )
        val outcome = runFailedUpload {
            Result.failure(CloudCallException("Upload failed: 403", failure))
        }

        assertFalse(outcome.saved)
        assertFalse("a 403 is a proven refusal", outcome.uploaded)
        assertNull("the bytes of a refused upload were kept", outcome.bytes)
        assertNull(outcome.sentSha1)
        assertTrue(outcome.sentence.contains("403"))
    }

    @Test
    fun a_timeout_with_no_status_is_unconfirmed_and_keeps_the_sent_bytes() {
        val outcome = runFailedUpload {
            Result.failure(RuntimeException("connection timed out"))
        }

        assertFalse(outcome.saved)
        assertTrue(outcome.uploaded)
        assertArrayEquals(newBytes, outcome.bytes)
        assertEquals(newHash, outcome.sentSha1)
        assertEquals(SettingsEditorWords.UPLOAD_UNCONFIRMED, outcome.sentence)
    }

    @Test
    fun a_failed_backup_replacement_keeps_the_last_good_backup() {
        runBlocking { SettingsDataStore.preload(app) }
        SettingsDataStore.writeString(app, "app-settings", "wording", "friendly")
        runBlocking { SettingsDataStore.flush() }
        val backup = SettingsDataStore.backupFileForTest(app)
        assertTrue("the backup was not written", backup.isFile)
        val good = backup.readBytes()
        assertTrue(good.isNotEmpty())

        SessionLog.clear()
        SettingsDataStore.failNextBackupMoveForTest()
        SettingsDataStore.writeString(app, "app-settings", "wording", "plain")
        runBlocking { SettingsDataStore.flush() }

        assertTrue("the last good backup was deleted", backup.isFile)
        assertArrayEquals("the last good backup was changed", good, backup.readBytes())
        assertFalse(
            "the temporary backup was left behind",
            File(backup.parentFile, backup.name + ".tmp").exists()
        )
        val lines = SessionLog.all().map { it.substringAfter("] ") }
        assertTrue(
            "the replacement failure was not logged: $lines",
            lines.any { it.startsWith("Saved settings backup could not be replaced.") }
        )
        assertEquals("plain", SettingsDataStore.readString(app, "app-settings", "wording"))
    }

    @Test
    fun the_local_game_copy_is_replaced_atomically_and_keeps_its_old_bytes_on_failure() {
        val account = "0123456789abcdef0123456789abcdef"
        val root = Files.createTempDirectory("audit19-local-app-data").toFile()
        val folder = File(File(File(File(root, "FortniteGame"), "Saved"), "Cloud"), account)
        assertTrue(folder.mkdirs())
        val target = File(folder, "ClientSettings.Sav")
        val old = byteArrayOf(0x45, 0x43, 0x46, 0x44, 0x00, 0x01)
        target.writeBytes(old)
        val fresh = byteArrayOf(0x45, 0x43, 0x46, 0x44, 0x00, 0x02)

        assertTrue(SettingsLocalCache.update(account, fresh, root))
        assertArrayEquals(fresh, target.readBytes())
        assertTrue(
            "a temporary file was left in the game folder",
            folder.listFiles().orEmpty().none { it.name.endsWith(".tmp") }
        )

        assertTrue(folder.setWritable(false))
        try {
            assertFalse(
                "a write into a read-only folder reported success",
                SettingsLocalCache.update(account, byteArrayOf(9), root)
            )
            assertArrayEquals("the old game copy was truncated", fresh, target.readBytes())
        } finally {
            folder.setWritable(true)
            root.deleteRecursively()
        }
    }
}
