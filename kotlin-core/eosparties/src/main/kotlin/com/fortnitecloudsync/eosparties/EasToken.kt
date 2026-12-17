package com.fortnitecloudsync.eosparties

import kotlinx.datetime.Clock

import java.util.Base64

// TWO TOKENS, TWO ROUTES. See [TokenRoutes]. This class makes the party token
// only, at `/epic/oauth/v2/token`. The locker, the shop, the sprites and the
// discovery access token use `/auth/v1/oauth/token` (external_auth) instead, and
// the party service refuses that one with 401 "not authenticated".
//
// The party service only accepts one kind of token: an EAS token, the JWT that
// `https://api.epicgames.dev/epic/oauth/v2/token` issues. The raw `eg1` Epic
// token from sign-in is accepted as an identity but refused with 403, and the
// Connect product token is refused with 401. See docs/EOS_PARTIES.md.
//
// Two steps, both proven on a live session:
//
//   GET  {accountBaseUrl}/account/api/oauth/exchange
//        Authorization: Bearer <Epic `eg1` access token>
//        -> {"expiresInSeconds":299,"code":"...","creatingClientId":"..."}
//
//   POST {easBaseUrl}/epic/oauth/v2/token
//        Authorization: Basic <base64(clientId:clientSecret)>
//        Content-Type: application/x-www-form-urlencoded
//
//        grant_type=exchange_code&exchange_code=<code>
//        &deployment_id=<deploymentId>
//        &scope=basic_profile friends_list presence openid
//
//        -> {"access_token":...,"refresh_token":...,"id_token":...,
//            "account_id":...,"scope":...,"expires_in":...}
//
// The token lasts about two hours; the exchange code lasts about five minutes
// and is single use. So this class keeps the token, keeps the refresh token,
// and only asks Epic for a new exchange code when both are gone. That keeps the
// party calls to one request and never spends the code twice.
//
// [state] and [restore] let the app keep both tokens in its own private storage,
// so a new launch renews with the refresh token instead of exchanging a code.
data class EasTokenState(
    val accessToken: String?,
    val refreshToken: String?,
    val accountId: String?,
    val expiresAtMs: Long
)

class EasToken(
    private val transport: PartyTransport,
    private val clientId: String,
    private val clientSecret: String,
    private val deploymentId: String,
    private val scope: String = DEFAULT_SCOPE,
    private val accountBaseUrl: String = DEFAULT_ACCOUNT_BASE_URL,
    private val easBaseUrl: String = DEFAULT_EAS_BASE_URL,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {

    var accessToken: String? = null
        private set
    var refreshToken: String? = null
        private set
    var accountId: String? = null
        private set

    // The scope string Epic said it granted, which is not always the one asked
    // for. Kept for the log and the docs.
    var grantedScope: String? = null
        private set

    private var accessExpiresAtMs = 0L
    private var exchangeCode: String? = null
    private var exchangeCodeExpiresAtMs = 0L

    /** The tokens and the moment they expire, for the app's private storage. */
    fun state(): EasTokenState = EasTokenState(
        accessToken = accessToken,
        refreshToken = refreshToken,
        accountId = accountId,
        expiresAtMs = accessExpiresAtMs
    )

    /** Put back a saved state. A token past its expiry is renewed on the next call. */
    fun restore(saved: EasTokenState) {
        accessToken = saved.accessToken
        refreshToken = saved.refreshToken
        accountId = saved.accountId
        accessExpiresAtMs = saved.expiresAtMs
    }

    /**
     * Drop every token and code this instance holds.
     *
     * A saved token can be dead, and Epic spends an exchange code the moment it
     * accepts it. The caller throws both away before it spends a fresh code.
     */
    fun forget() {
        accessToken = null
        refreshToken = null
        accountId = null
        grantedScope = null
        accessExpiresAtMs = 0L
        exchangeCode = null
        exchangeCodeExpiresAtMs = 0L
    }

    // A token that the party service accepts right now. Refreshes, or exchanges
    // a fresh code, only when it has to.
    fun validToken(epicAccessToken: String): String {
        accessToken?.let { current ->
            if (nowMs() < accessExpiresAtMs - EXPIRY_MARGIN_MS) return current
        }
        if (!refreshToken.isNullOrBlank()) {
            return refresh().accessToken
                ?: throw PartyException.fromMessage(
                    operation = "the party token",
                    status = null,
                    message = "Epic did not return a party token. Try the Party tab again."
                )
        }
        return exchange(epicAccessToken).accessToken
            ?: throw PartyException.fromMessage(
                operation = "the party token",
                status = null,
                message = "Epic did not return a party token. Try the Party tab again."
            )
    }

    // Step 1 and step 2 together. The code is reused if an earlier attempt
    // failed inside its five minutes, and dropped as soon as Epic accepts it.
    fun exchange(epicAccessToken: String): EasToken = apply {
        val code = workingExchangeCode(epicAccessToken)
        try {
            val response = transport.send(
                PartyRequest(
                    method = "POST",
                    url = easBaseUrl + EAS_TOKEN_PATH,
                    headers = mapOf(
                        "Authorization" to "Basic " + basic(clientId, clientSecret),
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "Accept" to "application/json"
                    ),
                    body = "grant_type=exchange_code" +
                        "&exchange_code=" + formValue(code) +
                        "&deployment_id=" + formValue(deploymentId) +
                        "&scope=" + formValue(scope)
                )
            )
            if (!response.isSuccess) throw failure("the token exchange", response)
            read(response.body, defaultExpiresInMs = TWO_HOURS_MS)
        } finally {
            // A failed or unanswered exchange can spend the one-time code on
            // Epic's side. Clear it so the next try asks for a fresh code.
            exchangeCode = null
            exchangeCodeExpiresAtMs = 0L
        }
    }

    // Uses the refresh token instead of spending a new exchange code.
    fun refresh(): EasToken {
        val token = refreshToken
            ?: throw PartyException.fromMessage(
                operation = "refreshing the party token",
                status = null,
                message = "There is no party refresh token. Try the Party tab again."
            )
        val response = transport.send(
            PartyRequest(
                method = "POST",
                url = easBaseUrl + EAS_TOKEN_PATH,
                headers = mapOf(
                    "Authorization" to "Basic " + basic(clientId, clientSecret),
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Accept" to "application/json"
                ),
                body = "grant_type=refresh_token" +
                    "&refresh_token=" + formValue(token) +
                    "&deployment_id=" + formValue(deploymentId) +
                    "&scope=" + formValue(scope)
            )
        )
        if (!response.isSuccess) throw failure("refreshing the party token", response)
        return read(response.body, defaultExpiresInMs = TWO_HOURS_MS)
    }

    private fun workingExchangeCode(epicAccessToken: String): String {
        exchangeCode?.let { code ->
            if (nowMs() < exchangeCodeExpiresAtMs) return code
        }
        if (epicAccessToken.isBlank()) {
            throw PartyException.fromMessage(
                operation = "the party token",
                status = null,
                message = "You are not signed in, so I cannot get a party token."
            )
        }
        val response = transport.send(
            PartyRequest(
                method = "GET",
                url = accountBaseUrl + EXCHANGE_PATH,
                headers = mapOf("Authorization" to "Bearer $epicAccessToken"),
                body = null
            )
        )
        if (!response.isSuccess) throw failure("reading the exchange code", response)
        val code = field(response.body, "code")?.takeIf { it.isNotBlank() }
            ?: throw PartyException.fromMessage(
                operation = "reading the exchange code",
                status = response.status,
                message = "Epic did not return an exchange code. Try the Party tab again."
            )
        val seconds = field(response.body, "expiresInSeconds")?.toLongOrNull() ?: DEFAULT_CODE_SECONDS
        exchangeCode = code
        exchangeCodeExpiresAtMs = nowMs() + seconds * 1000L
        return code
    }

    private fun read(body: String, defaultExpiresInMs: Long): EasToken {
        val token = field(body, "access_token")?.takeIf { it.isNotBlank() }
            ?: throw PartyException.fromMessage(
                operation = "the party token",
                status = null,
                message = "Epic did not return a party token. Try the Party tab again."
            )
        accessToken = token
        refreshToken = field(body, "refresh_token")?.takeIf { it.isNotBlank() } ?: refreshToken
        accountId = field(body, "account_id")?.takeIf { it.isNotBlank() } ?: accountId
        grantedScope = field(body, "scope") ?: grantedScope
        val seconds = field(body, "expires_in")?.toLongOrNull()
        accessExpiresAtMs = nowMs() + (seconds?.times(1000L) ?: defaultExpiresInMs)
        return this
    }

    private fun failure(operation: String, response: PartyResponse): PartyException {
        val speakable = when (response.status) {
            // The party service said no to the party token, not to the Epic sign-in.
            401, 403 -> PartyException.PARTY_LINK_REFUSED
            404 -> "Epic could not find the account for $operation."
            429 -> "Epic is busy with $operation. Wait a moment and try again."
            in 500..599 -> "Epic had a problem with $operation. Try again in a moment."
            else -> "Epic refused $operation. It sent code ${response.status}."
        }
        // Keeps Epic's own errorCode, so the log line carries it.
        return PartyException.fromResponse(
            operation = operation,
            response = response,
            speakable = speakable
        )
    }

    companion object {
        // Both addresses and the path come from [TokenRoutes], so the party can
        // never be pointed at the auth/v1 route by a later change.
        const val DEFAULT_ACCOUNT_BASE_URL = TokenRoutes.ACCOUNT_BASE_URL
        const val DEFAULT_EAS_BASE_URL = TokenRoutes.EAS_BASE_URL
        const val EXCHANGE_PATH = TokenRoutes.EXCHANGE_PATH
        const val EAS_TOKEN_PATH = TokenRoutes.PARTY_PATH
        // The three social scopes plus openid, the set a working client asks for.
        const val DEFAULT_SCOPE = "basic_profile friends_list presence openid"
        const val DEFAULT_CODE_SECONDS = 299L
        private const val TWO_HOURS_MS = 7_200_000L
        // Refresh a minute early, so a party call never races the expiry.
        private const val EXPIRY_MARGIN_MS = 60_000L

        private fun basic(clientId: String, clientSecret: String): String =
            Base64.getEncoder().encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8))

        // The live call sent the scope with literal spaces and Epic accepted it,
        // so the body keeps that shape. Only characters that break a form body
        // are escaped.
        fun formValue(value: String): String = value
            .replace("%", "%25")
            .replace("&", "%26")
            .replace("=", "%3D")
            .replace("+", "%2B")

        // A reply is a flat JSON object of strings and numbers. These two
        // helpers pull one field without dragging in a JSON library.
        fun field(body: String, name: String): String? =
            Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
                ?: Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*([0-9]+)").find(body)?.groupValues?.get(1)
    }
}
