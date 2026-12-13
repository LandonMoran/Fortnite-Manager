/**
 * The settings editor, in Kotlin.
 *
 * This is the Kotlin replacement for `fortnite_settings_backend.py` and answers with the same
 * JSON text, so the app's parser and screens do not change:
 *
 * * [openSettings] reads a ClientSettings.Sav from cloud storage and builds the editor state.
 * * [applySetting] changes one setting and answers with the rows whose value changed.
 * * [discardChanges] starts again from the file as it was downloaded.
 * * [buildFile] returns the edited file, ready to upload.
 *
 * Fortnite saves only values that differ from its defaults, so choosing the game default removes
 * the setting from the file again.
 */
package com.fortnitecloudsync.data.bridge

import com.fortnitecloud.settings.SettingsCatalog
import com.fortnitecloud.settings.SettingsView
import com.fortnitecloud.settings.SettingsValueError
import com.fortnitecloud.settings.parseFileRecovering
import com.fortnitecloud.settings.stoppedAtSentence
import com.fortnitecloudsync.data.SettingsEditorWords
import java.io.File

object SettingsBridge {

    /** Everything the editor keeps between calls, as `_session` does on the Python side. */
    private class Session(
        val raw: ByteArray,
        var draft: com.fortnitecloud.settings.SettingsFile,
        val view: SettingsView,
        var entries: List<String, Any?>>,
        var values: Map<String, Any?>,
        val initial: Map<String, Any?>,
        /** True when the file stopped partway and the rest could not be read. */
        val partial: Boolean = false,
        /** How many settings were kept before the read stopped, or 0 for a whole file. */
        val kept: Int = 0,
    )

    private val lock = Any()

    @Volatile
    private var session: Session? = null

    /** Where `client_settings_schema_4230.json` and `client_settings_defaults.json` live. */
    fun configure(dataDirectory: File) {
        SettingsCatalog.dataDirectory = dataDirectory.toPath()
    }
}