package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A field the history did not send is said as not read. It is never said as
 * zero: "0 refunds used" and "0 V-Bucks" are both claims the reply did not make.
 *
 * Every body here is built with the module's own writer, so the test carries no
 * hand-escaped JSON.
 */
class ShopMissingFieldsTest {

    /** One purchase of the history, with a total only when [total] is not null. */
    private fun purchase(total: Int?): Map<String, Any?> {
        val entry = linkedMapOf<String, Any?>(
            "purchaseId" to "p1",
            "purchaseDate" to "2026-12-13T10:00:00.000Z",
            "lootResult" to linkedMapOf("itemType" to "AthenaCharacter:character_lethalpoison"),
            "offerId" to "v2:/a"
        )
        if (total != null) entry["totalMtxPaid"] = total
        return entry
    }

    /** The `mtx_purchase_history` stat, with a refund count only when it was sent. */
    private fun stat(refundsUsed: Int?, purchases: List<Any?>): String {
        val history = linkedMapOf<String, Any?>()
        if (refundsUsed != null) history["refundsUsed"] = refundsUsed
        history["purchases"] = purchases
        return Json.write(history)
    }

    /** One common_core profile that carries [stat] as its history. */
    private fun profile(stat: String): String = Json.write(
        linkedMapOf(
            "profileChanges" to listOf(
                linkedMapOf(
                    "profile" to linkedMapOf(
                        "stats" to linkedMapOf<String, Any?>("mtx_purchase_history" to stat),
                        "items" to emptyMap<String, Any?>()
                    )
                )
            )
        )
    )

    private fun parse(refundsUsed: Int?, purchases: List<Any?>): PurchaseHistory =
        PurchaseHistory.parse(profile(stat(refundsUsed, purchases)))

    @Test
    fun a_purchase_with_no_total_does_not_say_0_v_bucks() {
        val purchase = parse(2, listOf(purchase(total = null))).purchases.single()

        assertNull("a total that was not sent is not a number", purchase.totalMtxPaid)
        assertEquals(ShopPurchase.NO_TOTAL, purchase.spokenTotal)
        assertFalse(purchase.spokenTotal.contains("0 V-Bucks"))
        assertEquals("Refund Charlotte-Sensei? The total paid was not read.", purchase.refundQuestion)
        assertEquals("Refunded Charlotte-Sensei.", purchase.refundedSentence)
    }

    @Test
    fun a_history_with_no_refund_count_is_not_read_and_not_zero() {
        val history = parse(refundsUsed = null, purchases = emptyList())

        assertNull("a count the history did not send is not 0", history.refundsUsed)
        assertEquals(PurchaseHistory.EMPTY.refundsUsed, history.refundsUsed)
        assertEquals(ShopPurchase.NO_TOTAL, ShopPurchase("p", "", "", null, false, "o").spokenTotal)
    }

    @Test
    fun a_refund_count_of_zero_in_the_reply_is_still_a_real_zero() {
        val history = parse(refundsUsed = 0, purchases = emptyList())

        assertEquals(0, history.refundsUsed)
    }

    @Test
    fun a_total_the_history_did_send_is_said_with_its_currency() {
        val purchase = parse(1, listOf(purchase(total = 1200))).purchases.single()

        assertEquals(1200, purchase.totalMtxPaid)
        assertEquals("1,200 V-Bucks", purchase.spokenTotal)
        assertTrue(purchase.refundQuestion.contains("1,200 V-Bucks"))
    }

    @Test
    fun the_whole_profile_without_a_history_is_not_read_and_not_zero() {
        val profile = Json.write(
            linkedMapOf(
                "profileChanges" to listOf(
                    linkedMapOf(
                        "profile" to linkedMapOf(
                            "stats" to emptyMap<String, Any?>(),
                            "items" to emptyMap<String, Any?>()
                        )
                    )
                )
            )
        )

        assertNull(PurchaseHistory.parse(profile).refundsUsed)
    }
}
