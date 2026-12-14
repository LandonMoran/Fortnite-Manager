package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

// Fake ids and items only.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "eg1-token"

// The account after the buy: two refunds used and the bought item in the history.
private const val HISTORY = """
{"profileChanges":[{"profile":{"stats":{
 "mtx_purchase_history":"{\"refundsUsed\":2,\"purchases\":[{\"purchaseId\":\"purchase-after\",\"purchaseDate\":\"2026-12-13T10:00:00.000Z\",\"freeRefundEligible\":false,\"lootResult\":{\"itemType\":\"AthenaBackpack:backpack_bestcat\"},\"totalMtxPaid\":1200,\"offerId\":\"v2:/aaa111\"}]}",
 "attributes":{}}}}]}
"""

/**
 * The buy call times out after it was sent, so the account may hold the item.
 * The next call is the purchase read, and the answer says what it showed.
 */
private class TimeoutThenHistory(private val historyAnswers: Boolean) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.url.contains(ShopApi.PURCHASE)) throw IOException("read timed out")
        if (!historyAnswers) throw IOException("no answer")
        return PartyResponse(200, HISTORY)
    }
}

private fun api(transport: PartyTransport) = ShopApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

private fun confirmedOffer(): ConfirmedBuy {
    val guard = BuyGuard()
    guard.ask(
        ShopOffer(
            offerId = "v2:/aaa111",
            devName = "[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
            offerType = "StaticPrice",
            prices = listOf(ShopPrice("MtxCurrency", 1500, 1200)),
            itemIds = listOf("athenabackpack:backpack_bestcat"),
            categories = emptyList()
        )
    )
    return guard.confirm()!!
}

private fun expectUnknown(block: () -> Unit): ShopOutcomeUnknown {
    try {
        block()
        fail("A buy with no answer does not prove anything.")
    } catch (e: ShopOutcomeUnknown) {
        return e
    }
    throw AssertionError("unreachable")
}

/**
 * A buy that timed out is never called a failed buy or an unreachable shop. The
 * sentence says the outcome is not known, then the purchases are read so the
 * Purchases part shows what the account holds.
 */
class ShopUnknownBuyReadsPurchasesTest {

    @Test
    fun a_buy_that_timed_out_reads_the_purchases_after_it() {
        val transport = TimeoutThenHistory(historyAnswers = true)

        val unknown = expectUnknown { ShopService(api(transport)).purchase(confirmedOffer()) }

        assertEquals("the buy, then one purchase read", 2, transport.requests.size)
        assertEquals("POST", transport.requests[1].method)
        assertTrue(
            "the second call is the common_core read",
            transport.requests[1].url.contains("/client/QueryProfile?profileId=common_core&rvn=-1")
        )
        assertEquals("{}", transport.requests[1].body)
        assertEquals("purchase-after", unknown.history?.purchases?.single()?.purchaseId)
        assertEquals(2, unknown.history?.refundsUsed)
    }

    @Test
    fun the_sentence_says_it_is_not_known_and_that_the_purchases_were_read() {
        val transport = TimeoutThenHistory(historyAnswers = true)

        val unknown = expectUnknown { ShopService(api(transport)).purchase(confirmedOffer()) }
        val said = unknown.speakable

        assertTrue(
            "the sentence must say the outcome is not known: $said",
            said.startsWith("I do not know if the buy of The Best Cat went through.")
        )
        assertTrue("the purchase read must be said: $said", said.contains("I read your purchases after it"))
        assertFalse("a timeout is not an unreachable shop: $said", said.contains("could not reach the item shop"))
    }

    @Test
    fun a_purchase_read_that_also_fails_says_it_was_not_read() {
        val transport = TimeoutThenHistory(historyAnswers = false)

        val unknown = expectUnknown { ShopService(api(transport)).purchase(confirmedOffer()) }

        assertEquals("the read was tried", 2, transport.requests.size)
        assertNull(unknown.history)
        assertTrue(
            unknown.speakable.contains("I could not read your purchases either")
        )
        assertFalse(unknown.speakable.contains("I read your purchases"))
    }
}
