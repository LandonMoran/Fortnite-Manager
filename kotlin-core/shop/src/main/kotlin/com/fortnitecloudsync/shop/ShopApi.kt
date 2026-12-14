package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.UUID

/**
 * The item shop routes, with the Epic access token on every call.
 *
 * The address is the live one (2026-12-12, his own account):
 *
 *   GET  /fortnite/api/storefront/v2/catalog
 *   POST /fortnite/api/game/v2/profile/{accountId}/client/QueryProfile
 *          ?profileId=common_core&rvn=-1          (the purchase history)
 *   POST /fortnite/api/game/v2/profile/{accountId}/client/PurchaseCatalogEntry
 *          ?profileId=common_core&rvn=-1
 *   POST /fortnite/api/game/v2/profile/{accountId}/client/RefundMtxPurchase
 *          ?profileId=common_core&rvn=-1
 *
 * The two writes spend his money. They are only sent from a confirmed buy or a
 * confirmed refund, and the guard in [BuyGuard] makes the buy proof.
 */
class ShopApi(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val accountId: String,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE
) {

    fun catalogUrl(): String = baseUrl.trimEnd('/') + CATALOG_PATH

    /** One client route on the common_core profile. */
    fun mcpUrl(operation: String): String = baseUrl.trimEnd('/') +
        "/fortnite/api/game/v2/profile/" + accountId + "/client/" + operation +
        "?profileId=" + PROFILE_ID + "&rvn=-1"

    /**
     * Send the call and answer with whatever came back. The caller reads the
     * status. [gzip] is true only for the big read (the catalog), so no other
     * call's request bytes change.
     */
    fun raw(
        method: String,
        url: String,
        body: String?,
        operation: String,
        gzip: Boolean = false
    ): PartyResponse {
        val token = accessToken()
        if (token.isNullOrBlank()) {
            // Nothing goes out here, so the outcome is known: nothing changed. It
            // is not an unknown outcome, and must not be said as one.
            throw ShopNothingSent("You are not signed in, so I cannot do $operation.")
        }
        val request = PartyRequest(
            method = method,
            url = url,
            headers = buildMap {
                put("Authorization", "Bearer $token")
                put("Accept", "application/json")
                put("X-Epic-Correlation-ID", newCorrelationId())
                put("User-Agent", userAgent)
                if (body != null) put("Content-Type", "application/json")
            },
            body = body,
            gzip = gzip
        )
        return try {
            transport.send(request)
        } catch (e: Exception) {
            throw ShopException.fromMessage(
                null,
                "I could not reach the item shop for $operation. Check your connection."
            )
        }
    }

    /** Send the call and treat any status outside 2xx as a failure. */
    fun request(
        method: String,
        url: String,
        body: String?,
        operation: String,
        gzip: Boolean = false
    ): PartyResponse {
        val response = raw(method, url, body, operation, gzip)
        if (!response.isSuccess) throw ShopException.fromResponse(operation, response.status, response.body)
        return response
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"
        const val CATALOG_PATH = "/fortnite/api/storefront/v2/catalog"
        const val PROFILE_ID = "common_core"
        const val QUERY_PROFILE = "QueryProfile"
        const val PURCHASE = "PurchaseCatalogEntry"
        const val REFUND = "RefundMtxPurchase"
    }
}
