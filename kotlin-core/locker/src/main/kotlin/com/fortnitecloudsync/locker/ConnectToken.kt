package com.fortnitecloudsync.locker

import kotlinx.datetime.Clock

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.Base64

// The EOS Connect token the Locker service accepts.
//
// Proven live (2026-12-12, his own account). This is the same two-part grant the
// party token uses, with a different grant type: the eg1 Epic token is traded
// for a Connect token that names the Fortnite deployment.
//
//   POST https://api.epicgames.dev/auth/v1/oauth/token
//        Authorization: Basic <base64(clientId:clientSecret)>
//        Content-Type: application/x-www-form-urlencoded
//
//        grant_type=external_auth
//        &external_auth_type=epicgames_access_token
//        &external_auth_token=<eg1>
//        &deployment_id=62a9473a2dca46b29ccf17577fcf42d7
//        &nonce=_
//
// The answer holds access_token, expires_in and features. features names what
// this token may use, LockerService among them. Epic sends expires_in 3599, and
// that number is the life of the token. The token is reused until one minute
// before it, then minted again. A two-hour default kept a dead token for an hour,
// and every locker call in that hour was refused.
class ConnectToken(
    private val transport: PartyTransport,
    private val clientId: String,
    private val clientSecret: String,
    private val deploymentId: String = FORTNITE_DEPLOYMENT_ID,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val userAgent: String = EpicUserAgent.VALUE
) {

    @Volatile
    var accessToken: String? = null
        private set

    @Volatile
    var expiresAtMs: Long = 0L
        private set

    @Volatile
    var features: List<String> = emptyList()
        private set

    /** The account this token was minted for, so another account never reuses it. */
    @Volatile
    private var owner: String? = null

    /** Bumped by clear(), so a mint that started before a clear cannot store its token. */
    private val lock = Any()
    private var generation = 0L
    private var mintSeq = 0L

    /** A token the locker service accepts right now, reused while it is valid. */
    fun validToken(
        epicAccessToken: String,
        owner: String? = null,
        isCurrent: () -> Boolean = { true }
    ): String {
        if (!isCurrent()) {
            throw LockerException.fromMessage(null, "You are not signed in, so I cannot open your locker.")
        }
        val current = synchronized(lock) {
            val token = accessToken
            if (!token.isNullOrBlank() &&
                nowMs() < expiresAtMs - EXPIRY_MARGIN_MS &&
                (owner == null || this.owner == owner) &&
                isCurrent()
            ) token else null
        }
        if (current != null) return current
        return request(epicAccessToken, owner, isCurrent)
    }

    /** Drop the token, so the next call asks for a fresh one. */
    fun clear() {
        synchronized(lock) {
            accessToken = null
            expiresAtMs = 0L
            features = emptyList()
            owner = null
            generation += 1
        }
    }

    /** The one request. It is also the call the tests compare byte for byte. */
    fun request(
        epicAccessToken: String,
        owner: String? = null,
        isCurrent: () -> Boolean = { true }
    ): String {
        if (epicAccessToken.isBlank()) {
            throw LockerException.fromMessage(null, "You are not signed in, so I cannot open your locker.")
        }
        if (!isCurrent()) {
            throw LockerException.fromMessage(null, "You are not signed in, so I cannot open your locker.")
        }
        val (startGeneration, ticket) = synchronized(lock) {
            mintSeq += 1
            generation to mintSeq
        }
        val response = try {
            transport.send(
                PartyRequest(
                    method = "POST",
                    url = baseUrl + TOKEN_PATH,
                    headers = mapOf(
                        "Authorization" to "Basic " + basic(clientId, clientSecret),
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = body(epicAccessToken)
                )
            )
        } catch (e: Exception) {
            throw LockerException.fromMessage(null, "I could not reach Epic for a locker token. Check your connection.")
        }
        if (!response.isSuccess) throw failure(response)

        val token = field(response.body, "access_token")?.takeIf { it.isNotBlank() }
            ?: throw LockerException.fromMessage(
                response.status,
                "Epic did not give a locker token. Please sign in again."
            )
        val seconds = field(response.body, "expires_in")?.toLongOrNull()
        val stored = synchronized(lock) {
            if (generation != startGeneration || !isCurrent()) {
                false
            } else {
                // Only the newest mint updates the cached token. An older mint that
                // overlapped it still returns its own valid token, so a second caller
                // opening the Locker never turns into a false "not signed in" error.
                if (mintSeq == ticket) {
                    accessToken = token
                    // Epic's own number is the life. When it is absent, the proved life of an
                    // EOS token is used: 3,599 seconds, never two hours.
                    expiresAtMs = nowMs() + (seconds?.times(1000L) ?: EOS_TOKEN_MS)
                    features = featuresIn(response.body)
                    this.owner = owner
                }
                true
            }
        }
        if (!stored) {
            throw LockerException.fromMessage(null, "You are not signed in, so I cannot open your locker.")
        }
        return token
    }

    /**
     * The form body, in the order the live call sent it.
     *
     * The token is form-encoded, as a form value must be: it is base64url in
     * practice, but one `+` or `&` inside it would split the body and Epic would
     * refuse a token that is perfectly good.
     */
    fun body(epicAccessToken: String): String =
        "grant_type=external_auth" +
            "&external_auth_type=epicgames_access_token" +
            "&external_auth_token=" + encode(epicAccessToken) +
            "&deployment_id=" + deploymentId +
            "&nonce=_"

    private fun failure(response: PartyResponse): LockerException {
        val sentence = when (response.status) {
            401 -> "Epic refused the locker token. Please sign in again."
            403 -> "Epic refused the locker token. A new sign-in will not help."
            429 -> "Epic is busy with the locker token. Wait a moment and try again."
            in 500..599 -> "Epic had a problem with the locker token. Try again in a moment."
            else -> "Epic refused the locker token. It sent code ${response.status}."
        }
        return LockerException(response.status, null, sentence)
    }

    companion object {
        // One place names this route: [com.fortnitecloudsync.eosparties.TokenRoutes].
        // The locker token is the auth/v1 external_auth token, never the party one.
        const val DEFAULT_BASE_URL = com.fortnitecloudsync.eosparties.TokenRoutes.EAS_BASE_URL
        const val TOKEN_PATH = com.fortnitecloudsync.eosparties.TokenRoutes.EOS_PATH
        const val FORTNITE_DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"
        const val EXPIRY_MARGIN_MS = 60_000L
        const val LOCKER_FEATURE = "LockerService"

        /** The proved life of an EOS token: 3,599 seconds. */
        const val EOS_TOKEN_SECONDS = 3_599L
        private const val EOS_TOKEN_MS = EOS_TOKEN_SECONDS * 1000L

        /** One form value, UTF-8, as a browser sends it. */
        fun encode(value: String): String =
            java.net.URLEncoder.encode(value, "UTF-8")

        private fun basic(clientId: String, clientSecret: String): String =
            Base64.getEncoder().encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8))

        // The answer is flat JSON of strings, numbers and one array of feature
        // names. These two readers pull what the code needs without a library.
        fun field(body: String, name: String): String? =
            Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
                ?: Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*([0-9]+)").find(body)?.groupValues?.get(1)

        fun featuresIn(body: String): List<String> {
            val at = body.indexOf("\"features\"")
            if (at < 0) return emptyList()
            val open = body.indexOf('[', at)
            val close = body.indexOf(']', at)
            if (open < 0 || close < open) return emptyList()
            return Regex("\"([^\"]+)\"").findAll(body.substring(open, close))
                .map { it.groupValues[1] }
                .toList()
        }
    }
}
