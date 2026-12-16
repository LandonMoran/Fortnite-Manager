package com.fortnitecloudsync.data

import com.fortnitecloudsync.shop.ShopOffer
import com.fortnitecloudsync.shop.ShopPurchase
import java.util.Locale

/** The three parts of the Item shop tab. */
enum class ShopPart(val label: String) {
    DAILY("Daily"),
    FEATURED("Featured"),
    PURCHASES("Purchases");

    val spoken: String get() = "$label part of the item shop"
}

/**
 * One line in the shop list. The list only browses: a tap opens the entry.
 *
 * [itemKinds] is one plain word per item the offer holds, taken from the item
 * ids the shop sent, so the entry can describe the picture and say whether it is
 * a bundle. It is never a guess: an offer whose ids say nothing has no words.
 */
data class ShopLine(
    val offerId: String,
    val name: String,
    val priceText: String,
    val price: Int?,
    val owned: Boolean,
    val itemKinds: List<String> = emptyList()
)

/** One purchase in the history. */
data class ShopPurchaseLine(
    val purchaseId: String,
    val name: String,
    val day: String,
    val totalText: String
)

/**
 * The question a refund asks. A total the history did not carry is said as not
 * read, never as 0 V-Bucks, and the sentence stays a question.
 */
internal fun refundQuestion(name: String, totalText: String): String =
    if (totalText == ShopPurchase.NO_TOTAL) "Refund $name? $totalText."
    else "Refund $name for $totalText?"

/** Everything the Item shop tab draws. The view model owns it. */
data class ShopUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val part: ShopPart = ShopPart.DAILY,
    val query: String = "",
    val daily: List<ShopLine> = emptyList(),
    val featured: List<ShopLine> = emptyList(),
    // The list for the part that is open, after the search.
    val lines: List<ShopLine> = emptyList(),
    /** True when the last catalog read failed, so the shop is not "not read yet". */
    val loadFailed: Boolean = false,
    // The open entry, when one is open. The list never buys.
    val openOfferId: String? = null,
    val openName: String = "",
    val openPrice: Int? = null,
    val openPriceText: String = "",
    val openOwned: Boolean = false,
    // The items the open entry holds, for its picture and bundle lines.
    val openItemKinds: List<String> = emptyList(),
    // The second question. Only its Buy press sends the call.
    val askingBuy: Boolean = false,
    // A buy or refund call is in flight. No second press can send one.
    val buying: Boolean = false,
    val refundingBusy: Boolean = false,
    // The V-Bucks balance, said as `1,500 V-Bucks`. Blank until the profile is read.
    val balanceText: String = "",
    val purchases: List<ShopPurchaseLine> = emptyList(),
    val purchasesBusy: Boolean = false,
    /** The refunds the profile counted, or null when the history was never read. */
    val refundsUsed: Int? = null,
    // Return Tickets, when the profile names them.
    val returnTickets: Int? = null,
    // The purchase whose refund question is open.
    val refunding: String? = null,
    val notice: String = "",
    val noticeId: Long = 0L
)

/**
 * The state after a failed purchase-history read.
 *
 * The purchase list, the refund count, the Return Tickets and the balance all
 * came from that one read, so none of an older read may stay: an older row let
 * him pick a purchase that was already refunded, and an older count was said as
 * if it were now.
 */
/** The open entry as one line, so its picture and bundle lines have its items. */
fun ShopUiState.openLine(): ShopLine? = openOfferId?.let {
    ShopLine(
        offerId = it,
        name = openName,
        priceText = openPriceText,
        price = openPrice,
        owned = openOwned,
        itemKinds = openItemKinds
    )
}

fun ShopUiState.afterHistoryFailure(): ShopUiState = copy(
    purchasesBusy = false,
    balanceText = ShopWording.BALANCE_UNKNOWN,
    purchases = emptyList(),
    refundsUsed = null,
    returnTickets = null,
    refunding = null
)

/** The state after a failed catalog read: every old offer and open entry are gone. */
fun ShopUiState.afterCatalogFailure(): ShopUiState = copy(
    loaded = false,
    busy = false,
    loadFailed = true,
    daily = emptyList(),
    featured = emptyList(),
    lines = emptyList(),
    openOfferId = null,
    openName = "",
    openPrice = null,
    openPriceText = "",
    openOwned = false,
    openItemKinds = emptyList(),
    askingBuy = false,
    buying = false,
    refundingBusy = false
)

/** Every shop action the screen can take. The screen only draws and calls these. */
data class ShopActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    val part: (ShopPart) -> Unit = {},
    val query: (String) -> Unit = {},
    val open: (String) -> Unit = {},
    val close: () -> Unit = {},
    /** First press: says the item and the price, and opens the question. */
    val buy: () -> Unit = {},
    /** Second press: the only press that sends a buy. */
    val confirmBuy: () -> Unit = {},
    val cancelBuy: () -> Unit = {},
    val askRefund: (String) -> Unit = {},
    val confirmRefund: () -> Unit = {},
    val cancelRefund: () -> Unit = {}
)

/**
 * The shop's fixed words. One place, so the screen, the view model and the tests
 * say the same thing.
 */
object ShopWording {
    const val BALANCE_UNKNOWN = "Balance could not be read"
    const val CANCELLED = "Cancelled or refunded"
    const val RETURN_TICKETS = "Return Tickets"

    /** The heading after a failed catalog read. Never "not read yet", never 0 offers. */
    const val READ_FAILED = "The shop could not be read. Refresh the shop."

    /** Said when a row's offer is no longer in the catalog the app read. */
    const val OFFER_GONE =
        "That offer is not in the shop I read, so nothing opened. Refresh the shop."

    /** Said when a press finds no open entry. Nothing was bought. */
    const val NO_OPEN_OFFER =
        "No offer is open, so nothing was bought. Choose an offer in the list first."

    /** Said when the purchase behind a refund question left the history. */
    const val STALE_REFUND =
        "The purchase you chose is no longer in the history I read, so nothing was refunded."

    /** The line for a purchase history that was never read. */
    const val HISTORY_NOT_READ = "Your purchase history was not read."

    /**
     * The line under an empty purchase list. A list that is empty after a failed
     * read is not an answer that he never bought anything: [refundsUsed] is null
     * until a history read has worked.
     */
    fun purchasesEmptyLine(refundsUsed: Int?): String =
        if (refundsUsed == null) HISTORY_NOT_READ else "No purchases yet."

    /** `1500` -> `1,500 V-Bucks`; null -> the one sentence for a failed read. */
    fun balance(amount: Int?): String =
        amount?.let { String.format(Locale.US, "%,d V-Bucks", it) } ?: BALANCE_UNKNOWN

    /** `15` -> `Cancelled or refunded: 15`. A history that was never read says so. */
    fun cancelled(count: Int?): String =
        if (count == null) "$CANCELLED: not read." else "$CANCELLED: $count"

    /** `2` -> `Return Tickets: 2`. */
    fun returnTickets(count: Int): String = "$RETURN_TICKETS: $count"
}

/**
 * The shop's own reading of the catalog: the rows a part draws, the entry a row
 * opens, and the words the entry uses for the picture and the bundle.
 *
 * It holds no Android type, so the tests check exactly what the screen draws.
 */
object ShopView {

    /** One row per offer, with its price, its owned mark and the kinds it holds. */
    fun lines(offers: List<ShopOffer>, ownedIds: Set<String>): List<ShopLine> =
        offers.map { line(it, ownedIds) }

    /** One offer as the row and the entry say it. */
    fun line(offer: ShopOffer, ownedIds: Set<String>): ShopLine = ShopLine(
        offerId = offer.offerId,
        name = offer.name,
        priceText = offer.spokenPrice,
        price = offer.vbucks,
        owned = offer.owned(ownedIds),
        itemKinds = itemKinds(offer.itemIds)
    )

    /**
     * The rows the open part draws, after the search. Purchases is not an offer
     * part: it draws the history, so it holds no row here.
     */
    fun rows(
        daily: List<ShopLine>,
        featured: List<ShopLine>,
        part: ShopPart,
        query: String
    ): List<ShopLine> {
        val source = when (part) {
            ShopPart.DAILY -> daily
            ShopPart.FEATURED -> featured
            ShopPart.PURCHASES -> emptyList()
        }
        val wanted = query.trim()
        return if (wanted.isBlank()) {
            source
        } else {
            source.filter { it.name.contains(wanted, ignoreCase = true) }
        }
    }

    /**
     * The entry a row's tap opens. Null means that offer is not in the catalog the
     * app read, so the caller says so instead of doing nothing.
     */
    fun entry(
        offers: List<ShopOffer>,
        offerId: String,
        ownedIds: Set<String> = emptySet()
    ): ShopLine? = offers.firstOrNull { it.offerId == offerId }?.let { line(it, ownedIds) }

    /**
     * One plain word per item the offer holds, read from the item ids the shop
     * sent. An id of a kind this app has no word for adds nothing.
     */
    fun itemKinds(itemIds: List<String>): List<String> = itemIds.mapNotNull { id ->
        val type = id.substringBefore(':').trim().lowercase(Locale.US)
        when {
            type.startsWith("athenacharacter") -> "a skin"
            type.startsWith("athenapickaxe") -> "a pickaxe"
            type.startsWith("athenabackpack") -> "a back bling"
            type.startsWith("athenaglider") -> "a glider"
            type.startsWith("athenadance") -> "an emote"
            type.startsWith("athenaemote") -> "an emote"
            type.startsWith("athenaitemwrap") -> "a wrap"
            type.startsWith("athenaloadingscreen") -> "a loading screen"
            type.startsWith("athenamusicpack") -> "a music pack"
            type.startsWith("athenaskydivecontrail") -> "a contrail"
            type.startsWith("athenaskydiver") -> "a skydiving trail"
            type.startsWith("athenapetcarrier") -> "a pet"
            type.startsWith("athenaspray") -> "a spray"
            type.startsWith("athenatoy") -> "a toy"
            type.startsWith("athenacharm") -> "a charm"
            type.startsWith("homebasebannericon") -> "a banner icon"
            type.startsWith("accountresource") -> "V-Bucks"
            type.startsWith("currency") -> "V-Bucks"
            else -> null
        }
    }

    /**
     * The line that describes the offer's picture. It names the items the shop
     * said the offer holds; an offer whose ids say nothing is said as not read.
     */
    fun pictureSentence(line: ShopLine): String {
        val kinds = line.itemKinds
        if (kinds.isEmpty()) {
            return "The shop did not say what this offer holds, so the picture is not described."
        }
        if (kinds.size == 1) return "The picture shows one item: ${kinds.first()}."
        val listed = kinds.distinct()
        return if (listed.size == 1) {
            "The picture shows ${kinds.size} items, all ${listed.first()}."
        } else {
            "The picture shows ${kinds.size} items: ${spokenList(listed)}."
        }
    }

    /**
     * The line about a choice of style or bundle. The shop sends no variant for
     * an offer, so this says what one Buy takes, and never offers a choice that
     * the app cannot send.
     */
    fun choiceSentence(line: ShopLine): String =
        if (line.itemKinds.size > 1) {
            "This is a bundle. The shop sends no choice of items or styles, " +
                "so one Buy takes all ${line.itemKinds.size} items."
        } else {
            "The shop sends no style choice for this offer, so one Buy takes it as it is."
        }

    /** `a`, `a and b`, `a, b and c`. */
    private fun spokenList(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }
}
