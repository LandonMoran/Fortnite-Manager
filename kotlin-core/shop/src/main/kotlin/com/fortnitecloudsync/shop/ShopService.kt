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
    /** The total paid, or null when the history did not carry one. */
    val totalMtxPaid: Int?,
    val freeRefundEligible: Boolean,
    val offerId: String
) {
    /** What it was, said in plain words from the item type. */
    val name: String get() = LockerName.tidy(itemType)

    /**
     * `1,200 V-Bucks`, or [NO_TOTAL] when the history did not carry the total.
     * A total that was not read is never said as 0 V-Bucks.
     */
    val spokenTotal: String get() = totalMtxPaid?.let { ShopName.vbucks(it) } ?: NO_TOTAL

    /** The day only: `2026-12-01`. */
    val spokenDate: String get() = purchaseDate.take(10)

    /** The question a refund asks, with the total only when it was read. */
    val refundQuestion: String
        get() = totalMtxPaid?.let { "Refund $name for ${ShopName.vbucks(it)}?" }
            ?: "Refund $name? $NO_TOTAL."

    /** `Refunded X for 1,200 V-Bucks.`, or `Refunded X.` when the total is not known. */
    val refundedSentence: String
        get() = totalMtxPaid?.let { "Refunded $name for ${ShopName.vbucks(it)}." }
            ?: "Refunded $name."

    companion object {
        /** Said in place of a total the history did not carry. Never 0 V-Bucks. */
        const val NO_TOTAL = "The total paid was not read"
    }
}

// common_core, read in one QueryProfile call: the balance, the purchases and
// the refund counts.
//
// The balance is the sum of the ordinary profile items whose templateId is
// exactly `Currency:MtxPurchased`. Each of those items sits under its own GUID
// key and carries its own `quantity`, so every one of them is counted.
// `Currency:MtxGiveaway` is a different thing and is not counted.
data class PurchaseHistory(
    /** The refunds the profile counted, or null when the history did not say. */
    val refundsUsed: Int?,
    val purchases: List<ShopPurchase>,
    /** The V-Bucks balance, or null when the profile carried no MtxPurchased item. */
    val balance: Int?,
    /** Return Tickets, when the profile names them. */
    val returnTickets: Int?
) {
    /** The same history without one refunded purchase. */
    fun removed(purchaseId: String): PurchaseHistory =
        copy(purchases = purchases.filterNot { it.purchaseId == purchaseId })

    /** The newest few purchases, for the Purchases screen. */
    fun latest(count: Int): List<ShopPurchase> = purchases
        .sortedByDescending { it.purchaseDate }
        .take(count)

    companion object {
        const val LATEST = 5
        const val STAT = "mtx_purchase_history"
        const val CURRENCY_ITEM = "Currency:MtxPurchased"
        val EMPTY = PurchaseHistory(null, emptyList(), null, null)

        /**
         * Read the common_core profile. The history sits in
         * `profileChanges[0].profile.stats.mtx_purchase_history`. Some profiles
         * keep that stat as a string, so both shapes are read.
         */
        fun parse(text: String): PurchaseHistory = parseOrNull(text) ?: EMPTY

        /**
         * Read the profile, or null when the body is not a common_core profile.
         * A caller that must not claim a read it did not make uses this one.
         */
        fun parseOrNull(text: String): PurchaseHistory? {
            val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull()
                ?: return null
            // A present profileChanges that is not a list, or holds a malformed
            // entry, is a failed read, not an empty purchase history.
            val rawChanges = if (root.containsKey("profileChanges")) {
                Json.listOrNull(root["profileChanges"]) ?: return null
            } else {
                emptyList()
            }
            val profiles = ArrayList<Map<String, Any?>>(rawChanges.size)
            for (rawChange in rawChanges) {
                val change = Json.mapOrNull(rawChange) ?: return null
                val profile = Json.mapOrNull(change["profile"]) ?: return null
                profiles.add(profile)
            }
            val profile = profiles.firstOrNull() ?: return null
            // A present stats that is not an object makes the profile unreadable.
            val stats = if (profile.containsKey("stats")) {
                Json.mapOrNull(profile["stats"]) ?: return null
            } else {
                null
            }

            val raw = stats?.get(STAT)
            val present = stats != null && stats.containsKey(STAT)
            val history = when (raw) {
                is String -> runCatching { Json.mapOrNull(Json.parse(raw)) }.getOrNull()
                else -> Json.mapOrNull(raw)
            }
            // A present history value that is not a map is a malformed history,
            // not a history with no purchases.
            if (present && history == null) return null

            // A present purchases field that is not a list is a malformed
            // history, not an empty one. Return null so the caller says the
            // history could not be read instead of "No purchases yet."
            val purchases = if (history != null && history.containsKey("purchases")) {
                Json.listOrNull(history["purchases"]) ?: return null
            } else {
                emptyList()
            }
            // A malformed entry inside a valid purchases list is a failed read,
            // not a shorter history that the screen can call "No purchases yet."
            val parsedPurchases = ArrayList<ShopPurchase>(purchases.size)
            for (entry in purchases) {
                parsedPurchases.add(purchase(entry) ?: return null)
            }
            return PurchaseHistory(
                // A history that does not count the refunds says nothing, so the
                // count stays null and the screen says it was not read.
                refundsUsed = ShopNumbers.int(history?.get("refundsUsed")),
                purchases = parsedPurchases,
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
                val item = Json.mapOrNull(raw) ?: return null
                if (Json.text(item["templateId"]) != CURRENCY_ITEM) continue
                // A currency item without a readable quantity makes the balance
                // unreadable, never zero.
                val quantity = ShopNumbers.int(item["quantity"]) ?: return null
                found = true
                total += quantity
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
                totalMtxPaid = ShopNumbers.int(entry["totalMtxPaid"]),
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

    /**
     * The whole catalog, about 1.7 MB. This one read asks for a gzip reply, and
     * no other call does, so no other request's bytes change.
     */
    fun catalog(): ShopCatalog {
        val response = api.request(
            "GET", api.catalogUrl(), null, "reading the item shop", gzip = true
        )
        // A 200 whose body is not the catalogue is not a shop with no offers. It
        // is said as a failed read, so the screen never says "no offers today"
        // about an answer the app could not read.
        return ShopCatalog.parseOrNull(response.body)
            ?: throw ShopException.fromMessage(
                null,
                "The shop's answer could not be read, so no offers are shown. Refresh the shop."
            )
    }

    /** The purchase history and the refunds used, from common_core. */
    fun history(): PurchaseHistory {
        val response = api.request(
            "POST", api.mcpUrl(ShopApi.QUERY_PROFILE), "{}", "reading your purchases"
        )
        // A 200 whose body is not a profile is a failed read, not an empty history.
        return PurchaseHistory.parseOrNull(response.body)
            ?: throw ShopException.fromMessage(
                null,
                "Your purchase history could not be read. Refresh the shop."
            )
    }

    /** Buy one offer, for the price the shop named. */
    fun purchase(buy: ConfirmedBuy): ShopPurchaseResult {
        val offer = buy.offer
        val price = offer.vbucks
            ?: throw ShopNothingSent("That item has no V-Bucks price, so I cannot buy it.")
        try {
            write(
                url = api.mcpUrl(ShopApi.PURCHASE),
                body = purchaseBody(offer.offerId, price),
                operation = "buying that item",
                itemName = offer.name,
                refund = false
            )
        } catch (e: ShopOutcomeUnknown) {
            // The buy may have arrived. Read his purchases now, so the sentence
            // says what the account holds and not only that it is not known.
            throw e.withHistory(readHistoryQuietly())
        }
        return ShopPurchaseResult(name = offer.name, price = price)
    }

    /** The purchases as they stand now, or null when that read fails too. */
    private fun readHistoryQuietly(): PurchaseHistory? {
        val response = runCatching {
            api.request(
                "POST", api.mcpUrl(ShopApi.QUERY_PROFILE), "{}", "reading your purchases"
            )
        }.getOrNull() ?: return null
        return PurchaseHistory.parseOrNull(response.body)
    }

    /** Refund one purchase, with the body Epic documents for it. */
    fun refund(purchase: ShopPurchase) {
        try {
            write(
                url = api.mcpUrl(ShopApi.REFUND),
                body = refundBody(purchase.purchaseId),
                operation = "refunding that purchase",
                itemName = purchase.name,
                refund = true
            )
        } catch (e: ShopOutcomeUnknown) {
            // The refund may have arrived. Read the purchases now, so the
            // sentence never claims a read that was not tried.
            throw e.withHistory(readHistoryQuietly())
        }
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
        } catch (e: ShopNothingSent) {
            // The call never left the app: no token, no price. The outcome is
            // known, so it is never said as "I do not know if it went through".
            throw e
        } catch (e: ShopException) {
            // The call left and no answer came: the request may still have
            // arrived. Unknown.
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
        if (text.isEmpty()) return false
        val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull() ?: return false
        val changes = Json.listOrNull(root["profileChanges"])
        if (changes != null && changes.any { change ->
                Json.mapOrNull(change)?.isNotEmpty() == true
            }
        ) return true
        val loot = Json.mapOrNull(root["lootResult"]) ?: return false
        return listOf("itemType", "itemGuid", "templateId").any { key ->
            !Json.text(loot[key]).isNullOrBlank()
        }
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
