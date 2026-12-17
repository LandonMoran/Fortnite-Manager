package com.fortnitecloudsync.data

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The game's own copy of the settings file, at `Saved/Cloud/<account id>/ClientSettings.Sav`.
 *
 * Fortnite reads that copy on the PC it runs on, so a save that leaves it alone makes the game
 * download the old file again. The folder is only there on a PC: on Android it does not exist,
 * and then this does nothing and says nothing.
 */
object SettingsLocalCache {

    /** Write [bytes] to the game's copy when its folder exists. True when a file was written. */
    fun update(accountId: String, bytes: ByteArray, localAppData: File? = defaultRoot()): Boolean {
        val root = localAppData ?: return false
        if (!ACCOUNT.matches(accountId)) return false
        val folder = File(File(File(File(root, "FortniteGame"), "Saved"), "Cloud"), accountId)
        if (!folder.isDirectory) return false
        val target = File(folder, "ClientSettings.Sav")
        return runCatching {
            // Write beside the target, then replace it atomically so a full disk
            // or an interruption never leaves a truncated game file.
            val temp = Files.createTempFile(folder.toPath(), "ClientSettings-", ".Sav.tmp")
            try {
                Files.write(temp, bytes)
                try {
                    Files.move(
                        temp,
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                    )
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (e: Exception) {
                runCatching { Files.deleteIfExists(temp) }
                throw e
            }
        }.isSuccess
    }

    /** The PC's local app data folder. Android has none, so this is null there. */
    private fun defaultRoot(): File? =
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File)

    /** An Epic account id is 32 hex characters, so a path is never built from anything else. */
    private val ACCOUNT = Regex("[0-9a-fA-F]{32}")
}
