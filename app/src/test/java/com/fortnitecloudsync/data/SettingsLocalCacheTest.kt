package com.fortnitecloudsync.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The game's own copy at `Saved/Cloud/<account id>/ClientSettings.Sav`, and its absence. */
class SettingsLocalCacheTest {

    private val account = "0123456789abcdef0123456789abcdef"

    private fun root(): File = Files.createTempDirectory("local-app-data").toFile()

    private fun gameFolder(root: File): File =
        File(File(File(File(root, "FortniteGame"), "Saved"), "Cloud"), account)

    @Test
    fun the_games_copy_is_written_when_its_folder_exists() {
        val root = root()
        val folder = gameFolder(root)
        assertTrue("the test folder was not made", folder.mkdirs())
        val bytes = byteArrayOf(0x45, 0x43, 0x46, 0x44, 0x00, 0x02)
        assertTrue(SettingsLocalCache.update(account, bytes, root))
        assertArrayEquals(bytes, File(folder, "ClientSettings.Sav").readBytes())
    }

    @Test
    fun nothing_is_written_when_the_folder_is_absent() {
        val root = root()
        assertFalse(SettingsLocalCache.update(account, byteArrayOf(1), root))
        assertFalse(
            "a folder was made where none existed",
            File(root, "FortniteGame").exists()
        )
    }

    @Test
    fun nothing_is_written_when_there_is_no_pc_folder_at_all() {
        assertFalse(SettingsLocalCache.update(account, byteArrayOf(1), null))
    }

    @Test
    fun a_name_that_is_not_an_account_id_is_refused() {
        val root = root()
        assertTrue(gameFolder(root).mkdirs())
        assertFalse(SettingsLocalCache.update("../../etc", byteArrayOf(1), root))
        assertFalse(SettingsLocalCache.update("", byteArrayOf(1), root))
    }
}
