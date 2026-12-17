package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shop's answer is a fact only when the app could read it, and a write is
 * unknown only when it may have reached Epic.
 *
 * 1.0.59: a repeated daily offer was drawn twice, a body that is not the
 * catalogue was said as "no offers today", and a buy with no sign-in was said as
 * "I do not know if it went through".
 */
class ShopAnswerTruthTest {

    private val catalog = """
        {"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
          {"offerId":"v2:/dailyA","devName":"[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
           "offerType":"StaticPrice","prices":[{"currencyType":"MtxCurrency","regularPrice":1200,
           "finalPrice":1200}],"itemGrants":[{"templateId":"AthenaCharacter:cat"}]},
          {"offerId":"v2:/dailyA","devName":"[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency",
           "offerType":"StaticPrice","prices":[{"currencyType":"MtxCurrency","regularPrice":1200,
           "finalPrice":1200}],"itemGrants":[{"templateId":"AthenaCharacter:cat"}]}
        ]}]}
    """.trimIndent()

    private class Records(var body: String = "") : PartyTransport {
        val sent = mutableListOf<PartyRequest>()
        override fun send(request: PartyRequest): PartyResponse {
            sent += request
            return PartyResponse(200, body)
        }
    }

    @Test
    fun a_repeated_daily_offer_is_folded_once() {
        val parsed = ShopCatalog.parse(catalog)
        assertEquals("a repeated offer must not become two rows", 1, parsed.daily.size)
        assertEquals("v2:/dailyA", parsed.daily.single().offerId)
    }

    @Test
    fun a_body_that_is_not_the_catalogue_is_not_an_empty_shop() {
        assertNull("an object with no storefronts is not a catalogue", ShopCatalog.parseOrNull("{}"))
        assertNull("an empty body is not a catalogue", ShopCatalog.parseOrNull(""))
        assertNull("a sign-in page is not a catalogue", ShopCatalog.parseOrNull("<html></html>"))
        assertEquals("an empty catalogue still parses as empty", 0, ShopCatalog.parse(catalog.replace("\"BRDailyStorefront\"", "\"Other\"")).daily.size)
    }

    @Test
    fun the_shop_says_a_body_it_could_not_read_as_a_failed_read() {
        val transport = Records("{}")
        val service = ShopService(ShopApi(transport, { "TOKEN" }, "account"))
        val error = runCatching { service.catalog() }.exceptionOrNull()
        assertTrue("a body that is not the shop must not be an empty shop", error is ShopException)
        assertTrue(
            "the sentence must say the answer could not be read: ${error?.message}",
            error?.message.orEmpty().contains("could not be read")
        )
    }

    @Test
    fun a_buy_with_no_sign_in_is_known_to_have_sent_nothing() {
        val transport = Records()
        val api = ShopApi(transport, { null }, "account")
        val guard = BuyGuard()
        val offer = ShopCatalog.parse(catalog).daily.single()
        guard.ask(offer)
        val confirmed = guard.confirm()!!
        val error = runCatching { ShopService(api).purchase(confirmed) }.exceptionOrNull()
        assertTrue("no sign-in must not be an unknown outcome", error is ShopNothingSent)
        assertTrue("a NotSent failure says so", (error as ShopException).nothingSent)
        assertTrue("no request went out", transport.sent.isEmpty())
        assertTrue(
            "the sentence must not say the outcome is not known: ${error?.message}",
            !error?.message.orEmpty().contains("I do not know")
        )
    }

    @Test
    fun a_malformed_purchase_history_is_unknown_not_empty() {
        val profile = """{"profileChanges":[{"profile":{"stats":{"mtx_purchase_history":{"purchases":"none"}},"items":{}}}]}"""
        assertNull(PurchaseHistory.parseOrNull(profile))
        assertNull(
            PurchaseHistory.parseOrNull(
                """{"profileChanges":[{"profile":{"stats":{"mtx_purchase_history":{"purchases":{}}},"items":{}}}]}"""
            )
        )
    }

    @Test
    fun a_malformed_purchase_entry_fails_the_whole_history() {
        val profile = """{"profileChanges":[{"profile":{"stats":{"mtx_purchase_history":{"purchases":[{"purchaseId":"ok-1"},123]}},"items":{}}}]}"""
        assertNull(PurchaseHistory.parseOrNull(profile))
        val missingId = """{"profileChanges":[{"profile":{"stats":{"mtx_purchase_history":{"purchases":[{"purchaseId":"ok-1"},{"purchaseId":""}]}},"items":{}}}]}"""
        assertNull(PurchaseHistory.parseOrNull(missingId))
    }

    @Test
    fun a_malformed_catalog_entries_field_or_entry_is_a_failed_read() {
        assertNull(
            ShopCatalog.parseOrNull(
                """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":"none"}]}"""
            )
        )
        assertNull(
            ShopCatalog.parseOrNull(
                """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[{"offerId":"v2:/a"},{}]}]}"""
            )
        )
        assertNull(
            ShopCatalog.parseOrNull(
                """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":["bad"]}]}"""
            )
        )
    }

    @Test
    fun a_call_that_left_and_got_no_answer_is_still_unknown() {
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse =
                throw java.io.IOException("connection reset")
        }
        val api = ShopApi(transport, { "TOKEN" }, "account")
        val guard = BuyGuard()
        guard.ask(ShopCatalog.parse(catalog).daily.single())
        val error = runCatching { ShopService(api).purchase(guard.confirm()!!) }.exceptionOrNull()
        assertTrue("a call that may have arrived is unknown", error is ShopOutcomeUnknown)
    }
}
