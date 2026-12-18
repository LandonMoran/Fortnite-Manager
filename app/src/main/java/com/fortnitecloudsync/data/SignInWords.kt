package com.fortnitecloudsync.data

import java.util.Locale

/**
 * The words a sign-in failure is said with, in one place.
 *
 * Every sentence here is heard, never read, so each one is short and says what
 * to do. Two rules decide the words:
 *
 * * a refusal from Epic is never called a connection problem, and
 * * a sign-in that did not finish says so, and says where to finish it.
 */
object SignInWords {

    /** A token is saved and Epic accepted it. */
    const val SIGNED_IN = "Signed in."

    /**
     * Signed in, and a device key is stored, so Epic will not ask for a code again.
     * Spoken after `Sign-in.`, so the whole line is `Sign-in. Signed in, and it will
     * not ask again.`
     */
    const val SIGNED_IN_NO_ASK = "Signed in, and it will not ask again."

    /**
     * Epic refused the stored device key: he changed his password or revoked the key.
     * Spoken after `Sign-in.`, so the whole line is `Sign-in. The key was refused.
     * Sign in again.`
     */
    const val KEY_REFUSED = "The key was refused. Sign in again."

    /** Nothing is saved. He has never signed in, or he signed out. */
    const val NOT_SIGNED_IN = "Not signed in."

    /** A token is saved and Epic will not take it any more. */
    const val EXPIRED = "Sign-in expired."

    /** No token at all: the sign-in did not finish, or the saved one is gone. */
    const val NOT_FINISHED = "Your sign-in did not finish. Open Settings and sign in again."

    /** The sign-in store was never built, so no token can be read or saved. */
    const val NOT_READY = "The sign-in did not start. Restart the app, then sign in again."

    /** Epic answered, and the answer is no. It is not the connection. */
    const val REFUSED = "Epic refused the request. Sign in again."

    /** Epic could not be asked. The saved sign-in is kept. */
    const val NO_ANSWER = "Epic did not answer. Check your connection, then try again."

    /** Epic answered with a body this app could not read. */
    const val UNREADABLE = "Epic sent an answer the app could not read. Try again."

    /** Epic was asked for a profile and said no (401). */
    const val PROFILE_REFUSED = REFUSED

    /** Epic refused the profile request itself (403). A new sign-in will not help. */
    const val PROFILE_FORBIDDEN = "Epic refused the profile request. A new sign-in will not help."

    /** Epic was asked for a profile and did not answer. */
    const val PROFILE_NO_ANSWER = "Epic did not answer. Check your connection, then refresh again."

    /** The code exchange itself was refused. A code works once, and only for a few minutes. */
    const val CODE_REFUSED = "Epic refused the sign-in code. Sign in again to get a new code."

    /** The code exchange got no answer. */
    const val CODE_NO_ANSWER =
        "Epic did not answer the sign-in. Check your connection, then sign in again."

    /** The check at launch could not reach Epic. The sign-in is kept. */
    const val NOT_CHECKED = "Sign-in not checked. Epic could not be reached."

    /**
     * The check at launch gave no answer in time. The sign-in is kept, and the
     * sign-in button still works, so this says what to do instead of locking him out.
     */
    const val NOT_ANSWERED_YET = "Epic did not answer yet. Choose Sign in to try again."

    /** The sentence for a saved sign-in that is gone, kept where the screens can read it. */
    const val SIGN_IN_AGAIN = "Your saved Epic sign-in is no longer valid. Sign in again."

    /**
     * Why the token exchange failed, from Epic's own message.
     *
     * A message that names a network failure keeps the network words. Anything
     * else is Epic refusing the code, which is a different sentence and a
     * different action.
     */
    fun exchangeFailed(message: String): String {
        if (message == SIGN_IN_NOT_SAVED) return SIGN_IN_NOT_SAVED
        val text = message.lowercase(Locale.ROOT)
        val unreadable = text.contains("could not read") ||
            text.contains("not a json object") ||
            text.contains("malformed") ||
            text.contains("json")
        if (unreadable) return UNREADABLE
        val network = text.contains("sign-in request failed") ||
            text.contains("could not reach") ||
            text.contains("could not connect") ||
            text.contains("timed out") ||
            text.contains("timeout") ||
            text.contains("unknown host") ||
            text.contains("unable to resolve host") ||
            text.contains("network is unreachable") ||
            text.contains("no route to host")
        return if (network) CODE_NO_ANSWER else CODE_REFUSED
    }

    /** Forget this device could not finish removing the key. */
    const val DEVICE_KEY_NOT_REMOVED =
        "The device key could not be removed. It is still on this phone. " +
            "Sign in again, then choose Forget this device again."

    /** Forget this device could not finish clearing the saved sign-in token store. */
    const val DEVICE_SIGN_IN_NOT_REMOVED =
        "Your saved Epic sign-in could not be removed. It is still on this phone. " +
            "Close the app and open it again."

    /** The one sentence for a Forget this device failure, naming only what failed. */
    fun forgetDeviceFailure(tokensCleared: Boolean, keyCleared: Boolean): String = when {
        !tokensCleared && !keyCleared ->
            DEVICE_KEY_NOT_REMOVED + " " + DEVICE_SIGN_IN_NOT_REMOVED
        !tokensCleared -> DEVICE_SIGN_IN_NOT_REMOVED
        !keyCleared -> DEVICE_KEY_NOT_REMOVED
        else -> DEVICE_SIGN_IN_NOT_REMOVED
    }

    /** The sign-in worked but the token store did not keep it. */
    const val SIGN_IN_NOT_SAVED =
        "Your sign-in could not be saved on this phone, so you are still signed out. " +
            "Try signing in again."

    /** The one sentence for a profile read that gave nothing back. */
    fun profileFailure(
        refused: Boolean,
        unreadable: Boolean,
        forbidden: Boolean = false
    ): String = when {
        forbidden -> PROFILE_FORBIDDEN
        refused -> PROFILE_REFUSED
        unreadable -> UNREADABLE
        else -> PROFILE_NO_ANSWER
    }
}
