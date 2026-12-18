package com.fortnitecloudsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.ShopActions
import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopPurchaseLine
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.data.ShopWording
import com.fortnitecloudsync.data.refundQuestion

/**
 * The tab's first line: the shop, the part that is open, then the count of the
 * rows under it. The count is the list on screen, so it never promises more
 * offers than he can reach.
 */
internal fun shopHeading(state: ShopUiState): String = when {
    state.busy -> "Item shop. Reading the offers from your Epic account."
    // A failed read is said as failed. It is never drawn as an empty part, and
    // never as "not read yet", because the app did try to read it.
    state.loadFailed -> "Item shop. ${ShopWording.READ_FAILED}"
    !state.loaded -> "Item shop. Not read yet."
    state.part == ShopPart.PURCHASES -> "Item shop. Purchases."
    else -> {
        val offers = state.lines.size
        val part = state.part.label
        if (offers == 1) "Item shop. $part, 1 offer from your Epic account."
        else "Item shop. $part, $offers offers from your Epic account."
    }
}

/**
 * The buy button says what it buys and for how much, then that it asks first.
 *
 * With no known price the button cannot buy anything, so its line says the
 * price is not known instead of turning a missing price into a number.
 */
internal fun buySentence(name: String, price: String, known: Boolean = true): String =
    if (!known) "Buy $name. ${price.trimEnd('.')}, so it cannot be bought."
    else "Buy $name for $price. Asks you to confirm first."

/**
 * One part control's one label: the part, then that it is the part on screen.
 * It names the part in full, so a short word like "Daily" is never the only thing
 * he hears when he lands on it.
 */
internal fun shopPartSentence(part: ShopPart, selected: Boolean): String =
    part.spoken + if (selected) ", selected" else ""

/**
 * One part of the shop as one control, as wide as the screen.
 *
 * Three of these in one row ran past the right edge, so the last part could not
 * be reached. Each one now takes the whole width of its own line.
 */
@Composable
internal fun ShopPartButton(part: ShopPart, selected: Boolean, onClick: () -> Unit) {
    val modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .semantics { contentDescription = shopPartSentence(part, selected) }
    if (selected) {
        Button(onClick = onClick, modifier = modifier) {
            Text(part.label, modifier = Modifier.clearAndSetSemantics {})
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(part.label, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** One shop row, said as one sentence: the name, the price, then the action. */
internal fun shopLineSentence(line: ShopLine): String {
    val price = line.priceText.ifBlank { "No price shown" }
    val parts = ArrayList<String>(3)
    parts.add("${line.name}. $price.")
    if (line.owned) parts.add("You own it.")
    parts.add("Open ${line.name}.")
    return parts.joinToString(" ")
}

@Composable
internal fun ShopLineRow(line: ShopLine, actions: ShopActions) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { actions.open(line.offerId) }
            .semantics(mergeDescendants = true) {
                contentDescription = shopLineSentence(line)
            },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                line.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Text(
                line.priceText.ifBlank { "No price shown" } + if (line.owned) ". Owned." else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}

internal fun LazyListScope.purchasesSection(state: ShopUiState, actions: ShopActions) {
    // A running count of the cancel and refund calls, not the Return Tickets.
    item {
        Text(
            ShopWording.cancelled(state.refundsUsed),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics {
                contentDescription = ShopWording.cancelled(state.refundsUsed)
            }
        )
    }
    if (state.returnTickets != null) {
        item {
            Text(
                ShopWording.returnTickets(state.returnTickets),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics {
                    contentDescription = ShopWording.returnTickets(state.returnTickets)
                }
            )
        }
    }
    if (state.purchasesBusy) {
        item { Text("Reading your purchase history.", style = MaterialTheme.typography.bodyMedium) }
    }
    if (!state.purchasesBusy && state.purchases.isEmpty()) {
        // An empty list is only "no purchases" when the history was read. After a
        // failed read the list is empty because nothing came back, and saying he
        // never bought anything would be a fact the app does not have.
        item {
            Text(
                ShopWording.purchasesEmptyLine(state.refundsUsed),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    itemsIndexed(state.purchases, key = { index, purchase ->
        "purchase-$index-" + purchase.purchaseId
    }) { _, purchase ->
        PurchaseRow(
            purchase,
            actions,
            refundEnabled = !state.buying && !state.refundingBusy && !state.purchasesBusy
        )
    }
}

/** One purchase, said as one sentence: the name, the day, the total. */
internal fun purchaseSentence(purchase: ShopPurchaseLine): String =
    "${purchase.name}. ${purchase.day}. ${purchase.totalText}."

@Composable
internal fun PurchaseRow(
    purchase: ShopPurchaseLine,
    actions: ShopActions,
    refundEnabled: Boolean = true
) {
    val spoken = purchaseSentence(purchase)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                spoken,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = spoken
                }
            )
            Spacer(Modifier.size(8.dp))
            OutlinedButton(
                onClick = { actions.askRefund(purchase.purchaseId) },
                enabled = refundEnabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = refundQuestion(purchase.name, purchase.totalText) +
                            " Asks you to confirm first."
                    }
            ) { Text("Refund ${purchase.name}") }
        }
    }
}

/** The second press for a buy. Nothing is sent before its Buy button. */
@Composable
internal fun BuyConfirmDialog(state: ShopUiState, actions: ShopActions) {
    val question = "Buy ${state.openName} for ${state.openPriceText}?"
    AlertDialog(
        onDismissRequest = actions.cancelBuy,
        title = {
            Text(
                question,
                modifier = Modifier.semantics {
                    contentDescription = question
                    liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        text = {
            Text(
                "This is the last question. Buy completes the purchase. " +
                    "Keep browsing stops it.",
                style = MaterialTheme.typography.bodyLarge
            )
        },
        confirmButton = {
            Button(
                onClick = actions.confirmBuy,
                enabled = !state.buying && !state.purchasesBusy,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription =
                            "Buy ${state.openName} for ${state.openPriceText}. This completes the purchase."
                    }
            ) { Text("Buy ${state.openName} for ${state.openPriceText}") }
        },
        dismissButton = {
            TextButton(
                onClick = actions.cancelBuy,
                enabled = !state.buying,
                modifier = Modifier.semantics {
                    contentDescription = "Keep browsing. Nothing is bought."
                }
            ) { Text("Keep browsing") }
        }
    )
}

/** The one question a refund asks. */
@Composable
internal fun RefundDialog(
    purchase: ShopPurchaseLine,
    actions: ShopActions,
    enabled: Boolean = true
) {
    val question = refundQuestion(purchase.name, purchase.totalText)
    AlertDialog(
        onDismissRequest = actions.cancelRefund,
        title = {
            Text(
                question,
                modifier = Modifier.semantics {
                    contentDescription = question
                    liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        text = {
            Text(
                "The V-Bucks return to your balance when you refund ${purchase.name}. " +
                    "Refund completes it. Keep ${purchase.name} stops it.",
                style = MaterialTheme.typography.bodyLarge
            )
        },
        confirmButton = {
            Button(
                onClick = actions.confirmRefund,
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription =
                            "Refund ${purchase.name}. The V-Bucks return to your balance."
                    }
            ) { Text("Refund ${purchase.name}") }
        },
        dismissButton = {
            TextButton(
                onClick = actions.cancelRefund,
                enabled = enabled,
                modifier = Modifier.semantics {
                    contentDescription = "Keep ${purchase.name}. Nothing is refunded."
                }
            ) { Text("Keep ${purchase.name}") }
        }
    )
}
