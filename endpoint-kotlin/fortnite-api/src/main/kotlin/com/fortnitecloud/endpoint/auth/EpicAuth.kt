package com.fortnitecloud.endpoint.auth

import com.fortnitecloud.endpoint.EpicEndpoints
import com.fortnitecloud.endpoint.ServiceEndpoints
import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.EpicApiException
import com.fortnitecloud.endpoint.http.EpicErrors
import com.fortnitecloud.endpoint.http.EpicLog
import com.fortnitecloud.endpoint.http.EpicRequest
import com.fortnitecloud.endpoint.http.EpicTransport
import com.fortnitecloud.endpoint.http.JdkEpicTransport
import com.fortnitecloud.endpoint.http.MalformedResponseException
import com.fortnitecloud.endpoint.http.NotLoggedInException
import com.fortnitecloud.endpoint.http.longOrNull
import com.fortnitecloud.endpoint.http.stringOrNull
import com.fortnitecloud.endpoint.joinUrl
import com.google.gson.JsonObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64

/**
 * Epic account login and token refresh.
 *
 * Flow:
 * 1. [loginWithCode] sends a one-time authorization code, with the public Fortnite
 *    game client credentials, and asks for an `eg1` token. That token is a JWT, so
 *    its permission list can be read.
 * 2. The session is saved with [SessionStore].
 * 3. [accessToken] returns a valid token and refreshes it automatically when it is
 *    within two minutes of expiry.
 * 4. [refresh] rotates both tokens and saves the new refresh token.
 *
 * This class never prints a token. All calls block until the network answers. On
 * Android, call them from a worker thread.
 */
class EpicAuth(
    private val store: SessionStore,
    private val endpoints: ServiceEndpoints = ServiceEndpoints(),
    private val transport: EpicTransport = JdkEpicTransport(),
    private val clock: Clock = Clock.systemUTC(),
    private val clientId: String = EpicEndpoints.CLIENT_ID,
    private val clientSecret: String = EpicEndpoints.CLIENT_SECRET,
) : AccessTokenProvider {

    /** One lock so two callers never spend the same single-use refresh token twice. */
    private val refreshLock = Any()

    /** Exchanges a one-time authorization code for a session and saves it. */
    fun loginWithCode(code: String): EpicSession {
        require(code.isNotBlank()) { "The authorization code is empty." }
        val response = requestToken(
            listOf(
                "grant_type" to "authorization_code",
                "code" to code.trim(),
                "token_type" to "eg1",
            ),
        )
        val session = sessionFrom(response, previous = null)
        store.save(session)
        if (session.displayName.isBlank()) {
            EpicLog.info("Saved a new session.")
        } else {
            EpicLog.info("Saved a new session for ${session.displayName}.")
        }
        return session
    }

    /** Refreshes the saved session and saves the rotated tokens. */
    fun refresh(): EpicSession = synchronized(refreshLock) {
        val previous = store.load() ?: throw NotLoggedInException()
        refresh(previous)
    }

    /**
     * Returns a valid access token.
     *
     * Refreshes first when the token is within two minutes of expiry.
     *
     * @throws NotLoggedInException when there is no saved session.
     */
    override fun accessToken(): String {
        val initial = store.load() ?: throw NotLoggedInException()
        if (!initial.isAccessTokenExpiring(Instant.now(clock), REFRESH_WINDOW)) {
            return initial.accessToken
        }
        return synchronized(refreshLock) {
            // Another caller may have refreshed while this one waited. Read the
            // saved session again so one refresh token is never spent twice.
            val session = store.load() ?: throw NotLoggedInException()
            if (!session.isAccessTokenExpiring(Instant.now(clock), REFRESH_WINDOW)) {
                session.accessToken
            } else {
                EpicLog.info("The access token is close to expiry. Refreshing.")
                refresh(session).accessToken
            }
        }
    }

    /** Returns the saved session. */
    fun loadSession(): EpicSession? = store.load()

    /** Returns the saved session, or throws [NotLoggedInException]. */
    fun requireSession(): EpicSession = store.load() ?: throw NotLoggedInException()

    /** The permission list in the access token of [session]. */
    fun permissions(session: EpicSession = requireSession()): List<String> =
        JwtPermissions.permissions(session.accessToken)

    /** True when the access token lists [permission], for example `social:party`. */
    fun hasPermission(permission: String, session: EpicSession = requireSession()): Boolean =
        permissions(session).any { it == permission }

    private fun refresh(previous: EpicSession): EpicSession {
        val response = try {
            requestToken(
                listOf(
                    "grant_type" to "refresh_token",
                    "refresh_token" to previous.refreshToken,
                    "token_type" to "eg1",
                ),
            )
        } catch (error: EpicApiException) {
            if (error.statusCode == 400 || error.statusCode == 401) {
                throw EpicApiException(
                    error.statusCode,
                    error.errorCode,
                    "${error.message}. The refresh token is no longer valid. " +
                        "Log in again with a new authorization code.",
                    error.responseBody,
                )
            }
            throw error
        }
        val session = sessionFrom(response, previous)
        store.save(session)
        EpicLog.info("Refreshed the access token and saved the new refresh token.")
        return session
    }

    private fun requestToken(fields: List<Pair<String, String>>): JsonObject {
        val body = fields.joinToString("&") { (name, value) ->
            "$name=${URLEncoder.encode(value, StandardCharsets.UTF_8)}"
        }
        val credentials = Base64.getEncoder()
            .encodeToString("$clientId:$clientSecret".toByteArray(StandardCharsets.UTF_8))
        val url = joinUrl(endpoints.accountBase, "/account/api/oauth/token")

        EpicLog.info("POST $url")
        val response = transport.send(
            EpicRequest(
                method = "POST",
                url = url,
                headers = mapOf(
                    "Authorization" to "Basic $credentials",
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Accept" to "application/json",
                    "User-Agent" to USER_AGENT,
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) {
            val error = EpicErrors.from(response.statusCode, response.body)
            EpicLog.warn("The token request failed: HTTP ${response.statusCode} ${error.errorCode.orEmpty()}.")
            throw error
        }
        return EpicErrors.parseObject(response.body, "the token request")
    }

    private fun sessionFrom(response: JsonObject, previous: EpicSession?): EpicSession {
        val accessToken = response.stringOrNull("access_token")?.takeIf { it.isNotBlank() }
            ?: throw MalformedResponseException("The token response has no access_token.")
        val refreshToken = response.stringOrNull("refresh_token")?.takeIf { it.isNotBlank() }
            ?: previous?.refreshToken
            ?: throw MalformedResponseException("The token response has no refresh_token.")
        val accountId = response.stringOrNull("account_id")?.takeIf { it.isNotBlank() }
            ?: previous?.accountId
            ?: throw MalformedResponseException("The token response has no account_id.")

        val now = Instant.now(clock)
        val expiresIn = response.longOrNull("expires_in") ?: DEFAULT_ACCESS_LIFETIME_SECONDS
        val accessExpiry = parseInstant(response.stringOrNull("expires_at")) ?: now.plusSeconds(expiresIn)
        val refreshExpiry = parseInstant(response.stringOrNull("refresh_expires_at"))
            ?: parseInstant(response.stringOrNull("refresh_expires"))
            ?: response.longOrNull("refresh_expires")?.takeIf { it > 0 }?.let { now.plusSeconds(it) }
            ?: response.longOrNull("refresh_expires_in")?.takeIf { it > 0 }?.let { now.plusSeconds(it) }
            ?: previous?.refreshTokenExpiresAt
            ?: now.plus(FALLBACK_REFRESH_LIFETIME)

        return EpicSession(
            accountId = accountId,
            displayName = response.stringOrNull("displayName")
                ?: response.stringOrNull("display_name")
                ?: previous?.displayName.orEmpty(),
            accessToken = accessToken,
            refreshToken = refreshToken,
            accessTokenExpiresAt = accessExpiry,
            refreshTokenExpiresAt = refreshExpiry,
        )
    }

    companion object {
        /** The auth layer refreshes this long before the access token expires. */
        val REFRESH_WINDOW: Duration = Duration.ofMinutes(2)

        private const val DEFAULT_ACCESS_LIFETIME_SECONDS = 3600L
        private val FALLBACK_REFRESH_LIFETIME: Duration = Duration.ofDays(30)
        private const val USER_AGENT = "FortniteCloudEndpoint-Kotlin/0.1"
    }
}
