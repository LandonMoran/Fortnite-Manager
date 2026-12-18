package com.fortnitecloudsync.shop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 23 item 15: the shared shop number reader rejects fractions and overflow. */
class Audit23ShopCatalogTest {

    private fun catalog(price: String): ShopCatalog =
        ShopCatalog.parseOrNull(
            """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
               {"offerId":"v2:/a","devName":"Item","prices":[
                 {"currencyType":"MtxCurrency","regularPrice":1500,$price}
               ]}]}]}"""
        )!!

    @Test
    fun fractional_and_out_of_range_prices_become_unknown() {
        assertNull(catalog(""""finalPrice":1200.9""").daily.single().prices.single().finalPrice)
        assertNull(catalog(""""finalPrice":4294967296""").daily.single().prices.single().finalPrice)
        assertEquals(1200, catalog(""""finalPrice":1200.0""").daily.single().prices.single().finalPrice)
    }

    @Test
    fun out_of_range_quantity_makes_the_balance_unreadable() {
        val profile = """{"profileChanges":[{"profile":{"items":{
          "guid-currency":{"templateId":"Currency:MtxPurchased","quantity":4294967296}
        }}}]}"""
        assertNull(PurchaseHistory.parse(profile).balance)
        val fractional = """{"profileChanges":[{"profile":{"items":{
          "guid-currency":{"templateId":"Currency:MtxPurchased","quantity":800.5}
        }}}]}"""
        assertNull(PurchaseHistory.parse(fractional).balance)
    }
}
