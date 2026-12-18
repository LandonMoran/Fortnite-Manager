package com.fortnitecloudsync.data

/**
 * Every sentence the settings editor says, in one place.
 *
 * The editor changes data outside the app, so each sentence says exactly what
 * happened and never claims a save that was not read back. All of them are full
 * sentences: he hears them with TalkBack and never sees a code or a symbol.
 *
 * The game writes one settings file for each platform it has run on, and the
 * account keeps the older ones. `ClientSettings.sav` is the shared name, but a
 * console keeps its own file as well, such as `ClientSettingsXSX.Sav`, and on
 * some accounts the shared file is a stale PC file this reader cannot read. So
 * the editor lists every settings file, he picks one, and only that same file is
 * read and written back.
 */
object SettingsEditorWords {

    /** Said before the files are listed: he hears the list and then chooses one. */
    const val LOOKING_FOR_ANY =
        "Looking in your Epic cloud storage for your Fortnite settings files. Fortnite writes " +
            "one file for each platform it has run on. The editor lists every settings file " +
            "it finds and waits for you to choose one."

    /** No settings file is there at all. */
    const val NOT_FOUND_ANY =
        "No Fortnite settings file is in your Epic cloud storage, so the editor did not open " +
            "and nothing was changed. Open Fortnite once, then open the editor again."

    /** Every settings file was there, and none could be read. */
    const val NONE_READ =
        "None of your settings files could be read, so the editor did not open and nothing " +
            "was changed. Open Fortnite once so it writes a fresh file, then open the editor " +
            "again."

    /** Home's mode button was pressed while a settings save or file load is running. */
    const val WAIT_FOR_EDITOR =
        "Wait for the settings save or file load to finish."

    /** The picker's own heading, drawn and spoken. */
    const val PICKER_HINT =
        "Your Epic account holds these settings files. Choose the one to edit. The file you " +
            "used last is first."

    /** The list is ready: how many files, and that he picks one. */
    fun chooseOne(count: Int): String = when (count) {
        1 -> "Found 1 settings file in your Epic cloud storage. Choose it to edit it."
        else -> "Found $count settings files in your Epic cloud storage. Choose the one to " +
            "edit. The file you used last is first."
    }

    /** The list itself could not be read. Nothing is guessed. */
    const val LIST_FAILED =
        "Your Epic cloud storage could not be read, so no settings file is listed and nothing " +
            "was opened. Try again."

    /** The fresh read failed, so the picker lists the last good list and still lets him choose. */
    const val CACHED_LIST_NOTE =
        "Your Epic cloud storage could not be read just now, so this is the list from your " +
            "last check. Choose a file to edit, or try again."

    /** A name that is not in the list he was shown. */
    const val NOT_IN_LIST =
        "That file is not in the list, so nothing was opened. Choose a file from the list."

    /** A name that is not a settings file was asked for: refuse it before anything is read. */
    const val ONLY_THIS_FILE =
        "Only a Fortnite settings file can be edited here. Nothing was opened, and no other " +
            "file is read or written."

    /** The file is there but cannot be read as a settings file. Nothing is written. */
    const val WRONG_FILE =
        "That file is not a settings file this editor can read, so nothing was changed. " +
            "Open Fortnite once so it writes a fresh file, then open the editor again."

    /** The app's own settings data is missing, so no file can be read. */
    const val SETTINGS_DATA_NOT_READY =
        "The app's settings data is not ready, so the editor did not open and nothing was changed. " +
            "Restart the app, then open the editor again."

    /** The editor opened, and the file it holds. A count is said only when it was read. */
    fun opened(settings: Int, tabs: Int): String = openedFrom("ClientSettings.sav", settings, tabs)

    /** The editor opened on [fileName], the file the save will write back. */
    fun openedFrom(fileName: String, settings: Int, tabs: Int): String = when {
        settings <= 0 -> "Opened $fileName. The editor holds the file, but it read no settings."
        else -> {
            val settingWord = if (settings == 1) "1 setting" else "$settings settings"
            val tabWord = if (tabs == 1) "1 tab" else "$tabs tabs"
            "Opened $fileName. It holds $settingWord in $tabWord."
        }
    }

    /** The editor did not open, and why, in one sentence each. */
    const val OPEN_NOT_SIGNED_IN =
        "Not signed in to Epic, so the settings editor did not open. Sign in to Epic, then " +
            "open the editor again."

    const val OPEN_DOWNLOAD_FAILED =
        "The settings file could not be downloaded, so the editor did not open and nothing " +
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

    /** The draft was discarded after Epic may have taken an unconfirmed upload. */
    const val DISCARDED_UNCONFIRMED =
        "Your changes are discarded. The draft is back to the downloaded file. Epic may still " +
            "hold the earlier upload, so open the editor again to check your Epic copy."

    const val DISCARD_FAILED =
        "Your changes were not discarded, so they are still here. Nothing was saved."

    /** The editor was closed with changes that were never saved. */
    const val CLOSED_UNSAVED =
        "The settings editor is closed. Your changes were not saved, and the file in your " +
            "Epic account is as it was."

    /** The editor was closed after Epic took the upload but the read-back failed. */
    const val CLOSED_UNCONFIRMED =
        "The settings editor is closed. Epic took the upload, but the save is not confirmed. " +
            "Open the editor again to check what Epic has."

    /** The backup failed before the upload, so the save stopped. */
    const val BACKUP_FAILED =
        "Your previous settings could not be backed up, so nothing was saved and your Epic " +
            "account was unchanged."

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

    /** Epic took the upload, but the listing could not be read back. */
    const val READ_BACK_FAILED =
        "Epic took the upload, but the read-back failed, so the save is not confirmed. " +
            "Reload the settings to check what Epic has."

    /** The upload failed without an answer, so Epic may or may not hold the new file. */
    const val UPLOAD_UNCONFIRMED =
        "Epic did not answer the upload, so the save may or may not have reached Epic. " +
            "Open the editor again to check what Epic has."

    /** Epic took the file but the read-back did not prove it. */
    fun notProven(): String =
        "Epic accepted the file, but reading it back did not prove the change, so it is not " +
            "confirmed. Open the editor again to check the value."

    /** He asked where his backup is, and there is none yet. */
    const val NO_BACKUP =
        "There is no settings backup yet. A backup of the file you replace is kept before " +
            "every save."

    /** The newest backup could not be read, so its name is unknown. */
    const val BACKUP_READ_FAILED =
        "Your newest settings backup could not be read, so its name is not known."

    /** Where his newest backup is. The name holds the time and the hash, never his account. */
    fun backupAt(name: String): String =
        "Your newest settings backup is $name, in this app's own storage. The last " +
            "${SettingsBackupStore.KEPT} are kept."

    /** The read-back proved the save, and the file is the size it was built at. */
    fun saved(bytes: Int): String =
        "Saved. Epic now holds your edited file, ${spokenSize(bytes)}."

    /** The read-back proved the save of the file he picked, and names that file. */
    @Suppress("UNUSED_PARAMETER")
    fun savedFrom(fileName: String, bytes: Int): String =
        "$fileName saved to your Epic account."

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

}
