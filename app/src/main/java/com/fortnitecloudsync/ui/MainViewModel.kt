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
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.ModeNameCache
import com.fortnitecloudsync.data.ModeNames
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SavedSignInRetry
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The app state for every screen.
 *
 * The class owns the state and the sign-in proof; each part of its work lives in
 * one of the classes it extends, so no single file is too large to read or to push.
 */
class MainViewModel(application: Application) : MainViewModelAuth(application) {

        init {
            // The sign-in keeps its own object, so it writes through this line into the
            // status log CopyLog copies.
            StatusLog.sink = { message -> log(message) }
            StatusLog.generation = { sessionGeneration }
            // A saved-key sentence may arrive later, from a background key worker.
            // Keep the worker's session generation, drop a late line from an old
            // session, then post the sentence to the main dispatcher.
            Session.setDeviceKeyListener { line ->
                val gen = StatusLog.currentGeneration() ?: sessionGeneration
                if (gen != sessionGeneration) return@setDeviceKeyListener
                viewModelScope.launch {
                    if (gen == sessionGeneration) speak(line)
                }
            }
            val app = getApplication<Application>()
            // The mode names and saved settings were loaded off the UI thread
            // before this screen was built. These reads come from memory.
            usual = StatusCache.usualMode(app)
            settings = settingsStore.read()
            _state.value = _state.value.copy(
                usualMode = usual,
                statusLine = PartyStatusLine.noParty(usual, settings.wording),
                appVersion = appVersion(app),
                appSettings = settings
            )
            log("Ready. Not signed in yet.")
            log(
                "Uploading a file replaces the cloud copy with the same name. " +
                    "The copy on your phone stays."
            )
            log("Some platform files, such as the Switch file, are hidden by default.")

            // No browser, no code. The saved sign-in is proved with one cheap call
            // before any signed-in screen opens, because a stored token can be dead
            // while every stored field still looks right. The call is network work,
            // so it runs off the main thread.
            //
            // The check never owns the sign-in button. It does not set `isLoading`, so
            // the button stays tappable and keeps its own name while the check runs,
            // and a blind user is never locked out of the only way in. If the check
            // gives no answer at all, the one line below says so and the button still
            // works.
            checkSavedSignIn()
        }

        /** Ask Epic again whether the saved sign-in works, after a silent check. */
        fun retrySavedSignIn() {
            if (_state.value.isLoading || _state.value.savedSignInChecking) return
            _state.value = _state.value.copy(
                signInError = null,
                savedSignInChecking = true,
                sessionProof = null
            )
            checkSavedSignIn()
        }

        private fun checkSavedSignIn() {
            val checkToken = ++savedSignInCheckToken
            viewModelScope.launch {
                try {
                // A new sign-in or a sign-out while the proof waits must win. Keep
                // the generation and attempt this check started for, and drop every
                // late answer from a check that is no longer current.
                val gen = sessionGeneration
                val attempt = Session.currentSignInAttempt()
                fun stillCurrent(): Boolean =
                    checkToken == savedSignInCheckToken &&
                        gen == sessionGeneration && attempt == Session.currentSignInAttempt()
                // The store is read before the proof, so "the sign-in never started"
                // and "the sign-in is gone" are never said with the same words.
                val ready = Session.isReady()
                val savedSignIn = ready && withContext(Dispatchers.IO) { Session.hasSignIn() }
                if (!stillCurrent()) return@launch
                // A saved sign-in that is being checked is not signed out. Keep the
                // checking state until Epic gives a real answer, so a slow network
                // never looks like a lost sign-in.
                if (savedSignIn && !_state.value.isAuthenticated) {
                    _state.value = _state.value.copy(
                        signInError = null,
                        savedSignInRetry = false,
                        savedSignInChecking = true,
                        sessionProof = null
                    )
                }
                val proof = SavedSignInRetry().prove(
                    saved = savedSignIn,
                    proveOnce = {
                        withTimeoutOrNull(START_CHECK_LIMIT_MS) {
                            withContext(Dispatchers.IO) { authRepository.startSession() }
                        }
                    },
                    onRetry = { retryNumber, _ ->
                        if (stillCurrent() && savedSignIn) {
                            log(
                                "Launch check: Epic did not answer (attempt $retryNumber of " +
                                    "${SavedSignInRetry.ATTEMPTS}). Trying again.",
                                gen
                            )
                            _state.value = _state.value.copy(
                                signInError = null,
                                savedSignInRetry = false,
                                savedSignInChecking = true,
                                sessionProof = null
                            )
                        }
                    }
                )
                if (!stillCurrent()) return@launch
                if (proof == null) {
                    // The check did not answer in time. The saved sign-in is kept, and
                    // the screen says what to do. Nothing here can leave a spinner up.
                    log(SignInWords.NOT_ANSWERED_YET, gen)
                    val saved = ready && withContext(Dispatchers.IO) { Session.hasSignIn() }
                    if (!stillCurrent()) return@launch
                    if (!_state.value.isAuthenticated) {
                        _state.value = _state.value.copy(
                            isLoading = false,
                            signInLine = SignInWords.NOT_CHECKED,
                            signInError = SignInWords.NOT_ANSWERED_YET,
                            savedSignInRetry = saved,
                            savedSignInChecking = false,
                            sessionProof = if (saved) SignInProof.UNREACHABLE else SignInProof.NO_SIGN_IN
                        )
                    }
                    return@launch
                }
                // The Keystore read is blocking work: keep it off the UI thread.
                val hasKey = proof == SignInProof.WORKING &&
                    withContext(Dispatchers.IO) { Session.hasDeviceKey() }
                if (!stillCurrent()) return@launch
                val signInLine = when {
                    !ready -> SignInWords.NOT_READY
                    // A stored key means Epic will not ask him for a code again.
                    hasKey -> SignInWords.SIGNED_IN_NO_ASK
                    proof == SignInProof.WORKING -> SignInWords.SIGNED_IN
                    // The reason Epic ended it, when it said one: a refused key says so.
                    proof == SignInProof.REJECTED ->
                        Session.endedSentence() ?: SignInWords.EXPIRED
                    proof == SignInProof.UNREACHABLE -> SignInWords.NOT_CHECKED
                    else -> SignInWords.NOT_SIGNED_IN
                }
                if (proof == SignInProof.WORKING) {
                    val (label, accountId) = withContext(Dispatchers.IO) {
                        accountLabel() to Session.accountId().orEmpty()
                    }
                    if (!stillCurrent()) return@launch
                    _state.value = _state.value.copy(
                        isAuthenticated = true,
                        accountId = accountId,
                        accountLabel = label,
                        isLoading = false,
                        signInLine = signInLine,
                        savedSignInRetry = false,
                        savedSignInChecking = false,
                        sessionProof = proof
                    )
                    log("Signed in with the saved Epic sign-in.", gen)
                    refreshFilesInternal()
                    refreshPartyInternal()
                    prefetchModeNames()
                } else {
                    val canRetry = proof == SignInProof.UNREACHABLE && ready &&
                        withContext(Dispatchers.IO) { Session.hasSignIn() }
                    if (!stillCurrent()) return@launch
                    _state.value = _state.value.copy(
                        isLoading = false,
                        signInLine = signInLine,
                        savedSignInRetry = canRetry,
                        savedSignInChecking = false,
                        sessionProof = proof
                    )
                    // No saved sign-in says nothing: nothing ended. Only a saved
                    // sign-in that failed gets a sentence, and it says what to do.
                    val sentence = when (proof) {
                        SignInProof.REJECTED ->
                            Session.endedSentence() ?: SessionKeeper.SIGN_IN_AGAIN
                        // Epic could not be asked. The sign-in is kept, so the words
                        // never ask for a new sign-in.
                        SignInProof.UNREACHABLE -> SignInWords.NOT_CHECKED
                        SignInProof.NO_SIGN_IN, SignInProof.WORKING -> null
                    }
                    if (sentence != null) {
                        log(sentence, gen)
                        _state.value = _state.value.copy(signInError = sentence)
                    }
                    // A rejected launch never calls logout(), so the old account's
                    // settings backups are cleared here too. They belong to the
                    // account whose sign-in ended, not the next one.
                    if (proof == SignInProof.REJECTED) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val folder = File(
                                    getApplication<Application>().filesDir,
                                    com.fortnitecloudsync.data.SettingsBackupStore.FOLDER
                                )
                                com.fortnitecloudsync.data.SettingsBackupStore(folder).clear()
                            }.onFailure { e ->
                                log("The settings backups could not be cleared: ${e.message}", gen)
                            }
                        }
                        if (!stillCurrent()) return@launch
                    }
                }
                } finally {
                    if (checkToken == savedSignInCheckToken && _state.value.savedSignInChecking) {
                        _state.value = _state.value.copy(savedSignInChecking = false)
                    }
                }
            }
        }

        companion object {
            const val SETTINGS_FILE_NAME = SETTINGS_FILE_NAME_VALUE

            /**
             * The longest the start check may hold anything up. Past this the screen says
             * its one line, keeps the sign-in, and the Sign in button still works. The
             * check itself gives up after `SessionKeeper.PROVE_LIMIT_MS`.
             */
            const val START_CHECK_LIMIT_MS = 20_000L

            /** A settings file the editor can open: ClientSettings*.Sav, except the Switch one. */
            fun isSettingsFile(name: String): Boolean =
                name.startsWith("ClientSettings", ignoreCase = true) &&
                    name.endsWith(".Sav", ignoreCase = true) &&
                    !name.equals("ClientSettingsSwitch.Sav", ignoreCase = true)
        }
}

/** The settings file the editor opens when the account has more than one. */
internal const val SETTINGS_FILE_NAME_VALUE = "ClientSettings.Sav"

/** A settings file the editor can open: ClientSettings*.Sav, except the Switch one. */
internal fun isSettingsFileName(name: String): Boolean =
    name.startsWith("ClientSettings", ignoreCase = true) &&
        name.endsWith(".Sav", ignoreCase = true) &&
        !name.equals("ClientSettingsSwitch.Sav", ignoreCase = true)
