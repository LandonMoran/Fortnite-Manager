package com.fortnitecloudsync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fortnitecloudsync.data.ShopActions
import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopPurchaseLine
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.data.ShopView
import com.fortnitecloudsync.data.ShopWording
import com.fortnitecloudsync.data.openLine

/**
 * The Item shop tab: Daily, Featured and Purchases.
 *
 * Browsing is one press. Buying is two: the entry says the item and the price,
 * and the question's Buy button is the only thing that sends it. Nothing here
 * equips an item, because equipping voids the refund.
 */

@Composable
fun ShopTab(state: ShopUiState, actions: ShopActions) {
    val view = LocalView.current

    LaunchedEffect(Unit) { actions.load() }
    var lastNoticeId by remember { mutableStateOf(state.noticeId) }
    LaunchedEffect(state.noticeId) {
        if (state.noticeId > lastNoticeId) {
            lastNoticeId = state.noticeId
            if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
        }
    }

    // Back leaves the open offer before it can finish the app. An open question
    // closes first, so Back never throws away the offer under it.
    BackHandler(enabled = state.openOfferId != null) {
        when {
            state.askingBuy -> actions.cancelBuy()
            state.refunding != null -> actions.cancelRefund()
            else -> actions.close()
        }
    }

    if (state.askingBuy) BuyConfirmDialog(state, actions)

    state.refunding?.let { id ->
        val purchase = state.purchases.firstOrNull { it.purchaseId == id }
        if (purchase != null) {
            RefundDialog(
                purchase,
                actions,
                enabled = !state.buying && !state.refundingBusy && !state.purchasesBusy
            )
        }
    }

    if (state.openOfferId == null) {
        ShopRoot(state, actions)
    } else {
        EntryScreen(state, actions)
    }
}

@Composable
private fun ShopRoot(state: ShopUiState, actions: ShopActions) {
    val top = rememberTabTop()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    shopHeading(state),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                        .weight(1f)
                        .tabTop(top)
                        .semantics { heading() }
                )
                OutlinedButton(
                    onClick = actions.refresh,
                    enabled = !state.busy && !state.buying && !state.refundingBusy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh the shop" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh the shop", modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }

        item { Notice(state.notice) }

        // The balance is the profile's own sum, so the line is never a guess. It is
        // a plain line, not a live region: a refresh must not talk over the list.
        if (state.balanceText.isNotBlank()) {
            item {
                Text(
                    state.balanceText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        contentDescription = state.balanceText
                    }
                )
            }
        }
        item {
            Text(
                "Bought items stay unequipped until you choose them in the Locker tab.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = "Bought items stay unequipped until you choose them in the Locker tab."
                }
            )
        }

        item {
            // One part per line, each as wide as the screen. A row of three buttons
            // ran past the right edge on a phone, so the Purchases part could not be
            // reached at all.
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShopPart.entries.forEach { part ->
                    ShopPartButton(
                        part = part,
                        selected = state.part == part,
                        onClick = { actions.part(part) }
                    )
                }
            }
        }

        if (state.part == ShopPart.PURCHASES) {
            purchasesSection(state, actions)
        } else {
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = actions.query,
                    label = { Text("Search the item shop by name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Search the item shop by name" }
                )
            }
            if (state.busy) {
                item { Text("Reading the shop now.", style = MaterialTheme.typography.bodyMedium) }
            }
            if (!state.busy && state.loaded && state.lines.isEmpty()) {
                item {
                    Text(
                        if (state.query.isBlank()) {
                            "No offers in the ${state.part.label} part of the shop today."
                        } else {
                            "No offer in the ${state.part.label} part matches \"${state.query}\". " +
                                "Try a shorter name."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            itemsIndexed(state.lines, key = { index, line ->
                "offer-$index-" + line.offerId
            }) { _, line ->
                ShopLineRow(line, actions)
            }
        }
    }
}

@Composable
private fun EntryScreen(state: ShopUiState, actions: ShopActions) {
    val open = state.openLine()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            TextButton(
                onClick = actions.close,
                modifier = Modifier.semantics { contentDescription = "Back to the shop list" }
            ) { Text("Back to the shop list") }
        }
        item {
            Text(
                state.openName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics {
                    heading()
                    contentDescription = state.openName
                }
            )
        }
        item {
            // A price that was not read is said as unknown, never as 0 V-Bucks.
            val unknown = state.openPrice == null
            val line = if (unknown) "${state.openPriceText}, so this cannot be bought." else state.openPriceText
            Text(
                line,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { contentDescription = "Price. $line" }
            )
        }
        if (state.openOwned) {
            item {
                Text(
                    "You own this item, so the shop will not sell it to you again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // What the offer's picture shows, from the items the shop said it holds.
        // An offer with no item ids says its picture was not described.
        open?.let { entry ->
            item {
                val picture = ShopView.pictureSentence(entry)
                Text(
                    picture,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { contentDescription = picture }
                )
            }
            item {
                val choice = ShopView.choiceSentence(entry)
                Text(
                    choice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = choice }
                )
            }
        }
        item {
            Button(
                onClick = actions.buy,
                enabled = !state.openOwned && state.openPrice != null &&
                    !state.buying && !state.refundingBusy && !state.purchasesBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = if (state.openOwned) {
                            "You own ${state.openName}, so the shop will not sell it to you again."
                        } else {
                            buySentence(
                                state.openName,
                                state.openPriceText,
                                known = state.openPrice != null
                            )
                        }
                    }
            ) {
                Text(
                    "Buy ${state.openName} for ${state.openPriceText}",
                    fontSize = 18.sp,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
        item { Notice(state.notice) }
        item {
            Text(
                "Bought items stay unequipped until you choose them in the Locker tab.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

