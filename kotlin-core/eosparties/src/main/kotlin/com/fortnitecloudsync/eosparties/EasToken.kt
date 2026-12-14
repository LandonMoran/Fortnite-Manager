package com.fortnitecloudsync.eosparties

import java.util.Base64

// The party service accepts one kind of token: the EOS token that
// `https://api.epicgames.dev/auth/v1/oauth/token` issues for the Fortnite
// deployment. The raw `eg1` Epic token is refused by the party service.
//
// One step, proved live on his own account:
//
//   POST {easBaseUrl}/auth/v1/oauth/token
//        Authorization: Basic <base64(launcher client id:secret)>
//        Content-Type: application/x-www-form-urlencoded
//
//        grant_type=external_auth
//        &external_auth_type=epicgames_access_token
//        &external_auth_token=<eg1>
//        &deployment_id=<deploymentId>
//        &nonce=_
//
//        -> {"access_token":...,"expires_in":3599,...}
//
// The token lives 3,599 seconds, not two hours. It is kept until one minute
// before that, then minted again from the same `eg1` token. Epic sends no
// refresh token here, so there is nothing to refresh and no exchange code to
// spend.
//
// The route `/epic/oauth/v2/token` was used before. Epic gave tokens there that
// the locker and the party service refused with `Jwks doesn't have key to match
// kid`, so it is not used any more.
//
// [state] and [restore] let the app keep the token in its own private storage.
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
    private val nowMs: () -> Long = { System.currentTimeMillis() }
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

    /** The token and the moment it expires, for the app's private storage. */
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
     * Drop every token this instance holds.
     *
     * A saved token can be dead. The caller throws it away before it mints one
     * fresh, so a refused token is never sent a second time.
     */
    fun forget() {
        accessToken = null
        refreshToken = null
        accountId = null
        grantedScope = null
        accessExpiresAtMs = 0L
    }

    // A token that the party service accepts right now.
    fun validToken(epicAccessToken: String): String {
        accessToken?.let { current ->
            if (nowMs() < accessExpiresAtMs - EXPIRY_MARGIN_MS) return current
        }
        return exchange(epicAccessToken).accessToken
            ?: throw PartyException.fromMessage(
                operation = "the party token",
                status = null,
                message = "Epic did not return a party token. Try again in a moment."
            )
    }

    // The one token call. The body is the proved external_auth body: the eg1
    // token is traded for an EOS token for this deployment.
    fun exchange(epicAccessToken: String): EasToken = apply {
        if (epicAccessToken.isBlank()) {
            throw PartyException.fromMessage(
                operation = "the party token",
                status = null,
                message = "You are not signed in, so I cannot get a party token."
            )
        }
        val response = transport.send(
            PartyRequest(
                method = "POST",
                url = easBaseUrl + EAS_TOKEN_PATH,
                headers = mapOf(
                    "Authorization" to "Basic " + basic(clientId, clientSecret),
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Accept" to "application/json"
                ),
                body = body(epicAccessToken)
            )
        )
        if (!response.isSuccess) throw failure("the party token", response)
        read(response.body)
    }

    /** The proved external_auth body, field for field. */
    fun body(epicAccessToken: String): String =
        "grant_type=external_auth" +
            "&external_auth_type=epicgames_access_token" +
            "&external_auth_token=" + formValue(epicAccessToken) +
            "&deployment_id=" + deploymentId +
            "&nonce=_"

    private fun read(body: String): EasToken {
        val token = field(body, "access_token")
            ?: throw PartyException.fromMessage(
                operation = "the party token",
                status = null,
                message = "Epic did not return a party token. Try again in a moment."
            )
        accessToken = token
        refreshToken = null
        accountId = field(body, "account_id") ?: accountId
        grantedScope = field(body, "scope") ?: grantedScope
        val seconds = field(body, "expires_in")?.toLongOrNull()
        accessExpiresAtMs = nowMs() + (seconds?.times(1000L) ?: EOS_TOKEN_MS)
        return this
    }

    private fun failure(operation: String, response: PartyResponse): PartyException {
        val speakable = when (response.status) {
            // The party service said no to the party token, not to the Epic sign-in.
            401, 403 -> PartyException.PARTY_LINK_REFUSED
            404 -> "Epic could not find the account for $operation."
            429 -> "Epic is busy with $operation. Wait a moment and try again."
            in 500..599 -> "Epic had a problem with $operation. Try again in a moment."
            else -> "Epic refused $operation. Wait a moment, then try again."
        }
        // Keeps Epic's own errorCode, so the log line carries it.
        return PartyException.fromResponse(
            operation = operation,
            response = response,
            speakable = speakable
        )
    }

    companion object {
        const val DEFAULT_ACCOUNT_BASE_URL = "https://account-public-service-prod03.ol.epicgames.com"
        const val DEFAULT_EAS_BASE_URL = "https://api.epicgames.dev"

        /** The one token route the party service accepts. */
        const val EAS_TOKEN_PATH = "/auth/v1/oauth/token"

        // Kept for the sign-in exchange route that other callers still use.
        const val EXCHANGE_PATH = "/account/api/oauth/exchange"

        /** The scope the token names. The external_auth grant takes it from the client. */
        const val DEFAULT_SCOPE = "basic_profile friends_list presence openid"

        /** The proved life of an EOS token: 3,599 seconds. */
        const val EOS_TOKEN_SECONDS = 3_599L
        private const val EOS_TOKEN_MS = EOS_TOKEN_SECONDS * 1000L

        // Refresh a minute early, so a party call never races the expiry.
        private const val EXPIRY_MARGIN_MS = 60_000L

        private fun basic(clientId: String, clientSecret: String): String =
            Base64.getEncoder().encodeToString("$clientId:$clientSecret".toByteArray(Charsets.UTF_8))

        // One form value. Only the characters that break a form body are escaped,
        // so the eg1 token goes out as the live call sent it.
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
