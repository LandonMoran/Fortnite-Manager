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

/** One answer, or a transport that never answers. */
private class OneAnswer(private val answer: PartyResponse) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return answer
    }
}

/** The connection failed before any answer arrived. */
private class NoAnswer : PartyTransport {
    var requests = 0

    override fun send(request: PartyRequest): PartyResponse {
        requests += 1
        throw IOException("timeout")
    }
}

private fun shopApi(transport: PartyTransport) = ShopApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/** One offer with a V-Bucks price line, as the shop sends it. */
private fun pricedOffer(price: Int) = ShopOffer(
    offerId = "v2:/aaa111",
    devName = "[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
    offerType = "StaticPrice",
    prices = listOf(ShopPrice("MtxCurrency", 1500, price)),
    itemIds = listOf("athenabackpack:backpack_bestcat"),
    categories = emptyList()
)

private fun confirmedOffer(price: Int): ConfirmedBuy {
    val guard = BuyGuard()
    guard.ask(pricedOffer(price))
    return guard.confirm()!!
}

class ShopPriceAndOutcomeTest {

    // -- Item 4: a price that was not read is never 0 ------------------------

    @Test
    fun a_price_line_without_a_final_price_is_unknown_and_never_zero() {
        val body = """
        {"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
          {"offerId":"v2:/aaa111","devName":"[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
           "offerType":"StaticPrice","prices":[{"currencyType":"MtxCurrency","regularPrice":1500}],
           "itemGrants":[{"templateId":"AthenaBackpack:backpack_bestcat"}]}]}]}
        """

        val offer = ShopCatalog.parse(body).daily.single()

        assertNull(offer.vbucks)
        assertEquals(ShopOffer.NO_PRICE, offer.spokenPrice)
        assertFalse(offer.spokenPrice.contains("0 V-Bucks"))
        assertFalse(offer.spokenPrice.contains("0,"))
    }

    @Test
    fun a_price_of_zero_from_the_reply_is_not_a_price() {
        val body = """
        {"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
          {"offerId":"v2:/aaa111","devName":"[VIRTUAL]1 x The Best Cat for 0 MtxCurrency",
           "offerType":"StaticPrice","prices":[{"currencyType":"MtxCurrency","regularPrice":0,"finalPrice":0}],
           "itemGrants":[]}]}]}
        """

        val offer = ShopCatalog.parse(body).daily.single()

        assertNull(offer.vbucks)
        assertEquals(ShopOffer.NO_PRICE, offer.spokenPrice)
    }

    @Test
    fun an_unknown_price_opens_no_buy_and_sends_nothing() {
        val transport = OneAnswer(PartyResponse(200, "{\"profileChanges\":[]}"))
        val offer = pricedOffer(0)
        val guard = BuyGuard()

        assertNull(guard.ask(offer))
        assertNull(guard.confirm())
        assertEquals("The Best Cat. The price is not known, so it cannot be bought.", BuyQuestion.text(offer))
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun a_confirmed_buy_carries_the_price_the_shop_named() {
        val transport = OneAnswer(PartyResponse(200, "{\"profileChanges\":[{\"changeType\":\"itemAdded\"}]}"))

        ShopService(shopApi(transport)).purchase(confirmedOffer(1200))

        val body = transport.requests.single().body!!
        assertTrue(body.contains("\"expectedTotalPrice\":1200"))
        assertFalse(body.contains("\"expectedTotalPrice\":0"))
    }

    // -- Item 5: an unknown outcome is never called a failure ----------------

    @Test
    fun a_buy_with_no_answer_says_that_it_is_not_known() {
        val transport = NoAnswer()

        val unknown = expectUnknown { ShopService(shopApi(transport)).purchase(confirmedOffer(1200)) }

        assertTrue(
            unknown.speakable.startsWith(
                "I do not know if the buy of The Best Cat went through. " +
                    "Check your V-Bucks balance and your purchase history before you try again."
            )
        )
        // This transport never answers, so the purchase read that follows fails too.
        assertTrue(unknown.speakable.contains("I could not read your purchases either"))
        assertFalse(unknown.speakable.contains("did not go through"))
        assertFalse(unknown.speakable.contains("Nothing was bought"))
        assertFalse(unknown.speakable.contains("could not reach the item shop"))
    }

    @Test
    fun a_buy_with_a_server_error_says_that_it_is_not_known() {
        val transport = OneAnswer(PartyResponse(500, "{\"errorCode\":\"errors.com.epicgames.internal\"}"))

        val unknown = expectUnknown { ShopService(shopApi(transport)).purchase(confirmedOffer(1200)) }

        assertEquals("The Best Cat", unknown.itemName)
        assertTrue(unknown.speakable.startsWith("I do not know if the buy of The Best Cat went through."))
    }

    @Test
    fun a_buy_with_an_empty_200_says_that_it_is_not_known() {
        val transport = OneAnswer(PartyResponse(200, "{}"))

        val unknown = expectUnknown { ShopService(shopApi(transport)).purchase(confirmedOffer(1200)) }

        assertTrue(unknown.speakable.contains("do not know"))
    }

    @Test
    fun a_buy_the_reply_proves_is_the_only_success() {
        val transport = OneAnswer(
            PartyResponse(200, "{\"profileChanges\":[{\"changeType\":\"itemAdded\"}],\"lootResult\":{\"itemType\":\"AthenaBackpack:backpack_bestcat\"}}")
        )

        val result = ShopService(shopApi(transport)).purchase(confirmedOffer(1200))

        assertEquals(
            "Bought The Best Cat for 1,200 V-Bucks. It stays unequipped until you choose it in Locker.",
            result.sentence
        )
    }

    @Test
    fun a_buy_epic_refuses_is_a_failure_and_says_why() {
        val transport = OneAnswer(
            PartyResponse(
                400,
                "{\"errorCode\":\"errors.com.epicgames.modules.gamesubcatalog.purchase_not_allowed\"}"
            )
        )

        try {
            ShopService(shopApi(transport)).purchase(confirmedOffer(1200))
            fail("A refused buy must not be a success.")
        } catch (e: ShopOutcomeUnknown) {
            fail("A refusal is proof that nothing was bought: " + e.speakable)
        } catch (e: ShopException) {
            assertEquals(400, e.status)
            assertFalse(e.speakable.contains("do not know"))
        }
    }

    @Test
    fun a_refund_with_no_answer_says_that_it_is_not_known() {
        val transport = NoAnswer()
        val purchase = ShopPurchase(
            purchaseId = "purchase-new",
            purchaseDate = "2026-12-10T18:00:00.000Z",
            itemType = "AthenaCharacter:character_lethalpoison",
            totalMtxPaid = 1500,
            freeRefundEligible = false,
            offerId = "v2:/new"
        )

        val unknown = expectUnknown { ShopService(shopApi(transport)).refund(purchase) }

        assertTrue(unknown.refund)
        assertTrue(
            "a real name, not the file name",
            unknown.speakable.startsWith("I do not know if the refund of Charlotte-Sensei went through.")
        )
        assertFalse(unknown.speakable.contains("Nothing was refunded"))
    }

    private fun expectUnknown(block: () -> Unit): ShopOutcomeUnknown {
        try {
            block()
            fail("The reply does not prove the change, so the outcome is not known.")
        } catch (e: ShopOutcomeUnknown) {
            return e
        }
        throw AssertionError("unreachable")
    }
}
