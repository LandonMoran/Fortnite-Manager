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
import com.fortnitecloudsync.data.PartyTeamMemory
import com.fortnitecloudsync.data.PresenceController
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.service.LinkService
import com.fortnitecloudsync.service.PartyLink
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.bridge.AuthBridge
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.ForgetDeviceClearException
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.fortnitecloud.http.EpicTime
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

// The token request is one blocking call, so the app runs it on its own thread and waits
// at most this long. Epic normally answers in under a second.
private const val EXCHANGE_LIMIT_MS = 30_000L

/** Survives the ViewModel and Back, so a sign-out clear finishes after the screen goes. */
private val signOutScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/** How the token request ended: its result, and the steps it reported before it ended. */
internal data class ExchangeAnswer(val result: Result<String>?, val steps: List<String>)

/** The sign-in result the success path writes into the screen state. */
private data class SignInDetails(
    val line: String,
    val label: String,
    val keyLine: String?,
    val accountId: String
)

/** Epic sign-in: the code, the token request and its hard time limit. */
abstract class MainViewModelAuth(application: Application) : MainViewModelFortniteSettings(application) {

    fun getAuthorizationUrl(): String = authRepository.getAuthorizationUrl()

    /** The running exchange job, kept so Leave can stop waiting. */
    private var signInJob: Job? = null
    private var signInAttempt = 0

    /** Bumped when a saved sign-in check starts or is cancelled, so an old check cannot clear a newer one. */
    @Volatile
    protected var savedSignInCheckToken = 0

    /** Stop any saved sign-in check that is still waiting and clear its checking line. */
    protected fun invalidateSavedSignInCheck() {
        savedSignInCheckToken += 1
        if (_state.value.savedSignInChecking) {
            _state.value = _state.value.copy(savedSignInChecking = false)
        }
    }

    /** The user left Epic's page: stop waiting and ignore any late answer. */
    fun cancelSignIn() {
        invalidateSavedSignInCheck()
        signInAttempt = 0
        Session.cancelSignInAttempt()
        signInJob?.cancel()
        signInJob = null
        _state.value = _state.value.copy(
            isLoading = false,
            signInError = null,
            savedSignInRetry = false,
            savedSignInChecking = false
        )
    }

    fun authenticate(input: String) {
        invalidateSavedSignInCheck()
        val attempt = Session.beginSignInAttempt()
        val gen = sessionGeneration
        fun authLog(message: String) = log(message, gen)
        signInAttempt = attempt
        _state.value = _state.value.copy(
            signInError = null,
            savedSignInRetry = false,
            savedSignInChecking = false
        )
        signInJob?.cancel()
        signInJob = viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true)
            try {
                if (signInAttempt != attempt || !Session.isSignInAttemptActive(attempt)) return@launch
                val code = try {
                    authRepository.extractCode(input)
                } catch (e: Exception) {
                    authLog("The sign-in step could not be read: ${e.message ?: "unknown error"}")
                    if (signInAttempt == attempt && Session.isSignInAttemptActive(attempt)) {
                        _state.value = _state.value.copy(
                            signInError = "The sign-in step could not be read. Sign in to Epic again."
                        )
                    }
                    return@launch
                }
                if (code.isNullOrBlank()) {
                    authLog("Epic's page gave no sign-in code.")
                    if (signInAttempt == attempt && Session.isSignInAttemptActive(attempt)) {
                        _state.value = _state.value.copy(
                            signInError = "Epic's page gave no sign-in code. Sign in to Epic again."
                        )
                    }
                    return@launch
                }

                authLog("Epic's sign-in code arrived. It has ${code.length} characters.")
                authLog("Sending the sign-in code to Epic now.")

                // The exchange is one blocking call, and a coroutine timeout cannot stop a
                // blocked call. Give it its own thread and a hard limit, so the screen always
                // gets an answer instead of waiting on a request that never returns.
                val startedAt = EpicTime.nowMillis()
                val exchange = withContext(Dispatchers.IO) { exchangeOnOwnThread(code, attempt) }
                val seconds = "%.1f".format((EpicTime.nowMillis() - startedAt) / 1000.0)

                // The request writes each step to a file, so a request that stops says where.
                exchange.steps.forEach { step -> authLog("Epic step: $step") }

                val result = exchange.result
                if (result == null) {
                    val stoppedAt = exchange.steps.lastOrNull()
                    authLog("Epic did not answer in ${EXCHANGE_LIMIT_MS / 1000} seconds.")
                    if (stoppedAt != null) authLog("The request stopped at: $stoppedAt")
                    authLog("Check your connection, then sign in to Epic again.")
                    // The timeout cancelled this attempt itself, so report it while
                    // this is still the same attempt. Leave or a newer attempt says nothing.
                    if (signInAttempt == attempt) {
                        _state.value = _state.value.copy(
                            signInError = if (stoppedAt == null) {
                                "Epic did not answer. Check your connection, then sign in to Epic again."
                            } else {
                                "Epic did not answer. The request stopped at: $stoppedAt. " +
                                    "Check your connection, then sign in to Epic again."
                            }
                        )
                    }
                    return@launch
                }

                // A late answer after the limit or Leave must never touch the screen.
                if (signInAttempt != attempt || !Session.isSignInAttemptActive(attempt)) return@launch
                authLog("Epic answered in $seconds s")

                result
                    .onSuccess {
                        // Never log Epic's raw message: it names the account id.
                        authLog("Sign-in successful.")
                        // Every store and keystore read is blocking work. Keep it off the
                        // UI thread, so the sign-in screen stays responsive while it runs.
                        val details = withContext(Dispatchers.IO) {
                            // The token is saved. Say which state the store is really in, so
                            // the Settings line never claims more than the store holds.
                            val line = when {
                                !Session.isReady() -> SignInWords.NOT_READY
                                // The key is made inside the save, so a stored key here means
                                // this sign-in is the last one he will ever do on this phone.
                                Session.hasDeviceKey() -> SignInWords.SIGNED_IN_NO_ASK
                                else -> SignInWords.SIGNED_IN
                            }
                            SignInDetails(
                                line = line,
                                label = accountLabel(),
                                keyLine = Session.takeDeviceKeySentence(),
                                accountId = Session.accountId().orEmpty()
                            )
                        }
                        if (signInAttempt == attempt && Session.isSignInAttemptActive(attempt)) {
                            val signInLine = details.line
                            if (signInLine == SignInWords.NOT_READY) {
                                // No store was built, so no signed-in screen may open and no
                                // spinner may run for ever. The sign-in screen says why.
                                authLog("Sign-in state: $signInLine")
                                _state.value = _state.value.copy(
                                    isAuthenticated = false,
                                    isLoading = false,
                                    signInLine = signInLine,
                                    signInError = signInLine
                                )
                            } else {
                                val label = details.label
                                val keyLine = details.keyLine
                                authLog("Sign-in state: $signInLine")
                                _state.value = _state.value.copy(
                                    isAuthenticated = true,
                                    accountId = details.accountId,
                                    accountLabel = label,
                                    signInLine = signInLine,
                                    savedSignInRetry = false,
                                    sessionProof = SignInProof.WORKING
                                )
                                // One plain sentence when the device key could not be made.
                                if (keyLine != null) speak(keyLine)
                                refreshFilesInternal()
                                refreshPartyInternal()
                                prefetchModeNames()
                            }
                        }
                    }
                    .onFailure { e ->
                        // Epic's own message decides the words: a refusal is not a
                        // connection problem, and only a refusal needs a new code.
                        if (signInAttempt == attempt && Session.isSignInAttemptActive(attempt)) {
                            val message = e.message.orEmpty()
                            val sentence = SignInWords.exchangeFailed(message)
                            authLog("The sign-in exchange failed: $message")
                            authLog(sentence)
                            _state.value = _state.value.copy(signInError = sentence)
                        }
                    }
            } finally {
                if (signInAttempt == attempt) {
                    _state.value = _state.value.copy(isLoading = false)
                }
            }
        }
    }

    /** Runs the blocking token request on its own thread, and waits at most [EXCHANGE_LIMIT_MS].
     * The request writes its steps to a file, which this reads while the request runs; a
     * second call into the request would block too. A null result means it did not answer in
     * time. */
    internal fun exchangeOnOwnThread(code: String, attempt: Int? = null): ExchangeAnswer {
        val answer = AtomicReference<Result<String>?>(null)
        val done = CountDownLatch(1)
        val trace = traceFileFor(attempt)
        val worker = Thread({
            if (attempt != null) Session.bindSignInAttempt(attempt)
            AuthBridge.setThreadTracePath(trace.absolutePath)
            try {
                answer.set(authRepository.exchangeCodeNow(code))
            } finally {
                AuthBridge.clearThreadTracePath()
                if (attempt != null) Session.clearBoundSignInAttempt()
                done.countDown()
            }
        }, "epic-token")
        worker.isDaemon = true
        worker.start()

        val steps = ArrayList<String>()
        val deadline = EpicTime.nowMillis() + EXCHANGE_LIMIT_MS
        while (true) {
            val finished = done.await(1000, TimeUnit.MILLISECONDS)
            for (step in readTraceSteps(trace)) {
                if (step !in steps) steps.add(step)
            }
            if (finished) return ExchangeAnswer(answer.get(), steps)
            if (EpicTime.nowMillis() >= deadline) {
                // Cancel only this attempt, so a late reply cannot save its tokens.
                if (attempt != null) Session.cancelSignInAttempt(attempt)
                return ExchangeAnswer(null, steps)
            }
        }
    }

    /** Each attempt writes its own trace file, so an old worker cannot mix steps with a new one. */
    private fun traceFileFor(attempt: Int?): File =
        if (attempt == null) traceFile
        else File(traceFile.parentFile, "epic-token-trace-$attempt.log")

    /** The steps the token request has written so far. No file yet means no steps yet. */
    internal fun readTraceSteps(file: File = traceFile): List<String> {
        val lines = runCatching { file.readLines() }.getOrNull() ?: return emptyList()
        return lines.mapNotNull { line -> line.trim().takeIf { it.isNotEmpty() } }
    }

    /** The sign-in screen shows [AppState.signInError]; clear it when it starts over. */
    fun clearSignInError() {
        if (_state.value.signInError != null) {
            _state.value = _state.value.copy(signInError = null)
        }
    }

    /**
     * Say the saved-key line once, when the key minted this session. A normal
     * launch says nothing extra, because the sentence is only held after a use.
     */
    fun announceSavedKey() {
        val line = Session.takeDeviceKeySentence() ?: return
        speak(line)
    }

    /** Forget this phone's device key, and the sign-in that depends on it. */
    fun forgetDevice() {
        // The chat key holds the old account's private key and JWT on disk.
        chatStore.clear()
        val gen = sessionGeneration
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { Session.forgetDevice() }
            }
            outcome.onSuccess { line ->
                log(line, gen)
                logout(keepMessage = line)
            }.onFailure { error ->
                // Sign out truthfully and name only the credential clear that
                // failed. A pending clear is retried at launch or on retry.
                val clear = error as? ForgetDeviceClearException
                val sentence = if (clear == null) {
                    SignInWords.forgetDeviceFailure(tokensCleared = false, keyCleared = true)
                } else {
                    SignInWords.forgetDeviceFailure(
                        tokensCleared = clear.tokensCleared,
                        keyCleared = clear.keyCleared
                    )
                }
                log("Forget this device could not finish: " + error.javaClass.simpleName, gen)
                logout(keepMessage = sentence)
            }
        }
    }

    /** Kept so a retry after a failed sign-out still carries the user's message. */
    private var signOutKeepMessage: String? = null

    /** Try the saved-token clear again after a sign-out that could not finish. */
    fun retrySignOut() {
        if (!_state.value.signingOut || _state.value.signInError == null) return
        val app = getApplication<Application>()
        val message = signOutKeepMessage
        _state.value = _state.value.copy(signInError = null)
        runSignOutCleanup(app, message)
    }

    fun logout(keepMessage: String? = null) {
        val app = getApplication<Application>()
        val message = keepMessage
        signOutKeepMessage = message
        // Reset the UI first so the user always lands back on the signing-out screen —
        // the transition must never depend on the backend call below.
        sessionGeneration += 1
        CountdownAnnouncer.reset()
        if (!closeSettingsEditor()) {
            // A save still held the editor open. Sign-out ends the draft anyway.
            runCatching { AppBackend.closeFortniteSettings() }
                .onFailure { e -> log("The settings editor did not close cleanly: ${e.message}") }
        }
        // The last account's party, invite and chat objects must not survive
        // a sign-out. The next sign-in builds fresh ones for its account.
        partyState = PartyState.NONE
        invitePermission = null
        lastMembers = emptyMap()
        chatApi = null
        chatKeys = null
        chatStore.clear()
        chat = null
        partyReadOnce = false
        partyChanges.reset()
        PartyTeamMemory.clear()
        stopPartyWatch()
        PresenceController.reset()
        val version = _state.value.appVersion
        _state.reset(
            AppState(
                appVersion = version,
                usualMode = usual,
                statusLine = PartyStatusLine.noParty(usual, settings.wording),
                appSettings = settings,
                signInLine = SignInWords.NOT_SIGNED_IN,
                signingOut = true,
                // Sign-out is the settled signed-out state for the session gate.
                sessionProof = SignInProof.NO_SIGN_IN
            )
        )
        // Guard the backend session-clear. Every other call into the backend is wrapped
        // in error handling; logout was the lone exception, so any throwable from
        // clearSession() propagated uncaught on the main thread and crashed the entire
        // app. The clear runs in an application scope, not viewModelScope: Back or a
        // finished Activity cancels viewModelScope and would leave the old tokens on
        // disk. The token clear and the backup clear are separate, so one failure can
        // never skip the other.
        runSignOutCleanup(app, message)
        // Nothing is kept running for a sign-in that is gone.
        LinkService.stop(getApplication())
        PartyLink.clear()
        SessionLog.clear()
        SessionLog.add("Signed out.")
        log("Signed out. Not signed in yet.")
        if (keepMessage != null) log(keepMessage)
    }

    /**
     * Clear the saved tokens and backups. When the marker is on disk, a failed
     * clear can finish at the next launch and the login screen returns with the
     * true instruction. Without a marker, keep the signing-out screen and offer
     * a retry instead of a permanent dead end.
     */
    private fun runSignOutCleanup(app: Application, message: String?) {
        signOutScope.launch {
            val markerWritten = withContext(Dispatchers.IO) {
                Session.markSignOutPending(app)
            }
            if (!markerWritten) {
                log("The sign-out marker could not be written.")
            }
            val cleared = runCatching {
                withContext(Dispatchers.IO) { authRepository.clearSession() }
            }.getOrElse { e ->
                log("The sign-in cleanup did not finish: ${e.message}")
                false
            }
            runCatching {
                withContext(Dispatchers.IO) {
                    // Backups belong to the account that signed out, not the next one.
                    val folder = File(
                        app.filesDir,
                        com.fortnitecloudsync.data.SettingsBackupStore.FOLDER
                    )
                    com.fortnitecloudsync.data.SettingsBackupStore(folder).clear()
                }
            }.onFailure { e -> log("The settings backups could not be cleared: ${e.message}") }
            if (cleared) {
                signOutKeepMessage = null
                _state.value = _state.value.copy(signingOut = false, signInError = message)
            } else {
                // The saved tokens are still on disk. Only a marker really on disk
                // makes "close and open again" true; without one, offer a retry.
                val marked = withContext(Dispatchers.IO) { Session.hasSignOutMarker(app) }
                val failed = if (marked) SIGN_OUT_NOT_FINISHED else SIGN_OUT_NOT_FINISHED_RETRY
                val sentence = if (message != null) "$message $failed" else failed
                log(sentence)
                if (marked) signOutKeepMessage = null
                _state.value = _state.value.copy(
                    signingOut = !marked,
                    signInError = sentence
                )
            }
        }
    }

    companion object {
        const val SIGN_OUT_NOT_FINISHED =
            "Sign-out did not finish. The saved sign-in is still on this phone. Close the app and open it again."

        const val SIGN_OUT_NOT_FINISHED_RETRY =
            "Sign-out did not finish. The saved sign-in is still on this phone. Try signing out again."
    }

}
