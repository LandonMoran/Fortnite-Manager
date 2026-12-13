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

    /** List the account's settings files and let him pick one. Nothing is opened yet. */
    fun openSettingsEditor() {
        launchWithLoading {
            if (!authRepository.isAuthenticated) {
                // A silent failure is a dead end for a blind player: say it.
                speak(com.fortnitecloudsync.data.SettingsEditorWords.OPEN_NOT_SIGNED_IN)
                log("Not signed in to Epic. Sign in to Epic, then open the editor again.")
                return@launchWithLoading
            }
            speak(com.fortnitecloudsync.data.SettingsEditorWords.LOOKING_FOR_ANY)
            // The list is read every time: a file the game wrote since the last open must
            // be in it, and a list that cannot be read must say so instead of guessing.
            val listed = cloudRepository.listFiles(_state.value.filterRestricted)
            val all = listed.getOrNull()?.first
            if (all == null) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.LIST_FAILED)
                log("The file list could not be read: ${listed.exceptionOrNull()?.message}")
                _state.value = _state.value.copy(
                    settingsPickerOpen = true,
                    settingsFileChoices = emptyList(),
                    settingsPickerNote = com.fortnitecloudsync.data.SettingsEditorWords.LIST_FAILED
                )
                return@launchWithLoading
            }
            val settingsFiles = all.filter {
                isSettingsFileName(it.uniqueFilename) && cloudRepository.isFileAllowed(it.uniqueFilename)
            }
            // The list is shown before anything is opened, and it stays until he picks.
            _state.value = _state.value.copy(
                cloudFiles = all,
                settingsPickerOpen = true,
                settingsFileChoices = settingsFiles,
                settingsPickerNote = if (settingsFiles.isEmpty()) {
                    com.fortnitecloudsync.data.SettingsEditorWords.NOT_FOUND_ANY
                } else {
                    ""
                },
                settingsLoaded = false,
                settingsFileName = ""
            )
            if (settingsFiles.isEmpty()) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_FOUND_ANY)
                return@launchWithLoading
            }
            speak(com.fortnitecloudsync.data.SettingsEditorWords.chooseOne(settingsFiles.size))
        }
    }

    /**
     * Open the file he picked, and only that file.
     *
     * A file that will not read says its own name and leaves the list where it was, so he
     * can pick another. The save writes back to the file opened here.
     */
    fun chooseSettingsFile(fileName: String) {
        launchWithLoading {
            if (!isSettingsFileName(fileName)) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.ONLY_THIS_FILE)
                return@launchWithLoading
            }
            val file = _state.value.settingsFileChoices
                .firstOrNull { it.uniqueFilename.equals(fileName, ignoreCase = true) }
            if (file == null) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_IN_LIST)
                return@launchWithLoading
            }
            log("Downloading ${file.uniqueFilename} to edit.")
            val download = cloudRepository.downloadFile(file.uniqueFilename)
            val bytes = download.getOrNull()
            if (bytes == null) {
                speak(
                    "${file.uniqueFilename} was not opened. " +
                        com.fortnitecloudsync.data.SettingsEditorWords.OPEN_DOWNLOAD_FAILED
                )
                log("${file.uniqueFilename} could not be downloaded: ${download.exceptionOrNull()?.message}")
                return@launchWithLoading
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
                return@launchWithLoading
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
                return@launchWithLoading
            }
            baseSettingsBytes = bytes
            val count = result.tabs.sumOf { tab -> tab.groups.sumOf { it.settings.size } }
            rememberLastSettingsFile(file.uniqueFilename)
            _state.value = _state.value.copy(
                settingsLoaded = true,
                settingsPickerOpen = false,
                settingsTabs = result.tabs,
                settingsChanges = result.changes,
                settingsStatus = result.status,
                settingsFileName = file.uniqueFilename
            )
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
        }
    }

    /** Keep the file he used last, so the picker puts it first next time. */
    private fun rememberLastSettingsFile(fileName: String) {
        settings = settings.copy(settingsLastFile = fileName)
        settingsStore.write(settings)
        _state.value = _state.value.copy(appSettings = settings)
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
                speak(com.fortnitecloudsync.data.SettingsEditorWords.DISCARD_FAILED)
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
            settingsFileName = "",
            settingsPickerOpen = false,
            settingsFileChoices = emptyList(),
            settingsPickerNote = ""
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
            speak(
                com.fortnitecloudsync.data.SettingsEditorWords.savedFrom(
                    _state.value.settingsFileName.ifBlank { SETTINGS_FILE_NAME_VALUE },
                    bytes.size
                )
            )
            // The save is proved, so the close must not warn about unsaved changes.
            closeSettingsEditor(afterSave = true)
            refreshFilesInternal()
        }
    }
}
