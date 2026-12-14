package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A shop history that was never read must not be shown as a count of nothing. */
class ShopHistoryTruthTest {

    @Test
    fun a_history_that_was_never_read_is_not_zero_refunds() {
        assertNull(ShopUiState().refundsUsed)
        assertEquals("Cancelled or refunded: not read.", ShopWording.cancelled(null))
        assertTrue(!ShopWording.cancelled(null).contains(": 0"))
    }

    @Test
    fun a_history_that_was_read_still_shows_its_count() {
        assertEquals("Cancelled or refunded: 3", ShopWording.cancelled(3))
    }

    @Test
    fun an_empty_list_after_a_failed_read_is_not_no_purchases() {
        assertEquals("Your purchase history was not read.", ShopWording.purchasesEmptyLine(null))
        assertEquals("No purchases yet.", ShopWording.purchasesEmptyLine(0))
        assertFalse(
            "a failed read was said as an empty history",
            ShopWording.purchasesEmptyLine(null).contains("No purchases")
        )
    }

    @Test
    fun a_failed_read_keeps_nothing_from_the_older_one() {
        val stale = ShopUiState(
            loaded = true,
            balanceText = "1,200 V-Bucks",
            purchases = listOf(ShopPurchaseLine("p1", "Skin", "2026-12-01", "1,200 V-Bucks")),
            refundsUsed = 2,
            returnTickets = 1,
            refunding = "p1"
        )

        val cleared = stale.afterHistoryFailure()

        // The old rows, the old refund count and the old Return Tickets are gone,
        // so a refund cannot be asked for a purchase that is already refunded.
        assertTrue(cleared.purchases.isEmpty())
        assertNull(cleared.refundsUsed)
        assertNull(cleared.returnTickets)
        assertNull(cleared.refunding)
        assertEquals(ShopWording.BALANCE_UNKNOWN, cleared.balanceText)
        assertEquals("Your purchase history was not read.", ShopWording.purchasesEmptyLine(cleared.refundsUsed))
    }
}
