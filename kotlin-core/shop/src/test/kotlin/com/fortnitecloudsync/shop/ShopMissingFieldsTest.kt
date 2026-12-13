package com.fortnitecloudsync.shop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A field the history did not send is said as not read. It is never said as
 * zero: "0 refunds used" and "0 V-Bucks" are both claims the reply did not make.
 */
class ShopMissingFieldsTest {

    private fun profile(stat: String?): String = if (stat == null) {
        """{"profileChanges":[{"profile":{"stats":{},"items":{}}}]}"""
    } else {
        """{"profileChanges":[{"profile":{"stats":{"mtx_purchase_history":"$stat"},"items":{}}}]}"""
    }

    @Test
    fun a_purchase_with_no_total_does_not_say_0_v_bucks() {
        val history = PurchaseHistory.parse(
            profile(
                "{\"refundsUsed\":2,\"purchases\":[{\"purchaseId\":\"p1\"," +
                    "\"purchaseDate\":\"2026-12-13T10:00:00.000Z\"," +
                    "\"lootResult\":{\"itemType\":\"AthenaCharacter:character_lethalpoison\"}," +
                    "\"offerId\":\"v2:/a\"}]}"
            )
        )

        val purchase = history.purchases.single()

        assertNull("a total that was not sent is not a number", purchase.totalMtxPaid)
        assertEquals(ShopPurchase.NO_TOTAL, purchase.spokenTotal)
        assertFalse(purchase.spokenTotal.contains("0 V-Bucks"))
        assertEquals("Refund Charlotte-Sensei? The total paid was not read.", purchase.refundQuestion)
        assertEquals("Refunded Charlotte-Sensei.", purchase.refundedSentence)
    }

    @Test
    fun a_history_with_no_refund_count_is_not_read_and_not_zero() {
        val history = PurchaseHistory.parse(profile("{\"purchases\":[]}"))

        assertNull("a count the history did not send is not 0", history.refundsUsed)
        assertEquals(PurchaseHistory.EMPTY.refundsUsed, history.refundsUsed)
        assertEquals(ShopPurchase.NO_TOTAL, ShopPurchase("p", "", "", null, false, "o").spokenTotal)
    }

    @Test
    fun a_refund_count_of_zero_in_the_reply_is_still_a_real_zero() {
        val history = PurchaseHistory.parse(profile("{\"refundsUsed\":0,\"purchases\":[]}"))

        assertEquals(0, history.refundsUsed)
    }

    @Test
    fun a_total_the_history_did_send_is_said_with_its_currency() {
        val history = PurchaseHistory.parse(
            profile(
                "{\"refundsUsed\":1,\"purchases\":[{\"purchaseId\":\"p2\"," +
                    "\"purchaseDate\":\"2026-12-13T10:00:00.000Z\",\"totalMtxPaid\":1200," +
                    "\"lootResult\":{\"itemType\":\"AthenaBackpack:backpack_bestcat\"}," +
                    "\"offerId\":\"v2:/b\"}]}"
            )
        )

        val purchase = history.purchases.single()

        assertEquals(1200, purchase.totalMtxPaid)
        assertEquals("1,200 V-Bucks", purchase.spokenTotal)
        assertTrue(purchase.refundQuestion.contains("1,200 V-Bucks"))
    }
}
