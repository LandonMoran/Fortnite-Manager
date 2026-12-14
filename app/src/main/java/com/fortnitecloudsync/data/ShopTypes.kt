package com.fortnitecloudsync.data

import com.fortnitecloudsync.shop.ShopPurchase
import java.util.Locale

/** The three parts of the Item shop tab. */
enum class ShopPart(val label: String) {
    DAILY("Daily"),
    FEATURED("Featured"),
    PURCHASES("Purchases");

    val spoken: String get() = "$label part of the item shop"
}

/** One line in the shop list. The list only browses: a tap opens the entry. */
data class ShopLine(
    val offerId: String,
    val name: String,
    val priceText: String,
    val price: Int?,
    val owned: Boolean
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
    // The open entry, when one is open. The list never buys.
    val openOfferId: String? = null,
    val openName: String = "",
    val openPrice: Int? = null,
    val openPriceText: String = "",
    val openOwned: Boolean = false,
    // The second question. Only its Buy press sends the call.
    val askingBuy: Boolean = false,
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

    /** The line for a purchase history that was never read. */
    const val HISTORY_NOT_READ = "Your purchase history was not read."

    /** `1500` -> `1,500 V-Bucks`; null -> the one sentence for a failed read. */
    fun balance(amount: Int?): String =
        amount?.let { String.format(Locale.US, "%,d V-Bucks", it) } ?: BALANCE_UNKNOWN

    /** `15` -> `Cancelled or refunded: 15`. A history that was never read says so. */
    fun cancelled(count: Int?): String =
        if (count == null) "$CANCELLED: not read." else "$CANCELLED: $count"

    /** `2` -> `Return Tickets: 2`. */
    fun returnTickets(count: Int): String = "$RETURN_TICKETS: $count"
}
