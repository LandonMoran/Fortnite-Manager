package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.locker.LockerName

// One purchase in the history:
// {purchaseId, purchaseDate, undoTimeout, freeRefundEligible, lootResult, totalMtxPaid, mtxDetails, offerId}.
data class ShopPurchase(
    val purchaseId: String,
    val purchaseDate: String,
    val itemType: String,
    val totalMtxPaid: Int,
    val freeRefundEligible: Boolean,
    val offerId: String
) {
    /** What it was, said in plain words from the item type. */
    val name: String get() = LockerName.tidy(itemType)

    /** `1,200 V-Bucks`. */
    val spokenTotal: String get() = ShopName.vbucks(totalMtxPaid)

    /** The day only: `2026-12-01`. */
    val spokenDate: String get() = purchaseDate.take(10)
}

// common_core, read in one QueryProfile call: the balance, the purchases and
// the refund counts.
//
// The balance is the sum of the ordinary profile items whose templateId is
// exactly `Currency:MtxPurchased`. Each of those items sits under its own GUID
// key and carries its own `quantity`, so every one of them is counted.
// `Currency:MtxGiveaway` is a different thing and is not counted.
data class PurchaseHistory(
    val refundsUsed: Int,
    val purchases: List<ShopPurchase>,
    /** The V-Bucks balance, or null when the profile carried no MtxPurchased item. */
    val balance: Int?,
    /** Return Tickets, when the profile names them. */
    val returnTickets: Int?
) {
    /** The newest few purchases, for the Purchases screen. */
    fun latest(count: Int): List<ShopPurchase> = purchases
        .sortedByDescending { it.purchaseDate }
        .take(count)

    companion object {
        const val LATEST = 5
        const val STAT = "mtx_purchase_history"
        const val CURRENCY_ITEM = "Currency:MtxPurchased"
        val EMPTY = PurchaseHistory(0, emptyList(), null, null)

        /**
         * Read the common_core profile. The history sits in
         * `profileChanges[0].profile.stats.mtx_purchase_history`. Some profiles
         * keep that stat as a string, so both shapes are read.
         */
        fun parse(text: String): PurchaseHistory {
            val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull()
                ?: return EMPTY
            val profile = Json.listOrNull(root["profileChanges"]).orEmpty()
                .mapNotNull { Json.mapOrNull(it) }
                .mapNotNull { change -> Json.mapOrNull(change["profile"]) }
                .firstOrNull()
                ?: return EMPTY
            val stats = Json.mapOrNull(profile["stats"])

            val raw = stats?.get(STAT)
            val history = when (raw) {
                is String -> runCatching { Json.mapOrNull(Json.parse(raw)) }.getOrNull()
                else -> Json.mapOrNull(raw)
            }

            return PurchaseHistory(
                refundsUsed = ShopNumbers.int(history?.get("refundsUsed")) ?: 0,
                purchases = Json.listOrNull(history?.get("purchases")).orEmpty().mapNotNull { entry ->
                    purchase(entry)
                },
                balance = balance(profile),
                returnTickets = ShopNumbers.int(history?.get("refundCredits"))
            )
        }

        /**
         * Sum every `Currency:MtxPurchased` item. Null means the profile carried
         * none, so the screen says it could not read the balance and names no
         * number.
         */
        fun balance(profile: Map<String, Any?>): Int? {
            val items = Json.mapOrNull(profile["items"]) ?: return null
            var found = false
            var total = 0
            for ((_, raw) in items) {
                val item = Json.mapOrNull(raw) ?: continue
                if (Json.text(item["templateId"]) != CURRENCY_ITEM) continue
                found = true
                total += ShopNumbers.int(item["quantity"]) ?: 0
            }
            return if (found) total else null
        }

        private fun purchase(raw: Any?): ShopPurchase? {
            val entry = Json.mapOrNull(raw) ?: return null
            val purchaseId = Json.text(entry["purchaseId"]).orEmpty()
            if (purchaseId.isBlank()) return null
            val loot = Json.mapOrNull(entry["lootResult"])
            return ShopPurchase(
                purchaseId = purchaseId,
                purchaseDate = Json.text(entry["purchaseDate"]).orEmpty(),
                itemType = loot?.let { Json.text(it["itemType"]) }.orEmpty(),
                totalMtxPaid = ShopNumbers.int(entry["totalMtxPaid"]) ?: 0,
                freeRefundEligible = entry["freeRefundEligible"] == true,
                offerId = Json.text(entry["offerId"]).orEmpty()
            )
        }
    }
}

/**
 * The item shop calls.
 *
 * A buy needs a [ConfirmedBuy], which only [BuyGuard] makes after the second
 * press. A refund needs a purchase he picked, and the screen asks once before
 * the call goes.
 */
class ShopService(private val api: ShopApi) {

    /** The whole catalog, about 1.7 MB. */
    fun catalog(): ShopCatalog {
        val response = api.request("GET", api.catalogUrl(), null, "reading the item shop")
        return ShopCatalog.parse(response.body)
    }

    /** The purchase history and the refunds used, from common_core. */
    fun history(): PurchaseHistory {
        val response = api.request(
            "POST", api.mcpUrl(ShopApi.QUERY_PROFILE), "{}", "reading your purchases"
        )
        return PurchaseHistory.parse(response.body)
    }

    /** Buy one offer, for the price the shop named. */
    fun purchase(buy: ConfirmedBuy): ShopPurchaseResult {
        val offer = buy.offer
        val price = offer.vbucks
            ?: throw ShopException.fromMessage(null, "That item has no V-Bucks price, so I cannot buy it.")
        write(
            url = api.mcpUrl(ShopApi.PURCHASE),
            body = purchaseBody(offer.offerId, price),
            operation = "buying that item",
            itemName = offer.name,
            refund = false
        )
        return ShopPurchaseResult(name = offer.name, price = price)
    }

    /** Refund one purchase, with the body Epic documents for it. */
    fun refund(purchase: ShopPurchase) {
        write(
            url = api.mcpUrl(ShopApi.REFUND),
            body = refundBody(purchase.purchaseId),
            operation = "refunding that purchase",
            itemName = purchase.name,
            refund = true
        )
    }

    /**
     * One write whose answer decides what may be said.
     *
     * Only a 2xx body that carries proof of the change may be called a success.
     * A 4xx other than 409 is Epic saying no, so that is a failure. Everything
     * else is [ShopOutcomeUnknown]: no answer, a 409, a 429, a 5xx or a 2xx with
     * an empty body. A wrong "failed" and a wrong "it worked" both cost him, so
     * neither is said without proof.
     */
    private fun write(
        url: String,
        body: String,
        operation: String,
        itemName: String,
        refund: Boolean
    ): PartyResponse {
        val response = try {
            api.raw("POST", url, body, operation)
        } catch (e: ShopException) {
            // No answer at all: the request may still have arrived. Unknown.
            if (e.status == null) throw ShopOutcomeUnknown(itemName, refund)
            throw e
        }
        if (response.isSuccess) {
            if (proves(response.body)) return response
            throw ShopOutcomeUnknown(itemName, refund)
        }
        val status = response.status
        if (status == 409 || status == 429 || status in 500..599) {
            throw ShopOutcomeUnknown(itemName, refund)
        }
        throw ShopException.fromResponse(operation, status, response.body)
    }

    /** True when the body carries the change itself, not just a 200 with no proof. */
    private fun proves(body: String): Boolean {
        val text = body.trim()
        if (text.isEmpty() || text == "{}") return false
        return text.contains("profileChanges") || text.contains("lootResult")
    }

    companion object {

        /** The documented buy body. expectedTotalPrice is the price the screen said. */
        fun purchaseBody(offerId: String, price: Int): String = Json.write(
            linkedMapOf<String, Any?>(
                "offerId" to offerId,
                "purchaseQuantity" to 1,
                "currency" to "MtxCurrency",
                "currencySubType" to "",
                "expectedTotalPrice" to price,
                "gameContext" to "GameContext: Frontend.CatabaScreen"
            )
        )

        /** The documented refund body. */
        fun refundBody(purchaseId: String): String = Json.write(
            linkedMapOf<String, Any?>(
                "purchaseId" to purchaseId,
                "quickReturn" to true,
                "gameContext" to "Frontend.AthenaLobby"
            )
        )
    }
}

// What a finished buy says. The new item is never equipped here: equipping it
// would void the refund, so the Locker tab is the only place that equips.
data class ShopPurchaseResult(val name: String, val price: Int) {
    val sentence: String
        get() = "Bought $name for ${ShopName.vbucks(price)}. It stays unequipped until you choose it in Locker."
}
