package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The live catalogue on 2026-12-12, trimmed to two entries of the first category:
// free Sprite Falls, and paid Heartbeat Wings.
private const val CATALOGUE = """
{"success":true,"seasonPass":{"modeId":"br","passName":"Battle Pass",
 "seasonName":"Infinite Season 1","seasonNumber":44,"minLevel":1,"maxLevel":200,
 "categories":[
  {"id":"Set_SproutKeep","title":"Rosie","subTitle":"REWARDS","pages":[
    {"id":"page1","entries":[
      {"type":"Reward","offer":{"id":"9FA9A3E8413D1958E88106B5A23BB4C0",
        "currency":"AthenaBattleStar","cost":1,"isFreeReward":true},
       "rewards":[{"item":{"id":"LoadingScreen_SpriteFalls","name":"Sprite Falls",
        "description":"Why, ain't nothin' as cute as one of my lil Sprites!\n\nArt by Edwin Huang.",
        "type":{"id":"loadingscreen","template":"AthenaLoadingScreen:LoadingScreen_SpriteFalls",
                  "name":"Loading Screen"},
        "set":{"id":"SwiftVigilant","name":"Sprite Keeper"}}}]},
      {"type":"Reward","offer":{"id":"BBB6326649743C62BDBCD4868BA5C89B",
        "currency":"AthenaBattleStar","cost":1,"isFreeReward":false},
       "rewards":[{"item":{"id":"Glider_HeartbeatWings","name":"Heartbeat Wings",
        "description":"Vitals are stable... and swooping up and down...",
        "type":{"id":"glider","template":"AthenaGlider:Glider_HeartbeatWings","name":"Glider"},
        "set":{"id":"SwiftVigilant","name":"Sprite Keeper"}}}]}
    ]}
  ]},
  {"id":"Set_MarkedBullet","title":"Aria","subTitle":"REWARDS","pages":[]}
 ]}}
"""

// The live passes list on 2026-12-12, trimmed to the three passes he owns.
private const val LIST = """
{"success":true,"seasonPasses":[
 {"modeId":"br","passName":"Battle Pass","seasonName":"Infinite Season 1","maxLevel":200,"seasonNumber":44},
 {"modeId":"juno","passName":"LEGO® Pass","seasonName":"Winter Wishes","maxLevel":29,"seasonNumber":8},
 {"modeId":"music","passName":"Music Pass","seasonName":"TwinDrill Diva","maxLevel":29,"seasonNumber":16}]}
"""

class PassesTest {

    private val pass = SeasonPassCatalogue.parse(CATALOGUE)!!

    @Test
    fun the_catalogue_keeps_its_categories_and_its_offers() {
        assertEquals("Infinite Season 1", pass.seasonName)
        assertEquals(44, pass.seasonNumber)
        assertEquals(200, pass.maxLevel)
        assertEquals(1, pass.categories.size)
        assertEquals("Rosie", pass.categories.single().title)
        assertEquals(2, pass.rewardCount)
        assertEquals(
            listOf("9FA9A3E8413D1958E88106B5A23BB4C0", "BBB6326649743C62BDBCD4868BA5C89B"),
            pass.allRewards().map { it.offerId }
        )
    }

    @Test
    fun a_free_reward_row_reads_from_the_catalogue() {
        val reward = pass.allRewards().first { it.offerId == "9FA9A3E8413D1958E88106B5A23BB4C0" }

        assertEquals("Sprite Falls", reward.itemName)
        assertEquals("Loading Screen", reward.itemType)
        assertEquals("Sprite Keeper", reward.setName)
        assertEquals(1, reward.cost)
        assertTrue(reward.isFree)
        assertTrue(reward.freeForPlayer)
        assertEquals("free", PassesText.price(reward.cost, reward.currency, reward.isFree))
        assertEquals("Claim Sprite Falls, free reward.", ClaimText.label("Sprite Falls", reward, 21))
        assertEquals(
            "Why, ain't nothin' as cute as one of my lil Sprites!\n\nArt by Edwin Huang.",
            PassesText.description("Sprite Falls", reward.itemDescription)
        )
    }

    @Test
    fun a_paid_row_names_the_cost_and_the_stars_he_holds() {
        val reward = pass.allRewards().first { it.offerId == "BBB6326649743C62BDBCD4868BA5C89B" }

        assertEquals("Heartbeat Wings", reward.itemName)
        assertEquals("Glider", reward.itemType)
        assertFalse(reward.freeForPlayer)
        assertEquals("1 Battle Star", PassesText.price(reward.cost, reward.currency, reward.isFree))
        assertEquals(
            "Claim Heartbeat Wings, 1 Battle Star, 21 available.",
            ClaimText.label("Heartbeat Wings", reward, 21)
        )
    }

    @Test
    fun a_description_that_only_repeats_the_name_is_not_said() {
        assertNull(PassesText.description("Sprite Falls", "Sprite Falls"))
        assertNull(PassesText.description("Sprite Falls", "  "))
        assertEquals(
            "A wrap for the night.",
            PassesText.description("Sprite Falls", "A wrap for the night.")
        )
    }

    @Test
    fun the_claimed_flag_comes_from_the_profile_purchased_offers() {
        val marked = pass.withClaimed(setOf("9fa9a3e8413d1958e88106b5a23bb4c0"))

        assertTrue(marked.allRewards().first { it.offerId == "9FA9A3E8413D1958E88106B5A23BB4C0" }.claimed)
        assertFalse(marked.allRewards().first { it.offerId == "BBB6326649743C62BDBCD4868BA5C89B" }.claimed)
    }

    @Test
    fun only_a_pass_he_owns_an_item_for_is_shown_with_its_season_and_cap() {
        val summaries = SeasonPasses.parsePassList(LIST)
        assertEquals(3, summaries.size)
        assertEquals("LEGO Pass", summaries.first { it.id == "juno" }.name)
        assertEquals("Winter Wishes", summaries.first { it.id == "juno" }.seasonName)

        val seasonItems = listOf(
            SeasonItem(
                templateId = "AthenaSeason:junoseason08pass_seasonasset",
                itemId = "leg-guid",
                level = 22,
                seasonTotal = 3,
                purchasedOffers = emptyList()
            )
        )
        val owned = SeasonPasses.ownedPasses(summaries, seasonItems)

        assertEquals(1, owned.size)
        assertEquals("LEGO Pass", owned.single().name)
        assertEquals(22, owned.single().level)
        assertEquals(29, owned.single().maxLevel)
        assertEquals(
            "LEGO Pass, Winter Wishes, level 22 of 29",
            PassesText.ownedPass(owned.single().name, owned.single().seasonName, 22, 29)
        )
    }

    @Test
    fun a_pass_with_no_item_and_no_level_says_nothing() {
        val owned = SeasonPasses.ownedPasses(SeasonPasses.parsePassList(LIST), emptyList())

        assertTrue(owned.isEmpty())
    }

    @Test
    fun a_body_that_is_not_a_catalogue_is_refused() {
        assertNull(SeasonPassCatalogue.parse("not json"))
        assertNull(SeasonPassCatalogue.parse("""{"seasonPass":{"categories":[]}}"""))
        assertTrue(SeasonPasses.parsePassList("not json").isEmpty())
    }
}
