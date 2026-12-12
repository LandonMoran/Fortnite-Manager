package com.fortnitecloudsync.data

import android.content.Context
import com.fortnitecloudsync.data.token.EncryptedDeviceKeyStore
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
    ) {
        keeper?.saveSignIn(
            accessToken = accessToken,
            refreshToken = refreshToken,
            accountId = accountId,
            expiresInSeconds = expiresInSeconds,
            refreshExpiresInSeconds = refreshExpiresInSeconds
        )
        EpicSession.set(accessToken, accountId)
    }

    /** The Epic token for cloud storage and the mode switch, renewed when it must be. */
    fun epicToken(): String? {
        val token = keeper?.epicToken()
        if (token != null) {
            EpicSession.set(token, accountId())
        }
        return token
    }

    /** The EAS token the party and chat services accept. */
    fun partyToken(): String? = keeper?.partyToken()

    fun accountId(): String? = keeper?.accountId() ?: EpicSession.accountId

    /** One spoken sentence after a failed renewal, or null when nothing failed. */
    fun lastFailureSentence(): String? = keeper?.lastFailure

    /** Why Epic ended the saved sign-in, kept after the store was cleared. */
    fun endedSentence(): String? = keeper?.endedSentence

    /** The line about the saved key, said once, then null. */
    fun takeDeviceKeySentence(): String? = keeper?.takeDeviceKeySentence()

    /** True when this phone holds a device key. */
    fun hasDeviceKey(): Boolean = keeper?.hasDeviceKey() == true

    /** Forget the key and the sign-in, so a lost phone is revocable. */
    fun forgetDevice(): String {
        val line = keeper?.forgetDevice() ?: "Device key removed. You will need to sign in again."
        EpicSession.clear()
        return line
    }

    fun signOut() {
        keeper?.signOut()
        EpicSession.clear()
    }
}
