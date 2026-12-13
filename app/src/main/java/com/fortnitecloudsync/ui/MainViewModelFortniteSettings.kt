package com.fortnitecloudsync.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.AppBackend
import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.AppSettingsStore
import com.fortnitecloudsync.data.AuthRepository
import com.fortnitecloudsync.data.CloudStorageRepository
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeCatalog
import com.fortnitecloudsync.data.GameMode
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.SharedPreferencesAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingsGroup
import com.fortnitecloudsync.data.model.SettingsTab
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.UrlConnectionTransport as DiscoveryTransport
import com.fortnitecloudsync.eosparties.AcceptPartyInvite
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.FetchPartyState
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.eosparties.InvitePartyMember
import com.fortnitecloudsync.eosparties.KickPartyMember
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyInvite
import com.fortnitecloudsync.eosparties.PartyJoinRequest
import com.fortnitecloudsync.eosparties.PartyState
import com.fortnitecloudsync.eosparties.PromotePartyMember
import com.fortnitecloudsync.eosparties.RequestToJoinParty
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.partysocial.ChatApi
import com.fortnitecloudsync.partysocial.ChatException
import com.fortnitecloudsync.partysocial.ChatKey
import com.fortnitecloudsync.partysocial.ChatKeyStore
import com.fortnitecloudsync.partysocial.ChatMessage
import com.fortnitecloudsync.partysocial.EpicChat
import com.fortnitecloudsync.partysocial.Whisper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The Fortnite settings file: open the editor, change one setting, save it. */
abstract class MainViewModelFortniteSettings(application: Application) : MainViewModelFiles(application) {

    // Fortnite's own settings, edited outside the game -----------------------------------------

    /** Download one of the account's settings files and open the editor on it.
     *
     * An account can have more than one settings file. `ClientSettings.Sav` is shared by
     * all platforms; a console keeps its own as well, such as `ClientSettingsXSX.Sav` on an
     * Xbox. [fileName] picks the one to try first. Without it the newest file is tried first,
     * because that is the file the game wrote last. The first file the reader can read is the
     * one the editor holds, and the edit goes back to that same file. */
    fun openSettingsEditor(fileName: String? = null) {
        launchWithLoading {
            if (!authRepository.isAuthenticated) {
                // A silent failure is a dead end for a blind player: say it.
                speak(com.fortnitecloudsync.data.SettingsEditorWords.OPEN_NOT_SIGNED_IN)
                log("Not signed in to Epic. Sign in to Epic, then open the editor again.")
                return@launchWithLoading
            }
            // A name that is not a settings file is refused before anything is read.
            if (fileName != null && !isSettingsFileName(fileName)) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.ONLY_THIS_FILE)
                return@launchWithLoading
            }
            // The list can still be empty on a fresh launch. An empty list would say the
            // account has no settings file when it has several.
            if (_state.value.cloudFiles.isEmpty()) refreshFilesInternal()
            speak(com.fortnitecloudsync.data.SettingsEditorWords.LOOKING_FOR_ANY)
            val settingsFiles = _state.value.cloudFiles
                .filter { isSettingsFileName(it.uniqueFilename) && cloudRepository.isFileAllowed(it.uniqueFilename) }
            if (settingsFiles.isEmpty()) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_FOUND_ANY)
                return@launchWithLoading
            }
            // The game writes one file for each platform it has run on, and the older files
            // stay. A file this reader cannot read must not stop the editor: every file is
            // tried, newest first, and the first one that reads is the one opened.
            for (file in settingsFileOrder(settingsFiles, fileName, SETTINGS_FILE_NAME_VALUE)) {
                log("Downloading ${file.uniqueFilename} to edit.")
                val download = cloudRepository.downloadFile(file.uniqueFilename)
                val bytes = download.getOrNull()
                if (bytes == null) {
                    speak(
                        "${file.uniqueFilename} was not opened. " +
                            com.fortnitecloudsync.data.SettingsEditorWords.OPEN_DOWNLOAD_FAILED
                    )
                    log("${file.uniqueFilename} could not be downloaded: ${download.exceptionOrNull()?.message}")
                    continue
                }
                val size = cloudRepository.formatSize(bytes.size.toLong())
                val result = try {
                    withContext(Dispatchers.IO) { AppBackend.openFortniteSettings(bytes) }
                } catch (e: Exception) {
                    speak(
                        "${file.uniqueFilename} was not opened. " +
                            com.fortnitecloudsync.data.SettingsEditorWords.OPEN_FAILED
                    )
                    log("The settings editor could not open the file: ${e.message ?: "unknown error"}")
                    continue
                }
                if (!result.ok) {
                    // A bad header or an unknown version stops here. A partial file is
                    // never written back over a good one.
                    speak(
                        "${file.uniqueFilename} was not opened. " +
                            com.fortnitecloudsync.data.SettingsEditorWords.WRONG_FILE
                    )
                    val reason = result.error
                    if (!reason.isNullOrBlank()) log("The reader said: $reason")
                    continue
                }
                baseSettingsBytes = bytes
                val count = result.tabs.sumOf { tab -> tab.groups.sumOf { it.settings.size } }
                // The editor opened: say which file it holds, and how much it read.
                speak(
                    com.fortnitecloudsync.data.SettingsEditorWords.openedFrom(
                        file.uniqueFilename, count, result.tabs.size
                    )
                )
                // A file that stopped partway says where it stopped, in the same breath.
                val refusal = com.fortnitecloudsync.data.SettingsEditorWords.PARTIAL_SAVE_REFUSED
                if ((result.status ?: "").contains(refusal)) {
                    speak(result.status.substringBefore(refusal).trim())
                }
                log("Your Fortnite settings are ready from ${file.uniqueFilename}: $count settings in ${result.tabs.size} tabs, $size.")
                _state.value = _state.value.copy(
                    settingsLoaded = true,
                    settingsTabs = result.tabs,
                    settingsChanges = result.changes,
                    settingsStatus = result.status,
                    settingsFileName = file.uniqueFilename
                )
                return@launchWithLoading
            }
            speak(com.fortnitecloudsync.data.SettingsEditorWords.NONE_READ)
        }
    }

    /** Change one setting in the draft. Nothing is uploaded until saveSettings(). */
    fun applySetting(settingId: String, value: String) {
        launchWithLoading {
            // The old value, read before the change, so the sentence can hold both.
            val before = _state.value.settingsTabs
                .flatMap { tab -> tab.groups }
                .flatMap { group -> group.settings }
                .firstOrNull { it.id == settingId }
            val delta = try {
                withContext(Dispatchers.IO) { AppBackend.applyFortniteSetting(settingId, value) }
            } catch (e: Exception) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_CHANGED)
                log("That setting did not change: ${e.message ?: "unknown error"}")
                return@launchWithLoading
            }
            if (!delta.ok) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_CHANGED)
                log(delta.error ?: "That setting did not change. Choose the value again.")
                return@launchWithLoading
            }
            // The backend sends back only the settings that changed, so replace those rows
            // and leave the rest of the list (and the screen) alone.
            val changedLabels = delta.changes.toSet()
            val updates = LinkedHashMap<String, FortniteSetting>()
            delta.tabs.forEach { tab ->
                tab.groups.forEach { group ->
                    group.settings.forEach { setting ->
                        updates[setting.id] = setting.copy(changed = setting.label in changedLabels)
                    }
                }
            }
            val tabs = if (updates.isEmpty()) {
                _state.value.settingsTabs
            } else {
                _state.value.settingsTabs.map { tab ->
                    SettingsTab(
                        name = tab.name,
                        groups = tab.groups.map { group ->
                            SettingsGroup(
                                heading = group.heading,
                                settings = group.settings.map { setting ->
                                    updates[setting.id] ?: setting
                                }
                            )
                        }
                    )
                }
            }
            _state.value = _state.value.copy(
                settingsTabs = tabs,
                settingsChanges = delta.changes,
                settingsStatus = delta.status
            )
            // This change needs to be said when he changes it, and only when he
            // changes it: the name in full words, the old value and the new one.
            val after = updates[settingId]
                ?: _state.value.settingsTabs
                    .flatMap { tab -> tab.groups }
                    .flatMap { group -> group.settings }
                    .firstOrNull { it.id == settingId }
            speak(
                com.fortnitecloudsync.data.SettingsEditorWords.change(
                    name = after?.label ?: before?.label.orEmpty(),
                    was = before?.value.orEmpty(),
                    now = after?.value.orEmpty()
                )
            )
            if (delta.ms > 120.0) {
                log("The settings change took ${delta.ms} milliseconds.")
            }
        }
    }

    fun discardSettings() {
        launchWithLoading {
            val result = try {
                withContext(Dispatchers.IO) { AppBackend.discardFortniteSettings() }
            } catch (e: Exception) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.DISCARD_FAILED)
                log("Your changes were not discarded: ${e.message ?: "unknown error"}")
                return@launchWithLoading
            }
            if (!result.ok) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.DISCARDER_FAILED_PLACEHOLDER)
                log(result.error ?: "Your changes were not discarded. Try again.")
                return@launchWithLoading
            }
            _state.value = _state.value.copy(
                settingsTabs = result.tabs,
                settingsChanges = result.changes,
                settingsStatus = result.status
            )
            speak(com.fortnitecloudsync.data.SettingsEditorWords.DISCARDED)
            log("Your changes are discarded. The file is as you downloaded it.")
        }
    }

    fun closeSettingsEditor(afterSave: Boolean = false) {
        // Changes that were never saved must be named, unless this close follows a
        // proved save: then there is nothing to warn him about.
        if (!afterSave && _state.value.settingsLoaded && _state.value.settingsChanges.isNotEmpty()) {
            speak(com.fortnitecloudsync.data.SettingsEditorWords.CLOSED_UNSAVED)
        }
        if (_state.value.settingsLoaded) {
            runCatching { AppBackend.closeFortniteSettings() }
                .onFailure { e -> log("The settings editor did not close cleanly: ${e.message}") }
        }
        baseSettingsBytes = null
        _state.value = _state.value.copy(
            settingsLoaded = false,
            settingsTabs = emptyList(),
            settingsChanges = emptyList(),
            settingsStatus = "",
            settingsFileName = ""
        )
    }

    /** Write the edited file to Epic's cloud storage, after keeping a backup of the old one. */
    fun saveSettings(context: Context) {
        if (_state.value.settingsChanges.isEmpty()) {
            speak(com.fortnitecloudsync.data.SettingsEditorWords.NOTHING_TO_SAVE)
            log("No changes to save.")
            return
        }
        speak(com.fortnitecloudsync.data.SettingsEditorWords.beforeSave())
        launchWithLoading {
            val bytes = try {
                withContext(Dispatchers.IO) { AppBackend.buildFortniteSettingsFile() }
            } catch (e: Exception) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.BUILD_FAILED)
                log("The settings file was not built: ${e.message ?: "unknown error"}")
                return@launchWithLoading
            }
            val upload = cloudRepository.uploadFile(_state.value.settingsFileName.ifBlank { SETTINGS_FILE_NAME_VALUE }, bytes)
            if (upload.isFailure) {
                // Nothing was replaced: his account still holds the old file and the
                // editor keeps his changes, so he can try again.
                speak(com.fortnitecloudsync.data.SettingsEditorWords.SAVE_FAILED)
                val reason = upload.exceptionOrNull()?.message
                if (!reason.isNullOrBlank()) log("The service said: $reason")
                return@launchWithLoading
            }
            // A write is not a result. Read the file again and compare it to the
            // bytes that were built, and say saved only when they are the same.
            val readBack = cloudRepository.downloadFile(
                _state.value.settingsFileName.ifBlank { SETTINGS_FILE_NAME_VALUE }
            )
            if (readBack.getOrNull()?.contentEquals(bytes) != true) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.notProven())
                return@launchWithLoading
            }
            // All or nothing: the only file written on this phone is the backup,
            // and it is written after the save is proved, never before it.
            val base = baseSettingsBytes
            if (base != null) {
                val backupName = _state.value.settingsFileName.ifBlank { SETTINGS_FILE_NAME_VALUE } + ".bak"
                DownloadSaver.save(context, backupName, base)
                    .onSuccess { log("Your previous settings are backed up at: $it") }
                    .onFailure { e -> log("The backup was not written: ${e.message}") }
            }
            speak(com.fortnitecloudsync.data.SettingsEditorWords.saved(bytes.size))
            // The save is proved, so the close must not warn about unsaved changes.
            closeSettingsEditor(afterSave = true)
            refreshFilesInternal()
        }
    }
}
