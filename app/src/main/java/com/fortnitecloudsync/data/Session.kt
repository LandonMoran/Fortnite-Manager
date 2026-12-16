package com.fortnitecloudsync.data

import android.content.Context
import com.fortnitecloudsync.data.token.EncryptedDeviceKeyStore
import com.fortnitecloudsync.data.token.LaunchToken
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SharedPreferencesTokenStore
import com.fortnitecloudsync.data.token.SignInProof

/**
 * The app's one sign-in. It keeps the tokens in app-private storage and renews
 * them silently, so a launch never needs a browser or a one-time code.
 *
 * The device key is kept too, encrypted with a key from the Android keystore, so
 * a launch renews with the key before the saved refresh token.
 */
object Session {

    private var keeper: SessionKeeper? = null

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
        if (keeper == null) {
            // A party-token failure writes one line to the log CopyLog copies.
            // The device key is kept encrypted, with a key from the Android keystore.
            keeper = SessionKeeper(
                store = SharedPreferencesTokenStore(context),
                deviceKeyStore = EncryptedDeviceKeyStore(context),
                log = StatusLog::add
            )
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
    fun hasSignIn(): Boolean = keeper?.hasSignIn() == true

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
    fun proveSignIn(): SignInProof {
        val current = keeper ?: return SignInProof.NO_SIGN_IN
        val proof = current.prove()
        when (proof) {
            SignInProof.WORKING -> EpicSession.set(current.epicToken(), current.accountId())
            SignInProof.NO_SIGN_IN, SignInProof.REJECTED, SignInProof.UNREACHABLE ->
                EpicSession.clear()
        }
        return proof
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
        launcher ?: LaunchToken(savedToken = { epicToken() }, log = StatusLog::add)
            .also { launcher = it }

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
        val line = keeper?.forgetDevice() ?: "Device key removed. You will need to sign in again."
        launcher?.forget()
        LaunchGuard.clear()
        EpicSession.clear()
        return line
    }

    fun signOut() {
        keeper?.signOut()
        launcher?.forget()
        LaunchGuard.clear()
        EpicSession.clear()
    }
}
