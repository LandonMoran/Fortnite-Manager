package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class FixedAnswer(private val body: String) : PartyTransport {
    var requests = 0

    override fun send(request: PartyRequest): PartyResponse {
        requests += 1
        return PartyResponse(200, body)
    }
}

private fun shopApiFor(body: String) = ShopApi(
    transport = FixedAnswer(body),
    accessToken = { "TOKEN" },
    accountId = "account"
)

private fun confirmedShopOffer(): ConfirmedBuy {
    val guard = BuyGuard()
    guard.ask(
        ShopOffer(
            offerId = "v2:/aaa111",
            devName = "[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
            offerType = "StaticPrice",
            prices = listOf(ShopPrice("MtxCurrency", 1500, 1200)),
            itemIds = listOf("Athenabackpack:backpack_bestcat"),
            categories = emptyList()
        )
    )
    return guard.confirm()!!
}

private fun historyProfile(rawHistory: String): String =
    """{"profileChanges":[{"profile":{"stats":{"mtx_purchase_history":$rawHistory},"items":{}}}]}"""

class Audit19CoreShopTest {

    @Test
    fun a_2xx_body_without_a_real_change_is_an_unknown_outcome() {
        val bodies = listOf(
            """{"profileChanges":[]}""",
            """{"profileChanges":[{}]}""",
            """{"profileChanges":"yes"}""",
            """{"lootResult":{}}""",
            """{"lootResult":123}""",
            """{"message":"lootResult"}""",
            "not json profileChanges lootResult"
        )
        for (body in bodies) {
            try {
                ShopService(shopApiFor(body)).purchase(confirmedShopOffer())
                fail("a body with no real change must not prove a purchase: $body")
            } catch (e: ShopOutcomeUnknown) {
                assertTrue(e.speakable.contains("do not know"))
            }
        }
    }

    @Test
    fun a_real_change_object_or_loot_result_proves_the_purchase() {
        val bodies = listOf(
            """{"profileChanges":[{"changeType":"itemAdded"}]}""",
            """{"lootResult":{"itemType":"AthenaBackpack:backpack_bestcat"}}""",
            """{"lootResult":{"itemGuid":"guid-one"}}"""
        )
        for (body in bodies) {
            val result = ShopService(shopApiFor(body)).purchase(confirmedShopOffer())
            assertTrue(result.sentence.startsWith("Bought The Best Cat"))
        }
    }

    @Test
    fun a_present_history_that_cannot_decode_to_a_map_fails_the_read() {
        val bodies = listOf(
            "\"not json\"",
            "\"[]\"",
            "\"123\"",
            "\"null\"",
            "123",
            "[]",
            "null"
        )
        for (raw in bodies) {
            assertNull("a present unreadable history must not be empty: $raw",
                PurchaseHistory.parseOrNull(historyProfile(raw)))
        }
    }

    @Test
    fun a_missing_history_is_still_an_empty_history() {
        val history = PurchaseHistory.parseOrNull(
            """{"profileChanges":[{"profile":{"stats":{},"items":{}}}]}"""
        )
        assertNotNull(history)
        assertTrue(history!!.purchases.isEmpty())
        assertNull(history.refundsUsed)
    }
}
