package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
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
}
