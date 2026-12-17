package com.fortnitecloudsync.data

import android.content.Context
import com.fortnitecloudsync.data.token.EncryptedDeviceKeyStore
import com.fortnitecloudsync.data.token.LaunchToken
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SharedPreferencesTokenStore
import com.fortnitecloudsync.data.token.SignInProof
import java.io.File

/**
 * The app's one sign-in. It keeps the tokens in app-private storage and renews
 * them silently, so a launch never needs a browser or a one-time code.
 *
 * The device key is kept too, encrypted with a key from the Android keystore, so
 * a launch renews with the key before the saved refresh token.
 */
object Session {

    private var keeper: SessionKeeper? = null
    private var appContext: Context? = null

    /** True while a sign-out marker waits for the saved tokens to be cleared. */
    @Volatile private var signOutPending = false

    /** One launch token for the process, so its short life is reused. */
    private var launcher: LaunchToken? = null

    /** The web sign-in number, so a late exchange after Leave is ignored. */
    private var attemptSeq = 0
    @Volatile private var activeAttempt = 0
    @Volatile private var cancelledAttempt = 0
    private val boundAttempt = ThreadLocal<Int>()

    /** Start one sign-in exchange and return its number. */
    fun beginSignInAttempt(): Int {
        val next = synchronized(this) {
            attemptSeq += 1
            attemptSeq
        }
        activeAttempt = next
        return next
    }

    /** True while this exchange is still the open one and was not left. */
    fun isSignInAttemptActive(attempt: Int): Boolean =
        activeAttempt == attempt && cancelledAttempt < attempt

    /** The user left Epic's sign-in page, so a late result must be ignored. */
    fun cancelSignInAttempt(attempt: Int? = null) {
        synchronized(this) {
            val current = activeAttempt
            // A timeout may cancel only its own attempt, never a newer sign-in.
            if ((attempt == null || attempt == current) && current > cancelledAttempt) {
                cancelledAttempt = current
            }
        }
    }

    /** The current sign-in attempt number, for a startup check to detect a new sign-in. */
    fun currentSignInAttempt(): Int = activeAttempt

    /** Tie this worker thread to one sign-in attempt, so a late save is refused. */
    fun bindSignInAttempt(attempt: Int) {
        boundAttempt.set(attempt)
    }

    fun clearBoundSignInAttempt() {
        boundAttempt.remove()
    }

    fun configure(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (keeper == null) {
            // A party-token failure writes one line to the log CopyLog copies.
            // The device key is kept encrypted, with a key from the Android keystore.
            keeper = SessionKeeper(
                store = SharedPreferencesTokenStore(app),
                deviceKeyStore = EncryptedDeviceKeyStore(app),
                log = StatusLog::add
            )
        }
        // A sign-out that was interrupted last time is finished before any saved
        // sign-in can be proved. The marker stays until the token clear succeeds.
        finishPendingSignOut(app)
    }

    /** Write the marker that makes an interrupted sign-out finish at the next launch. */
    fun markSignOutPending(context: Context): Boolean {
        // Treat this process as signed out at once, before the disk clear runs.
        signOutPending = true
        val file = File(context.applicationContext.filesDir, SIGN_OUT_PENDING_FILE)
        return runCatching { file.writeText("pending"); true }.getOrDefault(false)
    }

    /** True only when the sign-out marker is really on disk for the next launch. */
    fun hasSignOutMarker(context: Context): Boolean =
        File(context.applicationContext.filesDir, SIGN_OUT_PENDING_FILE).isFile

    private fun clearSignOutPending(context: Context) {
        runCatching { File(context.applicationContext.filesDir, SIGN_OUT_PENDING_FILE).delete() }
    }

    private fun finishPendingSignOut(context: Context) {
        val file = File(context.filesDir, SIGN_OUT_PENDING_FILE)
        if (!file.exists()) {
            signOutPending = false
            return
        }
        val current = keeper
        val tokensCleared = current?.signOut() ?: true
        runCatching {
            val folder = File(context.filesDir, SettingsBackupStore.FOLDER)
            SettingsBackupStore(folder).clear()
        }.onFailure { e ->
            StatusLog.detail("settings backup clear failed: " + (e.message ?: e.javaClass.simpleName))
        }
        if (tokensCleared) {
            clearSignOutPending(context)
            signOutPending = false
        } else {
            signOutPending = true
        }
    }

    /**
     * True when the sign-in store exists.
     *
     * False means the start-up setup did not finish, so no token can be read or
     * saved. Every screen must say that plainly instead of "not signed in": the
     * sign-in may look finished and still leave nothing to read.
     */
    fun isReady(): Boolean = keeper != null

    /** True when a sign-in is saved. It does not mean the sign-in still works. */
    fun hasSignIn(): Boolean = !signOutPending && keeper?.hasSignIn() == true

    /** Restore the sign-in without a browser. False means there is no working token. */
    fun restore(): Boolean {
        val token = keeper?.restore() ?: return false
        EpicSession.set(token, keeper?.accountId())
        return true
    }

    /**
     * The one way in on a launch: restore the saved sign-in and prove it with one
     * cheap call, before any signed-in screen opens.
     *
     * No saved sign-in is not an error. A saved sign-in that Epic rejects is
     * cleared here, so it cannot be shown as a working one.
     */
    fun proveSignIn(): SignInProof = StatusLog.withGeneration(StatusLog.currentGeneration()) {
        if (signOutPending) return@withGeneration SignInProof.NO_SIGN_IN
        val current = keeper ?: return@withGeneration SignInProof.NO_SIGN_IN
        val proof = current.prove()
        when (proof) {
            SignInProof.WORKING -> EpicSession.set(current.epicToken(), current.accountId())
            SignInProof.NO_SIGN_IN, SignInProof.REJECTED, SignInProof.UNREACHABLE ->
                EpicSession.clear()
        }
        proof
    }

    fun saveSignIn(
        accessToken: String,
        refreshToken: String?,
        accountId: String,
        expiresInSeconds: Long,
        refreshExpiresInSeconds: Long
    ): Boolean {
        val current = keeper ?: return false
        // A late exchange after the user left Epic's sign-in page must not save a sign-in.
        val bound = boundAttempt.get()
        if (bound != null) {
            if (!isSignInAttemptActive(bound)) return false
        } else if (activeAttempt > 0 && !isSignInAttemptActive(activeAttempt)) {
            return false
        }
        val saved = current.saveSignIn(
            accessToken = accessToken,
            refreshToken = refreshToken,
            accountId = accountId,
            expiresInSeconds = expiresInSeconds,
            refreshExpiresInSeconds = refreshExpiresInSeconds
        )
        if (!saved) return false
        // A new sign-in replaces the old one, so any old sign-out marker is done.
        appContext?.let { clearSignOutPending(it) }
        signOutPending = false
        // A new sign-in has its own launch token; the old one belonged to the old account.
        launcher?.forget()
        EpicSession.set(accessToken, accountId)
        return true
    }

    /** The Epic token for cloud storage and the mode switch, renewed when it must be. */
    fun epicToken(): String? {
        val token = keeper?.epicToken()
        if (token != null) {
            EpicSession.set(token, accountId())
        }
        return token
    }

    /**
     * The token the content service takes for a launch link.
     *
     * A browser sign-in gives that token straight away. The device key gives an
     * opaque token instead, so one exchange call and one trade make the `eg1`
     * token the launch service wants. Null means nothing was sent: an opaque
     * token there answers 503 and is never reported as a mode change.
     */
    fun launchToken(): String? = launch().value()

    /** Why no launch token was made, in one plain sentence, or null. */
    fun launchFailureSentence(): String? = launch().failure

    private fun launch(): LaunchToken =
        launcher ?: LaunchToken(
            savedToken = { epicToken() },
            log = StatusLog::add,
            // A saved sign-in whose renewal failed keeps its own sentence; it is
            // not the same as having no saved sign-in at all.
            signInFailure = { if (hasSignIn()) lastFailureSentence() else null }
        ).also { launcher = it }

    /** A fresh `eg1` token now, for a service that refused the saved one. */
    fun freshEpicToken(): String? = keeper?.freshEpicToken()

    /** Renew the saved sign-in now, silently. False means it did not finish. */
    fun renewNow(): Boolean = keeper?.renewNow() == true

    /** The EAS token the party and chat services accept. */
    fun partyToken(): String? = keeper?.partyToken()

    fun accountId(): String? = keeper?.accountId() ?: EpicSession.accountId

    /** One spoken sentence after a failed renewal, or null when nothing failed. */
    fun lastFailureSentence(): String? = keeper?.lastFailure

    /** The party failure, kept apart so it never reads as a sign-in failure. */
    fun partyFailureSentence(): String? = keeper?.partyFailure

    /** The Party tab opened, or the app came back: allow one fresh party try. */
    fun retryParty() {
        keeper?.retryParty()
    }

    /** The party service refused the token: discard the saved pair and mint one fresh. */
    fun renewPartyToken(): String? = keeper?.renewPartyToken()

    /** Why Epic ended the saved sign-in, kept after the store was cleared. */
    fun endedSentence(): String? = keeper?.endedSentence

    /** The line about the saved key, said once, then null. */
    fun takeDeviceKeySentence(): String? = keeper?.takeDeviceKeySentence()

    /** Deliver each saved-key line as soon as it is ready, including from a worker. */
    fun setDeviceKeyListener(listener: (String) -> Unit) {
        keeper?.setDeviceKeyListener(listener)
    }

    /** True when this phone holds a device key. */
    fun hasDeviceKey(): Boolean = keeper?.hasDeviceKey() == true

    /** Forget the key and the sign-in, so a lost phone is revocable. */
    fun forgetDevice(): String {
        appContext?.let { markSignOutPending(it) }
        val line = try {
            keeper?.forgetDevice() ?: "Device key removed. You will need to sign in again."
        } catch (e: Exception) {
            // The saved tokens could not be cleared. Keep the marker set so the
            // next launch finishes the clear, and let the UI report the failure.
            signOutPending = true
            throw e
        } finally {
            launcher?.forget()
            LaunchGuard.clear()
            EpicSession.clear()
        }
        // The keeper throws unless the token clear was confirmed, so the marker
        // can be removed only after this successful return.
        appContext?.let { clearSignOutPending(it) }
        signOutPending = false
        return line
    }

    /** Clear the saved sign-in and say whether the token store confirmed the clear. */
    fun signOut(): Boolean {
        val context = appContext
        if (context != null) markSignOutPending(context)
        val cleared = keeper?.signOut() ?: true
        launcher?.forget()
        LaunchGuard.clear()
        EpicSession.clear()
        if (cleared) {
            context?.let { clearSignOutPending(it) }
            signOutPending = false
        } else {
            signOutPending = true
        }
        return cleared
    }

    /** The file that marks a sign-out still being cleared on disk. */
    const val SIGN_OUT_PENDING_FILE = "sign-out-pending"
}
