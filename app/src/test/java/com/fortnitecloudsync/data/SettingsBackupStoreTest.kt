package com.fortnitecloudsync.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.Date

/** The replaced settings files: kept before the upload, the last 10, never his account id. */
class SettingsBackupStoreTest {

    private fun store(): SettingsBackupStore =
        SettingsBackupStore(Files.createTempDirectory("settings-backups").toFile())

    private val sha = "112b12cb7a1b2c3d4e5f60718293a4b5c6d7e8f9"

    @Test
    fun a_backup_keeps_the_bytes_and_names_the_time_and_the_hash() {
        val store = store()
        val bytes = byteArrayOf(0x45, 0x43, 0x46, 0x44, 0x00, 0x01)
        val file = store.save(bytes, sha, Date(1_700_000_000_000L))
        assertTrue("the backup was not written", file.isFile)
        assertArrayEquals(bytes, file.readBytes())
        assertTrue(
            "the name does not hold the time and the hash: ${file.name}",
            Regex("ClientSettings-\\d{8}-\\d{6}-[0-9a-f]{8}\\.Sav").matches(file.name)
        )
        assertTrue("the hash is not in the name", file.name.contains(sha.take(8)))
    }

    @Test
    fun only_the_last_ten_backups_are_kept() {
        val store = store()
        val names = (0 until 12).map { index ->
            store.save(byteArrayOf(index.toByte()), sha, Date(1_700_000_000_000L + index * 1000L)).name
        }
        val kept = store.backups()
        assertEquals("the store kept ${kept.size} backups", SettingsBackupStore.KEPT, kept.size)
        assertTrue("the oldest backup was kept", kept.none { it.name == names[0] })
        assertTrue("the second oldest backup was kept", kept.none { it.name == names[1] })
        assertTrue("the newest backup was deleted", kept.any { it.name == names[11] })
    }

    @Test
    fun the_newest_backup_is_the_one_it_names() {
        val store = store()
        assertNull("a backup was found before any was written", store.latest())
        store.save(byteArrayOf(1), sha, Date(1_700_000_000_000L))
        val newest = store.save(byteArrayOf(2), sha, Date(1_700_000_001_000L))
        val latest = store.latest()
        assertNotNull(latest)
        assertEquals(newest.name, latest?.name)
    }

    @Test
    fun a_folder_with_no_backups_answers_nothing() {
        val store = SettingsBackupStore(Files.createTempDirectory("empty-backups").toFile())
        assertTrue(store.backups().isEmpty())
        assertFalse(store.latest() != null)
    }
}
