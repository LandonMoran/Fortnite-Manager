package com.fortnitecloudsync.data.token

import com.fortnitecloud.epic.PYTHON_REQUESTS_USER_AGENT
import com.fortnitecloud.epic.refreshTokenBody
import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.eosparties.EpicUserAgent
import java.util.Base64

/**
 * The two account-service requests the sign-in keeper makes, kept apart from the
 * keeper so its file stays small enough to read and to push.
 *
 * Neither request changed with the party fix. Their method, URL, header names,
 * header order and body are the ones the recorded Python run shows.
 */
internal object SessionRequests {

    /** The Epic `eg1` renewal, `grant_type=refresh_token`. */
    fun refresh(refreshToken: String, clientId: String, clientSecret: String): EpicRequest =
        EpicRequest(
            method = "POST",
            url = SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH,
            // `requests` writes its own headers first and the call's headers after them, in
            // this order, as the recorded Python token request shows.
            headers = listOf(
                "User-Agent" to PYTHON_REQUESTS_USER_AGENT,
                "Accept-Encoding" to "gzip, deflate",
                "Accept" to "*/*",
                "Connection" to "keep-alive",
                "Authorization" to "basic " + Base64.getEncoder()
                    .encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8)),
                "Content-Type" to "application/x-www-form-urlencoded"
            ),
            // `urllib.parse.urlencode`, as the Python token request writes it: a space is `+`.
            body = refreshTokenBody(refreshToken)
        )

    /**
     * Timeouts for the one verify call inside the launch proof. The request
     * bytes stay identical to Python; only the wait is shorter, so one verify
     * call finishes well inside [SessionKeeper.PROVE_LIMIT_MS] even when the
     * phone tries more than one address.
     */
    const val VERIFY_CONNECT_TIMEOUT_MS = 3_000
    const val VERIFY_READ_TIMEOUT_MS = 5_000

    /** The one cheap call that needs a real token: Epic's own token check. */
    fun verify(token: String): EpicRequest = EpicRequest(
        method = "GET",
        url = SessionKeeper.ACCOUNT_HOST + SessionKeeper.VERIFY_PATH,
        headers = listOf(
            "Authorization" to "bearer $token",
            "Accept" to "*/*",
            "User-Agent" to EpicUserAgent.VALUE,
            "Accept-Encoding" to "gzip, deflate",
            "Connection" to "keep-alive"
        ),
        body = null,
        connectTimeoutMs = VERIFY_CONNECT_TIMEOUT_MS,
        readTimeoutMs = VERIFY_READ_TIMEOUT_MS
    )
}
