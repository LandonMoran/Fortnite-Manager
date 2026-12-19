package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.Json
import java.util.Locale

// One price line on an offer. The shop sends a list per offer; only the
// MtxCurrency line is V-Bucks.
//
// Both amounts are nullable on purpose. A price the shop did not send is not
// 0 V-Bucks: a 0 here would be read out and would also be sent as the expected
// total of a buy. Null means the price is not known, and nothing can be bought.
data class ShopPrice(
    val currencyType: String,
    val regularPrice: Int?,
    val finalPrice: Int?
)

// One entry of the item shop, as GET /storefront/v2/catalog sends it:
// offerId, devName, offerType, prices, giftInfo, requirements, dailyLimit,
// categories and the items it grants.
data class ShopOffer(
    val offerId: String,
    val devName: String,
    val offerType: String,
    val prices: List<ShopPrice>,
    /** The template ids this offer grants, in lower case, so an owned check is one lookup. */
    val itemIds: List<String>,
    val categories: List<String>
) {
    /**
     * The V-Bucks price, read from finalPrice. Null when the shop sends no
     * MtxCurrency line, when that line has no finalPrice, or when the amount is
     * 0 or less: then the screen says the price is not known and does not offer
     * the Buy button.
     */
    val vbucks: Int? get() = prices
        .firstOrNull { it.currencyType.equals(CURRENCY, ignoreCase = true) }
        ?.finalPrice
        ?.takeIf { it > 0 }

    /** The item name, from devName. */
    val name: String get() = ShopName.fromDevName(devName, offerId)

    /**
     * `1,200 V-Bucks`, or [NO_PRICE] when the shop sent no price. The sentence
     * carries no full stop; the caller adds one where it stands alone.
     */
    val spokenPrice: String get() = vbucks?.let { ShopName.vbucks(it) } ?: NO_PRICE

    /** True when he already owns one of the items this offer grants. */
    fun owned(ownedIds: Set<String>): Boolean = itemIds.any { ownedIds.contains(it) }

    companion object {
        const val CURRENCY = "MtxCurrency"

        /** Said in place of a price the shop did not send. Never 0 V-Bucks. */
        const val NO_PRICE = "The price is not known"
    }
}

// One named part of the catalog: the daily shop, or a featured shop.
data class ShopStorefront(val name: String, val offers: List<ShopOffer>)

/**
 * The whole catalog, which is about 1.7 MB and holds every storefront.
 *
 * The daily part is `BRDailyStorefront` and `BRWeeklyStorefront`: the live
 * shop moved its main offers into `BRWeeklyStorefront`. The featured part is
 * `BRSFeatured` and `BRSpecialFeatured`. Nothing else is shown.
 */
class ShopCatalog(val storefronts: List<ShopStorefront>) {

    // The daily part is folded by offer id, as the featured part is. The screen
    // keys its rows by offer id, so a daily id the shop repeats made two rows with
    // one key, and Compose throws on a repeated key: that closed the app.
    val daily: List<ShopOffer>
        get() = storefronts
            .filter {
                it.name.equals(DAILY_STOREFRONT, ignoreCase = true) ||
                    it.name.equals(WEEKLY_STOREFRONT, ignoreCase = true)
            }
            .flatMap { it.offers }
            .distinctBy { it.offerId }

    val featured: List<ShopOffer>
        get() = storefronts
            .filter {
                it.name.equals(FEATURED_STOREFRONT, ignoreCase = true) ||
                    it.name.equals(SPECIAL_FEATURED_STOREFRONT, ignoreCase = true)
            }
            .flatMap { it.offers }
            .distinctBy { it.offerId }

    /** Every item id the named offer granted, for taking them out of owned ids. */
    fun grantedIds(offerId: String): List<String> {
        if (offerId.isBlank()) return emptyList()
        return (daily + featured)
            .firstOrNull { it.offerId.equals(offerId, ignoreCase = true) }
            ?.itemIds
            .orEmpty()
    }

    companion object {
        const val DAILY_STOREFRONT = "BRDailyStorefront"
        const val WEEKLY_STOREFRONT = "BRWeeklyStorefront"
        const val FEATURED_STOREFRONT = "BRSFeatured"
        const val SPECIAL_FEATURED_STOREFRONT = "BRSpecialFeatured"

        val EMPTY = ShopCatalog(emptyList())

        /** Read the catalog body. A body with no storefronts is an empty catalog. */
        fun parse(text: String): ShopCatalog = parseOrNull(text) ?: EMPTY

        /**
         * Read the catalog body, or null when the body is not a catalog answer.
         *
         * A 200 whose body is not the catalog (a sign-in page, an empty object, a
         * cut reply) is not today's shop with no offers. A caller that shows the
         * shop uses this one and says the answer could not be read.
         */
        fun parseOrNull(text: String): ShopCatalog? {
            val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull()
                ?: return null
            val raw = Json.listOrNull(root["storefronts"]) ?: return null
            val fronts = ArrayList<ShopStorefront>()
            for (entry in raw) {
                val front = Json.mapOrNull(entry) ?: return null
                val name = Json.text(front["name"]).orEmpty()
                // A present catalogEntries that is not a list, or an invalid
                // entry in it, is a malformed catalog, never an empty shop.
                val rawOffers = if (front.containsKey("catalogEntries")) {
                    Json.listOrNull(front["catalogEntries"]) ?: return null
                } else {
                    emptyList()
                }
                val offers = rawOffers.map { offerEntry ->
                    offer(offerEntry) ?: return null
                }
                if (offers.isNotEmpty()) fronts.add(ShopStorefront(name, offers))
            }
            return ShopCatalog(fronts)
        }

        private fun offer(raw: Any?): ShopOffer? {
            val entry = Json.mapOrNull(raw) ?: return null
            val offerId = Json.text(entry["offerId"]).orEmpty()
            if (offerId.isBlank()) return null
            return ShopOffer(
                offerId = offerId,
                devName = Json.text(entry["devName"]).orEmpty(),
                offerType = Json.text(entry["offerType"]).orEmpty(),
                prices = prices(entry) ?: return null,
                itemIds = (grants(entry) ?: return null).map { it.lowercase(Locale.US) }.distinct(),
                categories = categories(entry) ?: return null
            )
        }

        /** A present category list must be a list of strings. */
        private fun categories(entry: Map<String, Any?>): List<String>? {
            if (!entry.containsKey("categories")) return emptyList()
            val raw = Json.listOrNull(entry["categories"]) ?: return null
            val out = ArrayList<String>(raw.size)
            for (value in raw) {
                out.add(Json.text(value) ?: return null)
            }
            return out
        }

        /** A present price list must be a list with no malformed entry. */
        private fun prices(entry: Map<String, Any?>): List<ShopPrice>? {
            if (!entry.containsKey("prices")) return emptyList()
            val raw = Json.listOrNull(entry["prices"]) ?: return null
            val out = ArrayList<ShopPrice>(raw.size)
            for (line in raw) {
                val price = Json.mapOrNull(line) ?: return null
                out.add(
                    ShopPrice(
                        currencyType = Json.text(price["currencyType"]).orEmpty(),
                        regularPrice = ShopNumbers.int(price["regularPrice"]),
                        finalPrice = ShopNumbers.int(price["finalPrice"])
                    )
                )
            }
            return out
        }

        /**
         * The items an offer grants. Some old entries keep them under an object
         * metaInfo. The live catalog sends metaInfo as a list of {key, value}
         * objects (or null) with the grants in top-level itemGrants. A present
         * grant list with a malformed entry, or a metaInfo of another type,
         * fails the offer.
         */
        private fun grants(entry: Map<String, Any?>): List<String>? {
            val direct = if (entry.containsKey("itemGrants")) {
                Json.listOrNull(entry["itemGrants"]) ?: return null
            } else {
                emptyList()
            }
            val rawMeta = entry["metaInfo"]
            val meta = when {
                rawMeta == null -> emptyList()
                Json.mapOrNull(rawMeta) != null -> {
                    val metaMap = Json.mapOrNull(rawMeta)!!
                    if (metaMap.containsKey("itemGrants")) {
                        Json.listOrNull(metaMap["itemGrants"]) ?: return null
                    } else {
                        emptyList()
                    }
                }
                else -> {
                    val metaList = Json.listOrNull(rawMeta) ?: return null
                    for (value in metaList) {
                        Json.mapOrNull(value) ?: return null
                    }
                    emptyList()
                }
            }
            val out = ArrayList<String>(direct.size + meta.size)
            for (grant in direct + meta) {
                val map = Json.mapOrNull(grant) ?: return null
                val template = Json.text(map["templateId"])
                if (template.isNullOrBlank()) return null
                out.add(template)
            }
            return out
        }
    }
}

/** The game's devName in plain words, and a V-Bucks amount with its separator. */
object ShopName {

    private val QUANTITY = Regex("^\\[[^\\]]*]\\s*\\d+\\s*x\\s+", RegexOption.IGNORE_CASE)
    private val PRICE_TAIL = Regex("\\s+for\\s+\\d+\\s+\\S+\\s*$", RegexOption.IGNORE_CASE)

    /**
     * `[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency` -> `The Best Cat`.
     * A devName with another shape is said as it is, and an empty one falls
     * back to the offer id.
     */
    fun fromDevName(devName: String, offerId: String): String {
        val cleaned = PRICE_TAIL.replace(QUANTITY.replace(devName.trim(), ""), "").trim()
        if (cleaned.isNotBlank()) return cleaned
        if (devName.isNotBlank()) return devName.trim()
        return offerId.substringAfterLast('/').ifBlank { offerId }
    }

    /** `1200` -> `1,200 V-Bucks`. */
    fun vbucks(amount: Int): String = String.format(Locale.US, "%,d V-Bucks", amount)
}

// The JSON reader answers whole numbers as Long, so one place turns them into Int.
internal object ShopNumbers {
    fun int(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt() else null
        is Double -> if (value.isFinite() && value % 1.0 == 0.0 &&
            value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
        ) value.toInt() else null
        is String -> value.trim().toIntOrNull()
        else -> null
    }
}
