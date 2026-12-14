package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Fake ids and items only.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "eg1-token"
private const val PROVEN = """{"profileChanges":[{"changeType":"itemAdded","profile":{"items":{}}}]}"""

private class ScriptedShop(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeAt(0)
    }
}

private fun callsApi(transport: PartyTransport) = ShopApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

// The history as common_core keeps it: a stat with refunds used and purchases.
private const val HISTORY = """
{"profileChanges":[{"profile":{"stats":{
 "mtx_purchase_history":"{\"refundsUsed\":14,\"purchases\":[{\"purchaseId\":\"purchase-old\",\"purchaseDate\":\"2026-11-02T09:00:00.000Z\",\"undoTimeout\":\"2026-11-02T09:10:00.000Z\",\"freeRefundEligible\":true,\"lootResult\":{\"itemType\":\"AthenaBackpack:backpack_old\",\"quantity\":1,\"itemGuid\":\"guid-old\",\"itemProfile\":\"athena\"},\"totalMtxPaid\":800,\"mtxDetails\":[{\"quantity\":1,\"templateId\":\"Currency:MtxPurchased\",\"platform\":\"Windows\"}],\"offerId\":\"v2:/old\"},{\"purchaseId\":\"purchase-new\",\"purchaseDate\":\"2026-12-10T18:00:00.000Z\",\"undoTimeout\":\"2026-12-10T18:10:00.000Z\",\"freeRefundEligible\":false,\"lootResult\":{\"itemType\":\"AthenaCharacter:character_lethalpoison\",\"quantity\":1,\"itemGuid\":\"guid-new\",\"itemProfile\":\"athena\"},\"totalMtxPaid\":1500,\"mtxDetails\":[{\"quantity\":1,\"templateId\":\"Currency:MtxPurchased\",\"platform\":\"Windows\"}],\"offerId\":\"v2:/new\"}]}",
 "attributes":{}}}}]}
"""

class ShopCallsTest {

    @Test
    fun the_catalog_read_is_the_storefront_route() {
        val transport = ScriptedShop(
            PartyResponse(200, "{\"storefronts\":[{\"name\":\"BRDailyStorefront\",\"catalogEntries\":[]}]}")
        )

        ShopService(callsApi(transport)).catalog()

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/storefront/v2/catalog",
            request.url
        )
        assertEquals("Bearer $TOKEN", request.headers["Authorization"])
        assertEquals(null, request.body)
    }

    @Test
    fun the_catalog_body_is_read_into_offers() {
        val body = """
        {"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
          {"offerId":"v2:/aaa111","devName":"[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
           "offerType":"StaticPrice","prices":[{"currencyType":"MtxCurrency","regularPrice":1500,"finalPrice":1200}],
           "itemGrants":[{"templateId":"AthenaBackpack:backpack_bestcat"}]}]}]}
        """
        val transport = ScriptedShop(PartyResponse(200, body))

        val catalog = ShopService(callsApi(transport)).catalog()

        val offer = catalog.daily.single()
        assertEquals("The Best Cat", offer.name)
        assertEquals("1,200 V-Bucks", offer.spokenPrice)
        assertEquals(listOf("athenabackpack:backpack_bestcat"), offer.itemIds)
    }

    @Test
    fun the_history_is_read_from_common_core_with_the_refunds_used() {
        val transport = ScriptedShop(PartyResponse(200, HISTORY))

        val history = ShopService(callsApi(transport)).history()

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                "$ME/client/QueryProfile?profileId=common_core&rvn=-1",
            request.url
        )
        assertEquals("{}", request.body)
        assertEquals(14, history.refundsUsed)
        assertEquals(listOf("purchase-old", "purchase-new"), history.purchases.map { it.purchaseId })
    }

    @Test
    fun a_purchase_line_has_its_day_its_name_and_its_price() {
        val purchase = PurchaseHistory.parse(HISTORY).purchases.single { it.purchaseId == "purchase-new" }

        assertEquals("2026-12-10", purchase.spokenDate)
        assertEquals("Charlotte-Sensei", purchase.name)
        assertEquals("1,500 V-Bucks", purchase.spokenTotal)
        assertEquals("v2:/new", purchase.offerId)
        assertEquals(false, purchase.freeRefundEligible)
    }

    @Test
    fun the_purchases_screen_shows_the_newest_first() {
        assertEquals(
            listOf("purchase-new", "purchase-old"),
            PurchaseHistory.parse(HISTORY).latest(5).map { it.purchaseId }
        )
        assertEquals(listOf("purchase-new"), PurchaseHistory.parse(HISTORY).latest(1).map { it.purchaseId })
    }

    @Test
    fun a_profile_without_the_history_is_empty_and_not_a_failure() {
        val transport = ScriptedShop(PartyResponse(200, "{\"profileChanges\":[{\"profile\":{\"stats\":{}}}]}"))

        val history = ShopService(callsApi(transport)).history()

        // A history that was not sent is not a count of zero: the screen says
        // the count was not read.
        assertEquals(null, history.refundsUsed)
        assertTrue(history.purchases.isEmpty())
    }

    @Test
    fun a_buy_is_only_sent_with_the_price_the_shop_named() {
        val transport = ScriptedShop(PartyResponse(200, PROVEN))
        val guard = BuyGuard()
        guard.ask(
            ShopOffer(
                offerId = "v2:/aaa111",
                devName = "[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
                offerType = "StaticPrice",
                prices = listOf(ShopPrice("MtxCurrency", 1500, 1200)),
                itemIds = emptyList(),
                categories = emptyList()
            )
        )

        ShopService(callsApi(transport)).purchase(guard.confirm()!!)

        assertTrue(transport.requests.single().body!!.contains("\"expectedTotalPrice\":1200"))
    }

    @Test
    fun the_balance_is_the_sum_of_every_mtxpurchased_item() {
        val profile = """
        {"profileChanges":[{"profile":{"items":{
          "guid-800":{"templateId":"Currency:MtxPurchased","quantity":800,"attributes":{"platform":"Epic"}},
          "guid-700":{"templateId":"Currency:MtxPurchased","quantity":700,"attributes":{"platform":"Live"}},
          "guid-giveaway":{"templateId":"Currency:MtxGiveaway","quantity":500,"attributes":{"platform":"Epic"}}
        }}}]}
        """

        val history = PurchaseHistory.parse(profile)

        assertEquals(1500, history.balance)
        assertEquals(null, history.returnTickets)
    }

    @Test
    fun one_mtxpurchased_item_alone_is_a_balance() {
        val profile = """
        {"profileChanges":[{"profile":{"items":{
          "guid-only":{"templateId":"Currency:MtxPurchased","quantity":800,"attributes":{"platform":"Epic"}}
        }}}]}
        """

        assertEquals(800, PurchaseHistory.parse(profile).balance)
    }

    @Test
    fun a_profile_without_a_currency_item_has_no_balance_and_no_invented_number() {
        val profile = """
        {"profileChanges":[{"profile":{"stats":{},"items":{
          "guid-skin":{"templateId":"AthenaCharacter:character_lethalpoison","quantity":1}
        }}}]}
        """

        assertEquals(null, PurchaseHistory.parse(profile).balance)
        assertEquals(null, PurchaseHistory.parse("not json").balance)
        assertEquals(null, PurchaseHistory.EMPTY.balance)
    }

    @Test
    fun the_history_shape_now_carries_the_balance_and_the_counts() {
        val history = PurchaseHistory.parse(HISTORY)

        assertEquals(14, history.refundsUsed)
        assertEquals(null, history.balance)
    }
}
