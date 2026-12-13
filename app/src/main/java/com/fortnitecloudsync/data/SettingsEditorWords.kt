package com.fortnitecloudsync.data

/**
 * Every sentence the settings editor says, in one place.
 *
 * The editor changes data outside the app, so each sentence says exactly what
 * happened and never claims a save that was not read back. All of them are full
 * sentences: he hears them with TalkBack and never sees a code or a symbol.
 *
 * There is one file, and only one: `ClientSettings.sav`, the name the Python
 * original reads and writes. Nothing here offers a second path or a fallback
 * name, because a second name is how a save lands in the wrong file.
 */
object SettingsEditorWords {

    /** The one file the editor reads and writes. */
    const val FILE_NAME = "ClientSettings.sav"

    /** Said before the file list opens: which file it is looking for. */
    const val LOOKING_FOR =
        "Looking for ClientSettings.sav in your Epic cloud storage. That is the one file " +
            "the settings editor reads and writes."

    /** The file is not there: say so, and say where the editor expects it. */
    const val NOT_FOUND =
        "ClientSettings.sav is not in your Epic cloud storage. The editor expects it at the " +
            "top level of your account, under the name ClientSettings.sav, because Fortnite " +
            "writes it there. Files that Epic marks as restricted are hidden from this list. " +
            "Nothing was opened."

    /** A name other than the one file was asked for. */
    const val ONLY_THIS_FILE =
        "Only ClientSettings.sav can be edited here. Nothing was opened, and no other file " +
            "is read or written."

    /** The file is there but cannot be read as a settings file. Nothing is written. */
    const val WRONG_FILE =
        "That file is not a settings file this editor can read, so nothing was changed. " +
            "Open Fortnite once so it writes a fresh file, then open the editor again."

    /** The editor opened, and the file it holds. A count is said only when it was read. */
    fun opened(settings: Int, tabs: Int): String = when {
        settings <= 0 -> "Opened ClientSettings.sav. The editor holds the file, but it read no settings."
        tabs == 1 -> "Opened ClientSettings.sav. It holds $settings settings in 1 tab."
        else -> "Opened ClientSettings.sav. It holds $settings settings in $tabs tabs."
    }

    /** The editor did not open, and why, in one sentence each. */
    const val OPEN_NOT_SIGNED_IN =
        "Not signed in to Epic, so the settings editor did not open. Sign in to Epic, then " +
            "open the editor again."

    const val OPEN_DOWNLOAD_FAILED =
        "ClientSettings.sav could not be downloaded, so the editor did not open and nothing " +
            "was changed. Check your connection, then try again."

    const val OPEN_FAILED =
        "The settings editor could not read that file, so it did not open and nothing was " +
            "changed."

    /** A change he asked for did not happen. The backend's own words stay in the log. */
    const val NOT_CHANGED =
        "That setting did not change, so nothing was changed. Choose the value again."

    /** The draft was thrown away. */
    const val DISCARDED =
        "Your changes are discarded. Nothing was saved, and the file is as you downloaded it."

    const val DISCARD_FAILED =
        "Your changes were not discarded, so they are still here. Nothing was saved."

    /** The editor was closed with changes that were never saved. */
    const val CLOSED_UNSAVED =
        "The settings editor is closed. Your changes were not saved, and the file in your " +
            "Epic account is as it was."

    /** A save he asked for could not even start. */
    const val NOTHING_TO_SAVE =
        "There is nothing to save, because no setting has changed yet."

    const val BUILD_FAILED =
        "The edited file could not be built, so nothing was saved and nothing in your Epic " +
            "account was changed."

    /**
     * A file that stopped partway lists the settings before the stop and nothing after it.
     * Writing it back would delete every setting that was not read, so a save is refused.
     */
    const val PARTIAL_SAVE_REFUSED =
        "This file cannot be saved here, because part of it could not be read and a save " +
            "would drop the settings after that part. Nothing was saved, and your Epic " +
            "account is unchanged."

    /** Said before every save, every time. */
    const val CLOSE_FORTNITE =
        "Close Fortnite before you save, or Fortnite writes its own copy over your change."

    /** The Python's own note about an upload, in one sentence. */
    const val REPLACES =
        "Saving replaces the copy already in your Epic account. The new file has the same name."

    /**
     * Said once, right before every save. Both warnings in one utterance, so the
     * second one cannot replace the first before it is heard.
     */
    fun beforeSave(): String = CLOSE_FORTNITE + " " + REPLACES

    /** The upload itself failed. Nothing in his account changed. */
    const val SAVE_FAILED =
        "The save failed, so nothing in your Epic account was changed and your changes are " +
            "still here to try again."

    /** Epic took the file but the read-back did not prove it. */
    fun notProven(): String =
        "Epic accepted the file, but reading it back did not prove the change, so it is not " +
            "confirmed. Open the editor again to check the value."

    /** The read-back proved the save, and the file is the size it was built at. */
    fun saved(bytes: Int): String =
        "Saved. Epic now holds your edited file, ${spokenSize(bytes)}."

    /**
     * One changed setting: its name in full words, the value it had, and the
     * value it has now. A value that was not read says so instead of a guess.
     */
    fun change(name: String, was: String, now: String): String {
        val title = name.ifBlank { "That setting" }
        val old = was.ifBlank { "not read" }
        val new = now.ifBlank { "not read" }
        return "$title. It was $old. It is now $new."
    }

    /** A size a person can hear: `2 kilobytes`, never a raw byte count. */
    fun spokenSize(bytes: Int): String = when {
        bytes >= 1024 * 1024 -> {
            val mb = bytes / (1024.0 * 1024.0)
            String.format(java.util.Locale.US, "%.1f megabytes", mb)
        }
        bytes >= 1024 -> {
            val kb = bytes / 1024.0
            String.format(java.util.Locale.US, "%.1f kilobytes", kb)
        }
        bytes == 1 -> "1 byte"
        else -> "$bytes bytes"
    }

    /** True only for the one file name, in any case the service uses. */
    fun isTheFile(name: String): Boolean =
        name.trim().equals(FILE_NAME, ignoreCase = true)
}
