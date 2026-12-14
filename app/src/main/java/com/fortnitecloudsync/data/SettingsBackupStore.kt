package com.fortnitecloudsync.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The replaced settings files, kept before every upload.
 *
 * A name holds the time and the first 8 characters of the file's SHA-1, never the account id,
 * so a name can be read aloud without saying who he is. The last [KEPT] files are kept and the
 * older ones are deleted, as FA11y does with `BACKUPS_KEPT = 10`.
 */
class SettingsBackupStore(private val directory: File) {

    /** Write [bytes] as a backup and return the file. Backups past [KEPT] are deleted. */
    fun save(bytes: ByteArray, sha1: String, now: Date = Date()): File {
        directory.mkdirs()
        val file = File(directory, "ClientSettings-${stamp(now)}-${sha1.take(8)}.Sav")
        file.writeBytes(bytes)
        backups().dropLast(KEPT).forEach { old -> runCatching { old.delete() } }
        return file
    }

    /** The newest backup, or null when there is none. */
    fun latest(): File? = backups().lastOrNull()

    /** Every backup, oldest first. */
    fun backups(): List<File> =
        directory
            .listFiles { file -> file.isFile && file.name.startsWith(PREFIX) && file.name.endsWith(SUFFIX) }
            ?.sortedBy { it.name }
            .orEmpty()

    private fun stamp(now: Date): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)

    companion object {
        /** How many backups are kept. */
        const val KEPT = 10

        /** The folder inside the app's own storage. */
        const val FOLDER = "fortnite-settings-backups"

        private const val PREFIX = "ClientSettings-"
        private const val SUFFIX = ".Sav"
    }
}
