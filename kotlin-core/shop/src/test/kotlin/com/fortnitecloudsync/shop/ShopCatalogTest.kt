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
    fun the_daily_part_holds_the_daily_and_weekly_storefronts() {
        assertEquals(
            listOf("v2:/aaa111", "v2:/bbb222", "v2:/ccc333", "v2:/fff666"),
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
    fun the_weekly_offers_are_shown_with_their_name_and_price() {
        val weekly = catalog.daily.first { it.offerId == "v2:/fff666" }

        assertEquals("Weekly Thing", weekly.name)
        assertEquals(500, weekly.vbucks)
        assertEquals("500 V-Bucks", weekly.spokenPrice)
        assertEquals(listOf("athenacharacter:character_weekly"), weekly.itemIds)
        assertTrue(catalog.featured.none { it.offerId == "v2:/fff666" })
    }

    @Test
    fun the_live_shape_with_list_meta_info_and_top_level_grants_parses() {
        val body = """
        {"storefronts":[
          {"name":"BRDailyStorefront","catalogEntries":[
            {"offerId":"v2:/daily-live","devName":"[VIRTUAL]1 x Spike for 600 MtxCurrency",
             "offerType":"StaticPrice",
             "prices":[{"currencyType":"MtxCurrency","finalPrice":600}],
             "metaInfo":[{"key":"NewDisplayAssetPath","value":"sid_placeholder_1"}],
             "itemGrants":[{"templateId":"AthenaCharacter:character_spike","quantity":1}],
             "categories":["Outfit"]}
          ]},
          {"name":"BRWeeklyStorefront","catalogEntries":[
            {"offerId":"v2:/weekly-live","devName":"[VIRTUAL]1 x Flakey the Snowbird for 1200 MtxCurrency",
             "offerType":"StaticPrice",
             "prices":[{"currencyType":"MtxCurrency","regularPrice":1200,"finalPrice":1200}],
             "metaInfo":[{"key":"NewDisplayAssetPath","value":"sid_placeholder_2"},
                         {"key":"bundleId","value":"DynamicBundle:character_airkringle"}],
             "itemGrants":[{"templateId":"AthenaCharacter:character_airkringle","quantity":1}],
             "categories":["Outfit"]},
            {"offerId":"v2:/weekly-null-meta","devName":"[VIRTUAL]1 x Iron Man for 1500 MtxCurrency",
             "offerType":"StaticPrice",
             "prices":[{"currencyType":"MtxCurrency","regularPrice":1500,"finalPrice":1500}],
             "metaInfo":null,
             "itemGrants":[{"templateId":"AthenaCharacter:character_ironman","quantity":1}]},
            {"offerId":"v2:/weekly-bundle","devName":"[VIRTUAL]1 x Golden Spatula Bundle",
             "offerType":"DynamicBundle",
             "prices":[],
             "metaInfo":[{"key":"bundleId","value":"DynamicBundle:spatula"}],
             "itemGrants":[{"templateId":"AthenaPickaxe:pickaxe_spatula","quantity":1}]}
          ]}
        ]}
        """.trimIndent()

        val parsed = ShopCatalog.parseOrNull(body)!!

        assertEquals(
            listOf("v2:/daily-live", "v2:/weekly-live", "v2:/weekly-null-meta", "v2:/weekly-bundle"),
            parsed.daily.map { it.offerId }
        )
        val flakey = parsed.daily.first { it.offerId == "v2:/weekly-live" }
        assertEquals("Flakey the Snowbird", flakey.name)
        assertEquals(1200, flakey.vbucks)
        assertEquals("1,200 V-Bucks", flakey.spokenPrice)
        assertEquals(listOf("athenacharacter:character_airkringle"), flakey.itemIds)
        val ironMan = parsed.daily.first { it.offerId == "v2:/weekly-null-meta" }
        assertNull("the bundle has no V-Bucks price", parsed.daily.first { it.offerId == "v2:/weekly-bundle" }.vbucks)
        assertEquals("The price is not known", parsed.daily.first { it.offerId == "v2:/weekly-bundle" }.spokenPrice)
        assertEquals(listOf("athenacharacter:character_ironman"), ironMan.itemIds)
    }

    @Test
    fun the_old_object_meta_info_grants_still_work() {
        val body = """{"storefronts":[{"name":"BRDailyStorefront","catalogEntries":[
            {"offerId":"v2:/old","devName":"[VIRTUAL]1 x Old Cat for 800 MtxCurrency",
             "prices":[{"currencyType":"MtxCurrency","finalPrice":800}],
             "metaInfo":{"itemGrants":[{"templateId":"AthenaCharacter:character_old"}]}}
        ]}]}"""

        val offer = ShopCatalog.parseOrNull(body)!!.daily.single()

        assertEquals(listOf("athenacharacter:character_old"), offer.itemIds)
    }

    @Test
    fun a_malformed_meta_info_or_grant_still_fails_the_catalog() {
        val badBodies = listOf(
            """{"storefronts":[{"name":"BRWeeklyStorefront","catalogEntries":[
                {"offerId":"v2:/a","devName":"Item","metaInfo":"bad"}]}]}""",
            """{"storefronts":[{"name":"BRWeeklyStorefront","catalogEntries":[
                {"offerId":"v2:/a","devName":"Item","metaInfo":["bad"]}]}]}""",
            """{"storefronts":[{"name":"BRWeeklyStorefront","catalogEntries":[
                {"offerId":"v2:/a","devName":"Item","metaInfo":[],"itemGrants":"bad"}]}]}""",
            """{"storefronts":[{"name":"BRWeeklyStorefront","catalogEntries":[
                {"offerId":"v2:/a","devName":"Item","metaInfo":{},"itemGrants":[{"templateId":""}]}]}]}""",
            """{"storefronts":[{"name":"BRWeeklyStorefront","catalogEntries":[
                {"offerId":"v2:/a","devName":"Item","prices":"bad"}]}]}"""
        )
        for (bad in badBodies) {
            assertNull("malformed catalog must fail: $bad", ShopCatalog.parseOrNull(bad))
        }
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
