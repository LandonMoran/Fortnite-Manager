package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.token.SignInProof
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Authentication repository backed by the epic-auth module and the saved session.
//
// The access token is read from [Session] every time, so a renewal that happened
// in the background is used by the next call. The refresh token lives in
// app-private storage, never in this class and never in the repository.
class AuthRepository {

    val accessToken: String?
        get() = Session.epicToken()

    val accountId: String?
        get() = Session.accountId()

    val refreshToken: String?
        get() = null

    val isAuthenticated: Boolean
        get() = Session.hasSignIn()

    /** True when the saved sign-in still works. No browser, no code. */
    fun restoreSession(): Boolean = Session.restore()

    /**
     * Start with the saved sign-in only when one cheap call proves it. No saved
     * sign-in is not a failure and says nothing.
     */
    fun startSession(): SignInProof = Session.proveSignIn()

    /** True only when the saved token store confirmed the clear. */
    fun clearSession(): Boolean {
        val cleared = Session.signOut()
        runCatching { AppBackend.clearSession() }.onFailure { e ->
            SessionLog.add(
                "The sign-in cleanup did not finish.",
                e.message ?: e.javaClass.simpleName
            )
        }
        return cleared
    }

    fun getAuthorizationUrl(): String = AppBackend.getAuthorizationUrl()

    suspend fun extractCode(input: String): String? = withContext(Dispatchers.Default) {
        AppBackend.extractCodeFromInput(input)
    }

    // The token request is one blocking call: it returns when Epic answers, and not at all
    // when the connection stalls. Callers run it on their own thread and give it a time
    // limit, because a coroutine timeout cannot stop a blocked call.
    fun exchangeCodeNow(code: String): Result<String> {
        return try {
            val result = AppBackend.exchangeCodeLogin(code)

            if (result.success && result.accessToken != null && result.accountId != null) {
                val saved = Session.saveSignIn(
                    accessToken = result.accessToken,
                    refreshToken = result.refreshToken,
                    accountId = result.accountId,
                    expiresInSeconds = result.expiresInSeconds,
                    refreshExpiresInSeconds = result.refreshExpiresInSeconds
                )
                if (!saved) {
                    Result.failure(Exception(SignInWords.SIGN_IN_NOT_SAVED))
                } else {
                    Result.success(result.message)
                }
            } else {
                Result.failure(
                    Exception(result.message.ifBlank { "Epic refused the sign-in code." })
                )
            }
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: "the token request failed"
            Result.failure(Exception(reason))
        }
    }

    /**
     * Python's `verify_token`: the one call that proves a token still works.
     *
     * The token comes from [Session] and is handed to the sign-in object first, because
     * Python checks the same `AUTH` object it signs in with. Without that hand-over the
     * verifier sees an empty session and always answers false.
     */
    suspend fun verifyToken(): Boolean = withContext(Dispatchers.IO) {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return@withContext false
        runCatching { AppBackend.restoreSession(token, accountId, null) }
        try {
            AppBackend.verifyToken()
        } catch (e: Exception) {
            // A refused check still says why in the session log, so a dropped call
            // is not read as "not signed in". The line holds no token and no
            // account id: only the error's own name and words.
            SessionLog.add(
                "The sign-in check did not answer.",
                e.javaClass.simpleName + ": " + (e.message ?: "").take(160)
            )
            false
        }
    }
}
