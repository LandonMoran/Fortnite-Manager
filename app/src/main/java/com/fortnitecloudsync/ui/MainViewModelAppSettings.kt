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
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SettingsEditorWords
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.service.LinkControl
import com.fortnitecloudsync.service.LinkService
import com.fortnitecloudsync.service.PartyLinkSwitch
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The app settings. One write per change, then one sentence. */
abstract class MainViewModelAppSettings(application: Application) : MainViewModelChat(application) {

    // One setting write at a time, so two quick switches cannot overwrite each other.
    private val settingsWrites = Mutex()

    // App settings ----------------------------------------------------------------

    fun openSettingsPane(pane: SettingsPane) {
        _state.value = _state.value.copy(settingsPane = pane)
    }

    /**
     * Closes a hidden Fortnite settings editor or picker the normal way.
     * Returns false when it is busy and must stay open.
     */
    protected open fun closeHiddenSettingsEditor(): Boolean {
        if (_state.value.settingsBusy &&
            (_state.value.settingsLoaded || _state.value.settingsPickerOpen)
        ) return false
        if (_state.value.settingsLoaded) {
            runCatching { AppBackend.closeFortniteSettings() }
                .onFailure { e -> log("The settings editor did not close cleanly: ${e.message}") }
        }
        return true
    }

    /** Home's mode button opens the live mode list at once, on the Settings tab. */
    fun openMode() {
        // A save or file load owns the editor until it finishes.
        if (_state.value.settingsBusy &&
            (_state.value.settingsLoaded || _state.value.settingsPickerOpen)
        ) {
            speak(SettingsEditorWords.WAIT_FOR_EDITOR)
            return
        }
        // Close any hidden editor or picker first, so the Mode pane is what opens.
        if (!closeHiddenSettingsEditor()) {
            speak(SettingsEditorWords.WAIT_FOR_EDITOR)
            return
        }
        // A list read or download from before is stale, and no old draft base stays.
        settingsPickRequest += 1
        baseSettingsBytes = null
        baseSettingsSha1 = null
        originalSettingsBytes = null
        originalSettingsSha1 = null
        settingsSaveUnconfirmed = false
        _state.value = _state.value.copy(
            settingsPane = SettingsPane.MODE,
            settingsLoaded = false,
            settingsTabs = emptyList(),
            settingsChanges = emptyList(),
            settingsStatus = "",
            settingsFileName = "",
            settingsPickerOpen = false,
            settingsFileChoices = emptyList(),
            settingsPickerNote = "",
            shell = _state.value.shell.open(ShellTab.SETTINGS)
        )
    }

    fun setAnnounceStatusOnOpen(on: Boolean) = updateSettings(
        { it.copy(announceStatusOnOpen = on) },
        "Say the status line when the app opens is ${said(on)}."
    )

    fun setResultDetail(detail: ResultDetail) = updateSettings(
        { it.copy(resultDetail = detail) },
        "Search result detail is ${detail.spoken}."
    )

    fun setResultsPerPage(size: Int) {
        val chosen = if (size in AppSettings.PAGE_CHOICES) size else AppSettings.DEFAULT.resultsPerPage
        updateSettings({ it.copy(resultsPerPage = chosen) }, "Results per page is $chosen.")
    }

    fun setAskBeforeSwitch(on: Boolean) = updateSettings(
        { it.copy(askBeforeSwitch = on) },
        "Ask before switching mode is ${said(on)}."
    )

    fun setAnnounceJoinLeave(on: Boolean) = updateSettings(
        { it.copy(announceJoinLeave = on) },
        "Party join, leave, leader and ready speech is ${said(on)}."
    )

    fun setVibrateOnSwitch(on: Boolean) = updateSettings(
        { it.copy(vibrateOnSwitch = on) },
        "Confirm a switch with a short vibration is ${said(on)}."
    )

    fun setWording(wording: Wording) = updateSettings(
        { it.copy(wording = wording) },
        "Wording is ${wording.spoken}."
    )

    /**
     * The party link switch. Off stops the foreground service and the notice
     * leaves the shade; on starts it again. The sentence says the state.
     */
    fun setPartyLink(on: Boolean) {
        val control = object : LinkControl {
            override suspend fun start(): Boolean = withContext(Dispatchers.IO) {
                LinkService.start(getApplication())
            }

            override fun stop() {
                LinkService.stop(getApplication())
            }
        }
        viewModelScope.launch {
            settingsWrites.withLock {
                val sentence = PartyLinkSwitch(settingsStore, control).set(on)
                settings = runCatching { settingsStore.read() }.getOrDefault(settings)
                _state.value = _state.value.copy(appSettings = settings)
                speak(sentence)
            }
        }
    }

    /** Save one setting, rebuild the status line in the new wording, and say it. */
    internal fun updateSettings(change: (AppSettings) -> AppSettings, sentence: String) {
        viewModelScope.launch {
            settingsWrites.withLock {
                val before = settings
                val next = change(before)
                settings = next
                _state.value = _state.value.copy(appSettings = next)
                val saved = withContext(Dispatchers.IO) {
                    runCatching { settingsStore.writeAndConfirm(next) }.getOrDefault(false)
                }
                if (!saved) {
                    // The store rolled its cache back. Read what is really saved so
                    // two quick changes cannot leave one setting shown as saved.
                    val restored = withContext(Dispatchers.IO) {
                        runCatching { settingsStore.read() }.getOrDefault(before)
                    }
                    settings = before
                    if (restored != before) {
                        settings = restored
                        _state.value = _state.value.copy(appSettings = restored)
                        speak("That setting could not be saved.")
                    } else {
                        _state.value = _state.value.copy(appSettings = before)
                        speak("That setting could not be saved, so it was put back.")
                    }
                    return@withLock
                }
                if (settings != next) return@withLock
                // The account id was read with the live party. No Keystore read on the UI thread.
                val account = _state.value.selfAccountId
                val line = if (partyState.party == null) {
                    PartyStatusLine.noParty(usual, settings.wording)
                } else {
                    PartyStatusLine.text(partyState, account, usual, settings.wording)
                }
                StatusCache.save(getApplication(), line, usual)
                _state.value = _state.value.copy(appSettings = settings, statusLine = line)
                speak(sentence)
            }
        }
    }

    internal fun said(value: Boolean): String = if (value) "on" else "off"

    // The rest of the party actions -------------------------------------------------

    fun leaveParty() {
        runPartyAction { guard ->
            if (!guard.current() || !partyShellInFront()) return@runPartyAction
            val api = partyApi(guard) ?: return@runPartyAction
            if (!guard.current() || !partyShellInFront()) return@runPartyAction
            val partyId = _state.value.partyId
            if (partyId.isBlank()) {
                if (!guard.current() || !partyShellInFront()) return@runPartyAction
                speak("You are not in a party.")
                return@runPartyAction
            }
            try {
                withContext(Dispatchers.IO) { KickPartyMember(api).leave(partyId) }
                if (!guard.current() || !partyShellInFront()) return@runPartyAction
                partyChanges.reset()
                speak("You left the party.")
                refreshPartyInternal()
            } catch (e: PartyException) {
                if (!guard.current() || !partyShellInFront()) return@runPartyAction
                speak(e.speakable)
            } catch (e: Exception) {
                if (!guard.current() || !partyShellInFront()) return@runPartyAction
                speak("You did not leave the party. Check your connection, then try again.")
            }
        }
    }
}
