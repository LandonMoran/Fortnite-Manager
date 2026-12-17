package com.fortnitecloudsync.data.token

import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.data.HttpUrlConnectionTransport
import com.fortnitecloudsync.data.field
import java.util.Base64

/**
 * The two calls that turn a saved sign-in into the token the launch service takes.
 *
 * Proved live on 2026-12-12:
 *
 * ```
 * GET https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange
 * Authorization: bearer <saved sign-in token>
 * -> {"code":"..."}
 * ```
 *
 * ```
 * POST https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token
 * Authorization: basic <PC game client>
 * Content-Type: application/x-www-form-urlencoded
 *
 * grant_type=exchange_code&exchange_code=<code>&token_type=eg1
 * -> {"access_token":"eg1~...","expires_in":7200,...}
 * ```
 *
 * `token_type=eg1` is part of the body. Without it the same call answers
 * 400 `exchange_code_not_found`.
 *
 * The saved token from the device key is opaque, 32 hex characters. The launch
 * service rejects it with 503 `errors.com.epicgames.service_unavailable`,
 * "There was an issue verifying token". So an opaque token is never sent there.
 */
internal object LaunchTokenRequests {

    const val EXCHANGE_PATH = "/account/api/oauth/exchange"

    /** Ask for the one-time code that the PC game client trades for an `eg1` token. */
    fun exchange(savedToken: String): EpicRequest = EpicRequest(
        method = "GET",
        url = SessionKeeper.ACCOUNT_HOST + EXCHANGE_PATH,
        headers = listOf("Authorization" to "bearer $savedToken"),
        body = null
    )

    /** Trade the code for the `eg1` token the launch service accepts. */
    fun mint(code: String, clientId: String, clientSecret: String): EpicRequest = EpicRequest(
        method = "POST",
        url = SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH,
        headers = listOf(
            "Authorization" to "basic " + Base64.getEncoder()
                .encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8)),
            "Content-Type" to "application/x-www-form-urlencoded"
        ),
        body = DeviceAuthRequests.form(
            listOf(
                "grant_type" to "exchange_code",
                "exchange_code" to code,
                "token_type" to "eg1"
            )
        )
    )
}

/**
 * The token the content service accepts for a launch link.
 *
 * A browser sign-in already returns `eg1`, so that token is used as it is. The
 * device key returns an opaque token, so the app asks for a one-time code and
 * trades it for an `eg1` token, then keeps that token until it nearly expires.
 *
 * [value] is null when no `eg1` token could be made. In that case nothing is
 * sent to the launch service, because an opaque token there only earns a 503,
 * and a 503 must never be reported as a mode change.
 *
 * Every call blocks. On Android, call it from a worker thread.
 */
class LaunchToken(
    private val savedToken: () -> String?,
    private val transport: EpicTransport = HttpUrlConnectionTransport(),
    private val now: () -> Long = System::currentTimeMillis,
    private val clientId: String = EPIC_CLIENT_ID,
    private val clientSecret: String = EPIC_CLIENT_SECRET,
    private val log: (String) -> Unit = {},
    /** Why a saved sign-in gave no token, when the renewal itself failed. */
    private val signInFailure: () -> String? = { null }
) {

    /** Why no token was made, in one plain sentence. Null after a good token. */
    var failure: String? = null
        private set

    private var minted: String? = null
    private var mintedExpiresAtMs = 0L

    /** An `eg1` token, or null. Null means nothing may be sent to the launch service. */
    fun value(): String? {
        failure = null
        val current = savedToken()
        if (current.isNullOrBlank()) {
            failure = signInFailure()?.takeIf { it.isNotBlank() } ?: NO_SIGN_IN
            return null
        }
        // A browser sign-in already gives the token the launch service wants.
        if (current.startsWith(EG1_PREFIX)) return current

        val cached = minted
        if (cached != null && now() < mintedExpiresAtMs - EXPIRY_MARGIN_MS) return cached

        val code = oneTimeCode(current) ?: return null
        val response = try {
            transport.send(LaunchTokenRequests.mint(code, clientId, clientSecret))
        } catch (e: Exception) {
            log("Launch token: no answer when trading the code. " + reason(e))
            failure = EXCHANGE_REFUSED
            return null
        }
        if (response.status != 200) {
            // Keeps Epic's own code in the log; the player hears one plain sentence.
            log("Launch token: the trade answered HTTP ${response.status} " + epicCode(response.body))
            failure = EXCHANGE_REFUSED
            return null
        }
        val token = field(response.body, "access_token")
        if (token.isNullOrBlank() || !token.startsWith(EG1_PREFIX)) {
            log("Launch token: Epic returned no eg1 token.")
            failure = EXCHANGE_REFUSED
            return null
        }
        val seconds = field(response.body, "expires_in")?.toLongOrNull() ?: DEFAULT_SECONDS
        minted = token
        mintedExpiresAtMs = now() + seconds * 1000L
        log("Launch token: a fresh eg1 token, good for $seconds seconds.")
        return token
    }

    /** Trade the saved sign-in for the one-time code. Null means nothing more is sent. */
    private fun oneTimeCode(saved: String): String? {
        val response = try {
            transport.send(LaunchTokenRequests.exchange(saved))
        } catch (e: Exception) {
            log("Launch token: no answer for the one-time code. " + reason(e))
            failure = EXCHANGE_REFUSED
            return null
        }
        if (response.status != 200) {
            log("Launch token: the one-time code answered HTTP ${response.status} " + epicCode(response.body))
            failure = EXCHANGE_REFUSED
            return null
        }
        val code = field(response.body, "code")
        if (code.isNullOrBlank()) {
            log("Launch token: Epic sent no one-time code.")
            failure = EXCHANGE_REFUSED
            return null
        }
        return code
    }

    /** Drop the kept token, so a new sign-in mints its own. */
    fun forget() {
        minted = null
        mintedExpiresAtMs = 0L
        failure = null
    }

    private fun reason(e: Exception): String =
        e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName

    /** Epic's own error code, for the log only. */
    private fun epicCode(body: String): String =
        field(body, "errorCode")?.let { "[$it]" } ?: ""

    companion object {

        /** The prefix of every Epic `eg1` token. */
        const val EG1_PREFIX = "eg1~"

        /** Said when there is no saved sign-in at all. */
        const val NO_SIGN_IN =
            "Not signed in to Epic. Sign in to Epic, then try the switch again. " +
                "Nothing was sent."

        /** Said when the saved sign-in could not become a launch token. */
        const val EXCHANGE_REFUSED =
            "Epic would not give the game a sign-in for this. Nothing was sent."

        private const val DEFAULT_SECONDS = 7_200L

        /** Renew this far before the end, so a launch never races the expiry. */
        private const val EXPIRY_MARGIN_MS = 60_000L
    }
}
