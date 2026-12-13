package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.model.CloudFile
import java.time.Instant

/**
 * The order the settings editor tries the account's settings files in.
 *
 * The game writes only the file for the platform he plays on, and the account keeps the
 * others from older sessions. `ClientSettings.Sav` is often a stale PC file: on his account
 * it was written in March 2024 by Fortnite 28.30, and a file from that version cannot be read
 * by this editor. The file the game wrote last is the one that opens, so that comes first.
 *
 * A file named by the caller is tried first, but the list still holds the other files, so one
 * unreadable file never leaves him with no editor at all.
 */
internal fun settingsFileOrder(
    files: List<CloudFile>,
    chosen: String?,
    defaultName: String
): List<CloudFile> {
    val wanted = chosen?.takeIf { it.isNotBlank() }
    if (wanted != null) {
        val first = files.filter { it.uniqueFilename.equals(wanted, ignoreCase = true) }
        val rest = files.filterNot { it.uniqueFilename.equals(wanted, ignoreCase = true) }
        return first + newestFirst(rest, defaultName)
    }
    return newestFirst(files, defaultName)
}

/** The file the game wrote last first, then the shared file, then the names in order. */
private fun newestFirst(files: List<CloudFile>, defaultName: String): List<CloudFile> =
    files.sortedWith(
        compareByDescending<CloudFile> { writtenAt(it.lastModified) ?: Long.MIN_VALUE }
            .thenBy { if (it.uniqueFilename.equals(defaultName, ignoreCase = true)) 0 else 1 }
            .thenBy { it.uniqueFilename.lowercase() }
    )

/** The moment the game last wrote the file, or null when Epic did not say. */
internal fun writtenAt(text: String?): Long? {
    val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return try {
        Instant.parse(value).toEpochMilli()
    } catch (e: Exception) {
        null
    }
}
