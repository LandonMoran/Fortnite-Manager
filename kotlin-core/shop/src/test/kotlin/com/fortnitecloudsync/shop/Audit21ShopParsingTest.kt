package com.fortnitecloudsync.shop

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 21 items 8 and 9: malformed balance and category entries fail the read. */
class Audit21ShopParsingTest {

    @Test
    fun a_non_object_item_entry_makes_the_balance_unreadable() {
        val profile = """
        {"profileChanges":[{"profile":{"items":{
          "guid-currency":{"templateId":"Currency:MtxPurchased","quantity":800},
          "bad-entry":123
        }}}]}
        """
        assertNull(PurchaseHistory.parse(profile).balance)
    }

    @Test
    fun a_present_categories_value_must_be_a_list_of_strings() {
        val badBodies = listOf(
            """"categories":"Outfit"""",
            """"categories":123""",
            """"categories":["Outfit",123]"""
        )
        for (bad in badBodies) {
            val body = """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
                {"offerId":"v2:/a","devName":"Item",$bad}]}]}"""
            assertNull("malformed categories must fail the offer: $bad", ShopCatalog.parseOrNull(body))
        }
    }

    @Test
    fun a_missing_or_valid_categories_list_still_parses() {
        val missing = """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
            {"offerId":"v2:/a","devName":"Item"}]}]}"""
        assertNotNull(ShopCatalog.parseOrNull(missing))
        val valid = """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
            {"offerId":"v2:/a","devName":"Item","categories":["Outfit"]}]}]}"""
        assertNotNull(ShopCatalog.parseOrNull(valid))
    }
}
