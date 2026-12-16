package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SettingsEditorWords
import com.fortnitecloudsync.data.model.CloudFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One row of the settings file picker: the file, and the sentence TalkBack says. */
data class SettingsFileRow(
    val name: String,
    val spoken: String,
    val lastUsed: Boolean
)

/**
 * The rows of the settings file picker, in the order he hears them.
 *
 * The file he used last comes first, so it is one move away. After it the files come
 * newest first, and the shared name wins a tie. Nothing is opened here: these rows are
 * only a list until he picks one.
 */
internal fun settingsFileRows(
    files: List<CloudFile>,
    lastUsed: String?,
    defaultName: String
): List<SettingsFileRow> =
    settingsFileOrder(files, lastUsed, defaultName).map { file ->
        SettingsFileRow(
            name = file.uniqueFilename,
            spoken = settingsFileRowLine(file, lastUsed),
            lastUsed = file.uniqueFilename.equals(lastUsed?.trim(), ignoreCase = true)
        )
    }

/**
 * One row, in words: the name, the size and when the game last wrote it.
 *
 * No byte count and no id: a size is said as `24.1 kilobytes`, and a date as
 * `12 December 2026`. A date Epic did not give is said as unknown, never guessed.
 */
internal fun settingsFileRowLine(file: CloudFile, lastUsed: String?): String {
    val size = SettingsEditorWords.spokenSize(
        file.length.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    )
    val written = writtenAt(file.lastModified)?.let { millis ->
        "Written on " + DATE.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
    } ?: "Written at a time Epic did not say"
    val last = if (file.uniqueFilename.equals(lastUsed?.trim(), ignoreCase = true)) {
        " The file you used last."
    } else {
        ""
    }
    return "${file.uniqueFilename}. $size. $written.$last"
}

/** The date a row says, in words: `12 December 2026`. */
private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US)
