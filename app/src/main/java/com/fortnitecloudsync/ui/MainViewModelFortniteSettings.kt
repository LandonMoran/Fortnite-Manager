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
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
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
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The Fortnite settings file: open the editor, change one setting, save it. */
abstract class MainViewModelFortniteSettings(application: Application) : MainViewModelShell(application) {

    init {
        // The settings reader writes one line for each part it could not read, and one line
        // for each hidden setting, to the Log screen.
        com.fortnitecloud.settings.SettingsLog.sink = { line -> log(line) }
    }

    // Fortnite's own settings, edited outside the game -----------------------------------------

    /** List the account's settings files and let him pick one. Nothing is opened yet. */
    fun openSettingsEditor() {
        val gen = sessionGeneration
        val pick = settingsPickRequest
        launchWithSettingsBusy {
            val authed = withContext(Dispatchers.IO) { authRepository.isAuthenticated }
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            if (pick != settingsPickRequest) return@launchWithSettingsBusy
            if (!authed) {
                // A silent failure is a dead end for a blind player: say it.
                speak(com.fortnitecloudsync.data.SettingsEditorWords.OPEN_NOT_SIGNED_IN)
                log("Not signed in to Epic. Sign in to Epic, then open the editor again.")
                return@launchWithSettingsBusy
            }
            speak(com.fortnitecloudsync.data.SettingsEditorWords.LOOKING_FOR_ANY)
            // The list is read every time: a file the game wrote since the last open must
            // be in it, and a list that cannot be read must say so instead of guessing.
            val listed = withContext(Dispatchers.IO) {
                cloudRepository.listFiles(filterRestricted = true)
            }
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            if (pick != settingsPickRequest) return@launchWithSettingsBusy
            if (_state.value.settingsPane != SettingsPane.FORTNITE) return@launchWithSettingsBusy
            val all = listed.getOrNull()?.first
            if (all == null) {
                val failure = listed.exceptionOrNull()
                // Keep the real failure in the log so a transient cloud or session fault
                // can be told apart from a wrong account or a missing file.
                log(
                    "The file list could not be read: " +
                        (failure?.message ?: failure?.javaClass?.simpleName ?: "unknown error")
                )
                // A dead saved sign-in or a refused action says its own sentence, never
                // the generic "could not be read" line.
                val reason = cloudRepository.downloadFailureSentence(failure)
                    ?: Session.lastFailureSentence()
                if (reason != null) {
                    _state.value = _state.value.copy(
                        settingsPickerOpen = true,
                        settingsFileChoices = emptyList(),
                        settingsPickerNote = reason,
                        settingsLoaded = false,
                        settingsFileName = ""
                    )
                    speak(reason)
                    return@launchWithSettingsBusy
                }
                // A failed fresh read must not remove his selector. If the app already
                // holds a good list from Home, filter it the same way and let him choose
                // from it, with a note that this is the last list and Try again is there.
                val cachedFiles = settingsFilesForPicker(_state.value.cloudFiles) {
                    cloudRepository.isFileAllowed(it)
                }
                if (cachedFiles.isNotEmpty()) {
                    _state.value = _state.value.copy(
                        settingsPickerOpen = true,
                        settingsFileChoices = cachedFiles,
                        settingsPickerNote = com.fortnitecloudsync.data.SettingsEditorWords.CACHED_LIST_NOTE,
                        settingsLoaded = false,
                        settingsFileName = ""
                    )
                    speak(com.fortnitecloudsync.data.SettingsEditorWords.CACHED_LIST_NOTE)
                    return@launchWithSettingsBusy
                }
                speak(com.fortnitecloudsync.data.SettingsEditorWords.LIST_FAILED)
                _state.value = _state.value.copy(
                    settingsPickerOpen = true,
                    settingsFileChoices = emptyList(),
                    settingsPickerNote = com.fortnitecloudsync.data.SettingsEditorWords.LIST_FAILED
                )
                return@launchWithSettingsBusy
            }
            val settingsFiles = settingsFilesForPicker(all) {
                cloudRepository.isFileAllowed(it)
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
                return@launchWithSettingsBusy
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
        settingsPickRequest += 1
        val request = settingsPickRequest
        val gen = sessionGeneration
        launchWithSettingsBusy {
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            if (request != settingsPickRequest) return@launchWithSettingsBusy
            if (!isSettingsFileName(fileName)) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.ONLY_THIS_FILE)
                return@launchWithSettingsBusy
            }
            val file = _state.value.settingsFileChoices
                .firstOrNull { it.uniqueFilename.equals(fileName, ignoreCase = true) }
            if (file == null) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_IN_LIST)
                return@launchWithSettingsBusy
            }
            log("Downloading ${file.uniqueFilename} to edit.")
            val download = cloudRepository.downloadFile(file.uniqueFilename)
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            if (request != settingsPickRequest) return@launchWithSettingsBusy
            val bytes = download.getOrNull()
            if (bytes == null) {
                val error = download.exceptionOrNull()
                val reason = cloudRepository.downloadFailureSentence(error)
                    ?: com.fortnitecloudsync.data.SettingsEditorWords.OPEN_DOWNLOAD_FAILED
                speak("${file.uniqueFilename} was not opened. $reason")
                log("${file.uniqueFilename} could not be downloaded: ${error?.message}")
                return@launchWithSettingsBusy
            }
            val size = cloudRepository.formatSize(bytes.size.toLong())
            val result = try {
                withContext(Dispatchers.IO) {
                    withLogGeneration(gen) {
                        if (gen != sessionGeneration) null else AppBackend.openFortniteSettings(bytes)
                    }
                }
            } catch (e: Exception) {
                if (gen != sessionGeneration) return@launchWithSettingsBusy
                if (request != settingsPickRequest) return@launchWithSettingsBusy
                speak(
                    "${file.uniqueFilename} was not opened. " +
                        com.fortnitecloudsync.data.SettingsEditorWords.OPEN_FAILED
                )
                log("The settings editor could not open the file: ${e.message ?: "unknown error"}")
                return@launchWithSettingsBusy
            }
            if (gen != sessionGeneration) {
                // The session ended while the file opened: close the old draft again.
                if (result != null) runCatching { AppBackend.closeFortniteSettings() }
                return@launchWithSettingsBusy
            }
            if (request != settingsPickRequest) return@launchWithSettingsBusy
            if (result == null) return@launchWithSettingsBusy
            if (!result.ok) {
                // A bad header or an unknown version stops here. A partial file is
                // never written back over a good one. Missing app data is its own
                // failure, never a claim that the file is not a settings file.
                val failure = if (
                    result.error == com.fortnitecloudsync.data.SettingsEditorWords.SETTINGS_DATA_NOT_READY
                ) {
                    com.fortnitecloudsync.data.SettingsEditorWords.SETTINGS_DATA_NOT_READY
                } else {
                    com.fortnitecloudsync.data.SettingsEditorWords.WRONG_FILE
                }
                speak("${file.uniqueFilename} was not opened. $failure")
                val reason = result.error
                if (!reason.isNullOrBlank()) log("The reader said: $reason")
                return@launchWithSettingsBusy
            }
            baseSettingsBytes = bytes
            // The hash of the file as it was loaded. The save refuses when Epic's copy has a
            // different hash, so a change made in the game is never overwritten.
            val loadedSha1 = com.fortnitecloudsync.data.SettingsSaveGuard.sha1(bytes)
            baseSettingsSha1 = loadedSha1
            // Keep the downloaded copy and hash separately, so a discard after an
            // unconfirmed upload restores the base the discarded draft came from.
            originalSettingsBytes = bytes
            originalSettingsSha1 = loadedSha1
            // This is a new editor session, so no old unconfirmed upload applies.
            settingsSaveUnconfirmed = false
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
            val opened = com.fortnitecloudsync.data.SettingsEditorWords.openedFrom(
                file.uniqueFilename, count, result.tabs.size
            )
            // A file that stopped partway says where it stopped, in the same
            // utterance. One notice slot must not drop the opened sentence.
            val refusal = com.fortnitecloudsync.data.SettingsEditorWords.PARTIAL_SAVE_REFUSED
            val status = result.status.orEmpty()
            val partial = if (status.contains(refusal)) {
                status.substringBefore(refusal).trim().ifBlank { refusal }
            } else {
                ""
            }
            speak(if (partial.isBlank()) opened else "$opened $partial")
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
        // A save or load is running: ignore a late tap, so its change cannot miss the saved bytes.
        if (_state.value.settingsBusy) return
        val gen = sessionGeneration
        launchWithSettingsBusy {
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            // The old value, read before the change, so the sentence can hold both.
            val before = _state.value.settingsTabs
                .flatMap { tab -> tab.groups }
                .flatMap { group -> group.settings }
                .firstOrNull { it.id == settingId }
            val delta = try {
                withContext(Dispatchers.IO) {
                    withLogGeneration(gen) {
                        if (gen != sessionGeneration) null
                        else AppBackend.applyFortniteSetting(settingId, value)
                    }
                }
            } catch (e: Exception) {
                if (gen != sessionGeneration) return@launchWithSettingsBusy
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_CHANGED)
                log("That setting did not change: ${e.message ?: "unknown error"}")
                return@launchWithSettingsBusy
            }
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            if (delta == null) return@launchWithSettingsBusy
            if (!delta.ok) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NOT_CHANGED)
                log(delta.error ?: "That setting did not change. Choose the value again.")
                return@launchWithSettingsBusy
            }
            // The backend sends back only the settings that changed, so replace those rows
            // and leave the rest of the list (and the screen) alone. The changed flag is
            // set by setting id, because two settings can share one label.
            val changedIds = delta.changedIds.toSet()
            val updates = LinkedHashMap<String, FortniteSetting>()
            delta.tabs.forEach { tab ->
                tab.groups.forEach { group ->
                    group.settings.forEach { setting ->
                        updates[setting.id] = setting.copy(changed = setting.id in changedIds)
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
                    was = spokenSettingValue(before, before?.value),
                    now = spokenSettingValue(after, after?.value)
                )
            )
            if (delta.ms > 120.0) {
                log("The settings change took ${delta.ms} milliseconds.")
            }
        }
    }

    fun discardSettings() {
        val gen = sessionGeneration
        launchWithSettingsBusy {
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            val result = try {
                withContext(Dispatchers.IO) {
                    withLogGeneration(gen) {
                        if (gen != sessionGeneration) null
                        else AppBackend.discardFortniteSettings()
                    }
                }
            } catch (e: Exception) {
                if (gen != sessionGeneration) return@launchWithSettingsBusy
                speak(com.fortnitecloudsync.data.SettingsEditorWords.DISCARD_FAILED)
                log("Your changes were not discarded: ${e.message ?: "unknown error"}")
                return@launchWithSettingsBusy
            }
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            if (result == null) return@launchWithSettingsBusy
            if (!result.ok) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.DISCARD_FAILED)
                log(result.error ?: "Your changes were not discarded. Try again.")
                return@launchWithSettingsBusy
            }
            val hadUnconfirmedUpload = settingsSaveUnconfirmed
            settingsSaveUnconfirmed = false
            // The draft is the downloaded file again, so the next save compares against it.
            baseSettingsBytes = originalSettingsBytes ?: baseSettingsBytes
            baseSettingsSha1 = originalSettingsSha1 ?: baseSettingsSha1
            _state.value = _state.value.copy(
                settingsTabs = result.tabs,
                settingsChanges = result.changes,
                settingsStatus = result.status
            )
            speak(
                if (hadUnconfirmedUpload) {
                    com.fortnitecloudsync.data.SettingsEditorWords.DISCARDED_UNCONFIRMED
                } else {
                    com.fortnitecloudsync.data.SettingsEditorWords.DISCARDED
                }
            )
            log(
                if (hadUnconfirmedUpload) {
                    "Your changes are discarded. The draft is back to the downloaded file. " +
                        "Epic may still hold the earlier upload."
                } else {
                    "Your changes are discarded. The file is as you downloaded it."
                }
            )
        }
    }

    override fun closeHiddenSettingsEditor(): Boolean {
        if (_state.value.settingsLoaded || _state.value.settingsPickerOpen) {
            return closeSettingsEditor()
        }
        return true
    }

    fun closeSettingsEditor(afterSave: Boolean = false): Boolean {
        // Back must not close the editor while a save is still running.
        if (!afterSave && _state.value.settingsLoaded && _state.value.settingsBusy) return false
        // A file download in flight belongs to the closed editor and must not open later.
        settingsPickRequest += 1
        // Changes that were never saved must be named, unless this close follows a
        // proved save: then there is nothing to warn him about.
        if (!afterSave && _state.value.settingsLoaded && _state.value.settingsChanges.isNotEmpty()) {
            speak(
                if (settingsSaveUnconfirmed) {
                    com.fortnitecloudsync.data.SettingsEditorWords.CLOSED_UNCONFIRMED
                } else {
                    com.fortnitecloudsync.data.SettingsEditorWords.CLOSED_UNSAVED
                }
            )
        }
        settingsSaveUnconfirmed = false
        if (_state.value.settingsLoaded) {
            runCatching { AppBackend.closeFortniteSettings() }
                .onFailure { e -> log("The settings editor did not close cleanly: ${e.message}") }
        }
        baseSettingsBytes = null
        baseSettingsSha1 = null
        originalSettingsBytes = null
        originalSettingsSha1 = null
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
        return true
    }

    /**
     * Write the edited file to Epic's cloud storage, in the order FA11y's upload uses.
     *
     * 1. Fortnite must be closed. 2. Epic's copy must still be the file the editor loaded,
     * checked by its hash before the save. 3. The replaced file is kept as a backup, before
     * the upload. 4. One upload. 5. The stored hash must be the hash of the bytes sent, read
     * back from the listing. 6. The game's own copy is updated when that folder exists.
     * Nothing is written on this phone except the backup.
     */
    fun saveSettings(context: Context) {
        if (_state.value.settingsBusy) return
        if (_state.value.settingsChanges.isEmpty()) {
            speak(com.fortnitecloudsync.data.SettingsEditorWords.NOTHING_TO_SAVE)
            log("No changes to save.")
            return
        }
        speak(com.fortnitecloudsync.data.SettingsEditorWords.beforeSave())
        val gen = sessionGeneration
        launchWithSettingsBusy {
            val fileName = _state.value.settingsFileName.ifBlank { SETTINGS_FILE_NAME_VALUE }
            // The game must be closed: while it runs, it writes its own copy back.
            val running = com.fortnitecloudsync.data.FortniteRunning.isRunning()
            // The running check stands alone here. The hash check needs the loaded and cloud
            // hashes, and SettingsSaveFlow runs it with both real hashes before any byte is
            // built or sent.
            if (running) {
                speak(com.fortnitecloudsync.data.SettingsSaveGuard.FORTNITE_RUNNING)
                log("The save was refused: Fortnite is running.")
                return@launchWithSettingsBusy
            }
            val base = baseSettingsBytes
            val outcome = com.fortnitecloudsync.data.SettingsSaveFlow().run(
                fileName = fileName,
                loadedSha1 = baseSettingsSha1,
                listFiles = { cloudRepository.listFiles(filterRestricted = true) },
                beforeUpload = {
                    // The file that is about to be replaced is kept before the upload, so a
                    // failed save still leaves him the file he had. The backup is disk work,
                    // so it runs off the UI thread.
                    if (base != null) {
                        val saved = withContext(Dispatchers.IO) {
                            val store = com.fortnitecloudsync.data.SettingsBackupStore(
                                File(context.filesDir, com.fortnitecloudsync.data.SettingsBackupStore.FOLDER)
                            )
                            runCatching {
                                store.save(
                                    base,
                                    baseSettingsSha1
                                        ?: com.fortnitecloudsync.data.SettingsSaveGuard.sha1(base)
                                )
                            }
                        }
                        saved.onSuccess {
                            log("Your previous settings are backed up at: ${it.absolutePath}")
                        }.onFailure { e ->
                            log("The backup was not written: ${e.message}")
                            throw java.io.IOException("The backup was not written", e)
                        }
                    }
                },
                buildBytes = {
                    withContext(Dispatchers.IO) {
                        withLogGeneration(gen) { AppBackend.buildFortniteSettingsFile() }
                    }
                },
                upload = { name, bytes -> cloudRepository.uploadFile(name, bytes) },
                secrets = withContext(Dispatchers.IO) {
                    listOfNotNull(
                        Session.accountId(),
                        authRepository.accountId,
                        authRepository.accessToken,
                    ).filter { it.isNotBlank() }
                },
            )
            if (gen != sessionGeneration) return@launchWithSettingsBusy
            // Every failed step writes its call, file, status, body prefix and location to
            // the log screen, with no token, account id or device key.
            outcome.logLines.forEach { line -> log(line) }
            speak(outcome.sentence)
            if (!outcome.saved) {
                if (outcome.uploaded) {
                    // Epic may hold the new file. Keep the sent bytes and hash as the next
                    // base so a retry is not refused and the backup matches, and remember
                    // the save is not confirmed.
                    outcome.sentSha1?.let { baseSettingsSha1 = it }
                    outcome.bytes?.let { baseSettingsBytes = it }
                    settingsSaveUnconfirmed = true
                }
                return@launchWithSettingsBusy
            }
            settingsSaveUnconfirmed = false
            val bytes = outcome.bytes ?: return@launchWithSettingsBusy
            // The game's own copy, so it does not download the old file again. On Android
            // that folder does not exist, and then this does nothing and says nothing.
            withContext(Dispatchers.IO) {
                com.fortnitecloudsync.data.SettingsLocalCache.update(
                    Session.accountId().orEmpty(),
                    bytes
                )
            }
            // The save is proved, so the close must not warn about unsaved changes.
            closeSettingsEditor(afterSave = true)
            refreshFilesInternal()
        }
    }

    /** Say where his newest backup is, when he asks. */
    fun sayLatestBackup(context: Context) {
        viewModelScope.launch {
            val store = com.fortnitecloudsync.data.SettingsBackupStore(
                File(context.filesDir, com.fortnitecloudsync.data.SettingsBackupStore.FOLDER)
            )
            val latest = try {
                withContext(Dispatchers.IO) { store.latest() }
            } catch (e: Exception) {
                log("The newest settings backup could not be read: ${e.message ?: "unknown error"}")
                speak(com.fortnitecloudsync.data.SettingsEditorWords.BACKUP_READ_FAILED)
                return@launch
            }
            if (latest == null) {
                speak(com.fortnitecloudsync.data.SettingsEditorWords.NO_BACKUP)
                log("There is no settings backup yet. A backup is kept before every save.")
                return@launch
            }
            speak(com.fortnitecloudsync.data.SettingsEditorWords.backupAt(latest.name))
            log("The newest settings backup is at: ${latest.absolutePath}")
        }
    }

}

/** The label the picker shows for a value, so TalkBack never hears a raw id. */
internal fun spokenSettingValue(setting: FortniteSetting?, value: String?): String {
    val text = value.orEmpty()
    if (setting != null && setting.kind == "choice") {
        setting.choices.firstOrNull { it.value == text }?.label?.let { return it }
    }
    if (setting != null && (setting.kind == "number" || setting.kind == "text") &&
        text.isBlank()
    ) {
        return "Game default"
    }
    return text
}
