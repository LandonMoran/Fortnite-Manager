package com.fortnitecloudsync.shop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fake ids and items only. The shape is the one the catalog sends.
private const val CATALOG = """
{"refreshIntervalHrs":1,"dailyPurchaseHrs":24,"currentTime":"2026-12-12T00:00:00.000Z",
 "storefronts":[
  {"name":"BRDailyStorefront","catalogEntries":[
    {"offerId":"v2:/aaa111","devName":"[VIRTUAL]1 x The Best Cat for 1200 MtxCurrency","offerType":"StaticPrice",
     "prices":[{"currencyType":"MtxCurrency","currencySubType":"","regularPrice":1500,"finalPrice":1200,
                "saleExpiration":"9999-12-31T23:59:59.999Z"}],
     "itemGrants":[{"templateId":"AthenaBackpack:backpack_bestcat"}],
     "categories":["Back Bling"],"dailyLimit":1,
     "giftInfo":{"bIsEnabled":true}},
    {"offerId":"v2:/bbb222","devName":"[VIRTUAL]1 x Two Cats for 800 MtxCurrency","offerType":"StaticPrice",
     "prices":[{"currencyType":"MtxCurrency","currencySubType":"","regularPrice":800,"finalPrice":800}],
     "itemGrants":[{"templateId":"AthenaCharacter:character_one"},
                   {"templateId":"AthenaPickaxe:pickaxe_id_1"}],
     "categories":["Bundle"]},
    {"offerId":"v2:/ccc333","devName":"[VIRTUAL]1 x Cake for 1 GameItem","offerType":"StaticPrice",
     "prices":[{"currencyType":"GameItem","currencySubType":"Token:homebasepoints","regularPrice":1,"finalPrice":1}],
     "itemGrants":[{"templateId":"AthenaDance:eid_cake"}],
     "categories":["Emote"]}
  ]},
  {"name":"BRSFeatured","catalogEntries":[
    {"offerId":"v2:/ddd444","devName":"[VIRTUAL]1 x Fancy Skin for 2000 MtxCurrency","offerType":"StaticPrice",
     "prices":[{"currencyType":"MtxCurrency","currencySubType":"","regularPrice":2000,"finalPrice":2000}],
     "itemGrants":[{"templateId":"AthenaCharacter:character_fancy"}],
     "categories":["Outfit"]}
  ]},
  {"name":"BRSpecialFeatured","catalogEntries":[
    {"offerId":"v2:/eee555","devName":"[VIRTUAL]1 x Special Glider for 1000 MtxCurrency","offerType":"StaticPrice",
     "prices":[{"currencyType":"MtxCurrency","currencySubType":"","regularPrice":1000,"finalPrice":1000}],
     "itemGrants":[{"templateId":"AthenaGlider:glider_special"}],
     "categories":["Glider"]}
  ]},
  {"name":"BRWeeklyStorefront","catalogEntries":[
    {"offerId":"v2:/fff666","devName":"[VIRTUAL]1 x Weekly Thing for 500 MtxCurrency","offerType":"StaticPrice",
     "prices":[{"currencyType":"MtxCurrency","currencySubType":"","regularPrice":500,"finalPrice":500}],
     "itemGrants":[{"templateId":"AthenaCharacter:character_weekly"}],
     "categories":["Outfit"]}
  ]}
 ]}
"""

class ShopCatalogTest {

    private val catalog = ShopCatalog.parse(CATALOG)

    @Test
    fun the_daily_part_is_the_daily_storefront_only() {
        assertEquals(
            listOf("v2:/aaa111", "v2:/bbb222", "v2:/ccc333"),
            catalog.daily.map { it.offerId }
        )
    }

    @Test
    fun the_featured_part_holds_both_featured_storefronts() {
        assertEquals(listOf("v2:/ddd444", "v2:/eee555"), catalog.featured.map { it.offerId })
    }

    @Test
    fun the_price_is_the_final_price_not_the_regular_one() {
        val offer = catalog.daily.first { it.offerId == "v2:/aaa111" }

        assertEquals(1200, offer.vbucks)
        assertEquals(1500, offer.prices.single().regularPrice)
        assertEquals("1,200 V-Bucks", offer.spokenPrice)
        assertEquals("MtxCurrency", offer.prices.single().currencyType)
    }

    @Test
    fun a_price_in_another_currency_is_not_a_v_bucks_price() {
        val offer = catalog.daily.first { it.offerId == "v2:/ccc333" }

        assertNull(offer.vbucks)
        assertEquals("The price is not known", offer.spokenPrice)
    }

    @Test
    fun the_name_comes_from_the_dev_name() {
        assertEquals("The Best Cat", catalog.daily.first().name)
        assertEquals("Two Cats", catalog.daily[1].name)
        assertEquals("Fancy Skin", catalog.featured.first().name)
    }

    @Test
    fun the_offer_id_and_offer_type_are_kept() {
        val offer = catalog.daily.first()

        assertEquals("v2:/aaa111", offer.offerId)
        assertEquals("StaticPrice", offer.offerType)
        assertEquals(listOf("Back Bling"), offer.categories)
    }

    @Test
    fun a_shop_offer_is_owned_when_one_granted_item_is_in_the_locker() {
        val twoCats = catalog.daily.first { it.offerId == "v2:/bbb222" }
        val owned = setOf("athenapickaxe:pickaxe_id_1")

        assertTrue(twoCats.owned(owned))
        assertFalse(twoCats.owned(setOf("athenacharacter:character_other")))
        assertEquals(
            listOf("athenacharacter:character_one", "athenapickaxe:pickaxe_id_1"),
            twoCats.itemIds
        )
    }

    @Test
    fun the_weekly_shop_is_read_but_never_shown() {
        assertTrue(catalog.storefronts.any { it.name == "BRWeeklyStorefront" })
        assertEquals(4, catalog.storefronts.size)
        assertTrue(catalog.daily.none { it.offerId == "v2:/fff666" })
        assertTrue(catalog.featured.none { it.offerId == "v2:/fff666" })
    }

    @Test
    fun a_dev_name_with_another_shape_is_said_as_it_is() {
        assertEquals(
            "Mystery Box",
            ShopName.fromDevName("Mystery Box", "v2:/xyz")
        )
        assertEquals("xyz", ShopName.fromDevName("", "v2:/xyz"))
    }

    @Test
    fun a_body_with_no_storefronts_is_an_empty_catalog() {
        val empty = ShopCatalog.parse("""{"storefronts":[]}""")

        assertTrue(empty.daily.isEmpty())
        assertTrue(empty.featured.isEmpty())
        assertTrue(ShopCatalog.parse("not json").storefronts.isEmpty())
    }
}
