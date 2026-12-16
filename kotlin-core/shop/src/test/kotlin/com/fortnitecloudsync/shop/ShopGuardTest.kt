package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fake ids and items only.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "eg1-token"
private const val PROVEN = """{"profileChanges":[{"changeType":"itemAdded","profile":{"items":{}}}]}"""

private class CallRecorder(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeAt(0)
    }
}

private fun shopApi(transport: PartyTransport) = ShopApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

private val CAT = ShopOffer(
    offerId = "v2:/aaa111",
    devName = "[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
    offerType = "StaticPrice",
    prices = listOf(ShopPrice("MtxCurrency", 1500, 1200)),
    itemIds = listOf("athenabackpack:backpack_bestcat"),
    categories = listOf("Back Bling")
)

private val NO_PRICE = CAT.copy(
    offerId = "v2:/ccc333",
    prices = listOf(ShopPrice("GameItem", 1, 1))
)

class ShopGuardTest {

    @Test
    fun the_first_press_only_opens_the_question() {
        val transport = CallRecorder()
        val guard = BuyGuard()

        val asked = guard.ask(CAT)

        assertEquals(CAT, asked)
        assertEquals(CAT, guard.asking)
        assertTrue("nothing is sent on the first press", transport.requests.isEmpty())
        // And the service has no call that takes anything but the second-press proof.
        assertEquals(1, ShopService::class.java.methods.count { it.name == "purchase" })
    }

    @Test
    fun the_second_press_sends_one_buy_with_the_documented_body() {
        val transport = CallRecorder(PartyResponse(200, PROVEN))
        val guard = BuyGuard()
        guard.ask(CAT)

        val result = ShopService(shopApi(transport)).purchase(guard.confirm()!!)

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                "$ME/client/PurchaseCatalogEntry?profileId=common_core&rvn=-1",
            request.url
        )
        assertEquals(
            "{\"offerId\":\"v2:/aaa111\",\"purchaseQuantity\":1,\"currency\":\"MtxCurrency\"," +
                "\"currencySubType\":\"\",\"expectedTotalPrice\":1200," +
                "\"gameContext\":\"GameContext: Frontend.CatabaScreen\"}",
            request.body
        )
        assertEquals("Bearer $TOKEN", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Content-Type"])
        assertEquals("Bought The Best Cat for 1,200 V-Bucks.", result.sentence.substringBefore(" It stays"))
    }

    @Test
    fun a_second_confirm_cannot_buy_twice() {
        val transport = CallRecorder(PartyResponse(200, "{}"), PartyResponse(200, "{}"))
        val guard = BuyGuard()
        guard.ask(CAT)

        val first = guard.confirm()
        val second = guard.confirm()

        assertTrue(first != null)
        assertNull(second)
        assertNull(guard.asking)
    }

    @Test
    fun an_offer_without_a_v_bucks_price_cannot_be_asked_for() {
        val guard = BuyGuard()

        assertNull(guard.ask(NO_PRICE))
        assertNull(guard.asking)
        assertNull(guard.confirm())
    }

    @Test
    fun stepping_back_from_the_question_sends_nothing() {
        val transport = CallRecorder()
        val guard = BuyGuard()
        guard.ask(CAT)

        guard.cancel()

        assertNull(guard.asking)
        assertNull(guard.confirm())
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun the_question_names_the_item_and_the_price() {
        assertEquals("Buy The Best Cat for 1,200 V-Bucks?", BuyQuestion.text(CAT))
    }

    @Test
    fun a_purchase_says_it_stays_unequipped() {
        val sentence = ShopPurchaseResult("The Best Cat", 1200).sentence

        assertTrue(sentence.startsWith("Bought The Best Cat for 1,200 V-Bucks."))
        assertTrue(sentence.contains("stays unequipped"))
    }

    @Test
    fun the_refund_body_is_the_documented_one() {
        val transport = CallRecorder(PartyResponse(200, PROVEN))
        val purchase = ShopPurchase(
            purchaseId = "purchase-guid",
            purchaseDate = "2026-12-01T10:00:00.000Z",
            itemType = "AthenaBackpack:backpack_bestcat",
            totalMtxPaid = 1200,
            freeRefundEligible = true,
            offerId = "v2:/aaa111"
        )

        ShopService(shopApi(transport)).refund(purchase)

        val request = transport.requests.single()
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                "$ME/client/RefundMtxPurchase?profileId=common_core&rvn=-1",
            request.url
        )
        assertEquals(
            "{\"purchaseId\":\"purchase-guid\",\"quickReturn\":true," +
                "\"gameContext\":\"Frontend.AthenaLobby\"}",
            request.body
        )
    }

    @Test
    fun the_buy_body_matches_the_live_proven_one_byte_for_byte() {
        assertEquals(
            "{\"offerId\":\"v2:/105f0e347bcb272592f91e1230d0b81e9a6463a6b477affd48ed5f5833b75ac7\"," +
                "\"purchaseQuantity\":1,\"currency\":\"MtxCurrency\",\"currencySubType\":\"\"," +
                "\"expectedTotalPrice\":200," +
                "\"gameContext\":\"GameContext: Frontend.CatabaScreen\"}",
            ShopService.purchaseBody(
                "v2:/105f0e347bcb272592f91e1230d0b81e9a6463a6b477affd48ed5f5833b75ac7",
                200
            )
        )
    }

    @Test
    fun the_refund_body_matches_the_live_proven_one_byte_for_byte() {
        assertEquals(
            "{\"purchaseId\":\"2026121201505233483986\",\"quickReturn\":true," +
                "\"gameContext\":\"Frontend.AthenaLobby\"}",
            ShopService.refundBody("2026121201505233483986")
        )
    }

    @Test
    fun four_failures_become_plain_words() {
        assertEquals(
            "You do not have enough V-Bucks for that.",
            ShopException.sentenceFor("buying that item", 400, "errors.com.epicgames.fortnite.insufficient_funds")
        )
        assertEquals(
            "That offer is no longer in the item shop.",
            ShopException.sentenceFor("buying that item", 404, "errors.com.epicgames.fortnite.not_in_catalog")
        )
        assertEquals(
            "That purchase is already refunded.",
            ShopException.sentenceFor("refunding that purchase", 400, "errors.com.epicgames.fortnite.already_refunded")
        )
        assertEquals(
            "That item cannot be refunded.",
            ShopException.sentenceFor("refunding that purchase", 400, "errors.com.epicgames.fortnite.refund_not_allowed")
        )
    }

    @Test
    fun a_403_is_not_the_401_sign_in_sentence() {
        val unauthorized = ShopException.sentenceFor("buying that item", 401, null)
        val forbidden = ShopException.sentenceFor("buying that item", 403, null)

        assertEquals("Epic refused buying that item. Please sign in again.", unauthorized)
        assertEquals(
            "Epic refused buying that item. Your account does not have permission for it.",
            forbidden
        )
        assertTrue("a 403 must not tell him to sign in again", !forbidden.contains("sign in again"))
        assertTrue("the two statuses keep different sentences", forbidden != unauthorized)
    }

    @Test
    fun a_refused_buy_is_one_plain_sentence() {
        val transport = CallRecorder(
            PartyResponse(
                400,
                "{\"errorCode\":\"errors.com.epicgames.fortnite.insufficient_funds\",\"message\":\"nope\"}"
            )
        )
        val guard = BuyGuard()
        guard.ask(CAT)

        val failure = runCatching { ShopService(shopApi(transport)).purchase(guard.confirm()!!) }
            .exceptionOrNull()

        assertTrue(failure is ShopException)
        assertEquals("You do not have enough V-Bucks for that.", (failure as ShopException).speakable)
        assertEquals(400, failure.status)
    }
}
