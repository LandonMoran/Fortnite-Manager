package com.fortnitecloudsync.presence

import kotlinx.datetime.Clock

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.Base64

/**
 * The token the presence service accepts, and its expiry.
 *
 * Two steps, byte for byte as he proved them on his own account:
 *
 * ```
 * GET https://account-public-service-prod.ol.epicgames.com/account/api/oauth/exchange
 * Authorization: Bearer <eg1 session token>
 * -> {"expiresInSeconds":299,"code":"<32 hex>","creatingClientId":"..."}
 *
 * POST https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token
 * Authorization: basic <base64(c85f4c6238b04d3399bc0080e83b83fb:b774e207-6a46-4238-ae70-1dcd49b161d7)>
 * Content-Type: application/x-www-form-urlencoded
 *
 * grant_type=exchange_code&exchange_code=<code>
 *
 * -> {"access_token":"eg1~...","account_id":"...","expires_in":...}
 * ```
 *
 * The client is `egs-desktop-mac`. It is the only client kind that holds the root
 * permission `presence:_:{accountId} READ`. The game clients do not, so their
 * tokens are refused with 403.
 *
 * The exchange code lives 299 seconds and works once. It is minted right before
 * the token call, never stored. The token is reused until one minute before
 * `expires_in`, then the two steps run again from the session token.
 *
 * This token is for presence only. With it, friends and account reads also work,
 * but party, storefront and QueryProfile answer 403 missing_permission, so the app
 * keeps its own tokens for those.
 */
data class PresenceTokenState(
    val accessToken: String? = null,
    val accountId: String? = null,
    /** The scope Epic said it granted, kept for the log and the probe. */
    val grantedScope: String? = null,
    val expiresAtMs: Long = 0L
)

class PresenceAuth(
    private val transport: PartyTransport,
    private val clientId: String = EpicPresence.EGS_DESKTOP_MAC_CLIENT_ID,
    private val clientSecret: String = EpicPresence.EGS_DESKTOP_MAC_CLIENT_SECRET,
    private val accountBaseUrl: String = EpicPresence.ACCOUNT_BASE_URL,
    private val tokenBaseUrl: String = EpicPresence.TOKEN_BASE_URL,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {

    var state: PresenceTokenState = PresenceTokenState()
        private set

    /** Put back a saved state. A token past its expiry is renewed on the next call. */
    fun restore(saved: PresenceTokenState) {
        state = saved
    }

    /**
     * A token the presence service accepts right now. It is reused until one
     * minute before it expires, then minted again from [epicAccessToken].
     */
    fun token(epicAccessToken: String): String {
        val current = state.accessToken
        if (!current.isNullOrBlank() && nowMs() < state.expiresAtMs - EpicPresence.EXPIRY_MARGIN_MS) {
            return current
        }
        val code = exchangeCode(epicAccessToken)
        return requestToken(code)
    }

    /**
     * Throw away a presence token Epic refused and mint a fresh one right now.
     *
     * This is the repair path for a 401 from the presence service: the cached
     * token is cleared before the two proven steps run again. It is called once
     * per refused read, never in a loop.
     */
    fun repair(epicAccessToken: String): String {
        state = PresenceTokenState()
        return token(epicAccessToken)
    }

    /** Step one: trade the session token for a single-use exchange code. */
    fun exchangeCode(epicAccessToken: String): String {
        if (epicAccessToken.isBlank()) throw PresenceException.noSignIn("read presence")

        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = accountBaseUrl.trimEnd('/') + EpicPresence.EXCHANGE_PATH,
                    // Only the one header he sent. The shape has to stay identical.
                    headers = mapOf("Authorization" to "Bearer $epicAccessToken"),
                    body = null
                )
            )
        } catch (e: Exception) {
            throw PresenceException.connection("reading the exchange code")
        }

        if (!response.isSuccess) throw PresenceException.refusal(response.status, "reading the exchange code")

        return field(response.body, "code")?.takeIf { it.isNotBlank() }
            ?: throw PresenceException(
                response.status,
                "Epic did not return an exchange code. Please sign in again."
            )
    }

    /** Step two: trade the code for the presence token. */
    fun requestToken(exchangeCode: String): String {
        val response = try {
            transport.send(
                PartyRequest(
                    method = "POST",
                    url = tokenBaseUrl.trimEnd('/') + EpicPresence.TOKEN_PATH,
                    headers = mapOf(
                        "Authorization" to basic(clientId, clientSecret),
                        "Content-Type" to "application/x-www-form-urlencoded"
                    ),
                    body = body(exchangeCode)
                )
            )
        } catch (e: Exception) {
            throw PresenceException.connection("getting the presence token")
        }

        if (!response.isSuccess) throw PresenceException.refusal(response.status, "getting the presence token")

        val token = field(response.body, "access_token")?.takeIf { it.isNotBlank() }
            ?: throw PresenceException(
                response.status,
                "Epic did not return a presence token. Please sign in again."
            )

        // Epic's usual 7,200 s life is the fallback when the reply leaves
        // expires_in out, or carries a zero/invalid value.
        val seconds = field(response.body, "expires_in")?.toLongOrNull()
            ?.takeIf { it > 0L }
            ?: EpicPresence.DEFAULT_TOKEN_SECONDS
        state = PresenceTokenState(
            accessToken = token,
            accountId = field(response.body, "account_id"),
            grantedScope = field(response.body, "scope"),
            expiresAtMs = nowMs() + seconds * 1000L
        )
        return token
    }

    /**
     * The exact form body: two fields, in the proven order. No `token_type` field;
     * Epic does not need one for this grant.
     */
    fun body(exchangeCode: String): String =
        "grant_type=exchange_code&exchange_code=" + Form.encode(exchangeCode)

    companion object {

        /**
         * `basic` in the proven call, with the base64 credential after it. The
         * scheme is case-insensitive, and this keeps the bytes he sent.
         */
        fun basic(clientId: String, clientSecret: String): String =
            "basic " + Base64.getEncoder().encodeToString(
                "$clientId:$clientSecret".toByteArray(Charsets.UTF_8)
            )

        /** Pull one flat field out of a JSON reply without a JSON library. */
        fun field(body: String, name: String): String? {
            val text = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]*)\"")
                .find(body)?.groupValues?.get(1)
            if (text != null) return text
            return Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*(-?[0-9]+)")
                .find(body)?.groupValues?.get(1)
        }
    }
}
