package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A paid Battle Pass tier whose cost the catalogue did not send is not free. It
 * must never be claimable: the old parse turned a missing cost into 0, the row
 * said `free`, and the claim either spent his currency or was refused by Epic
 * after the app had promised a free reward.
 */
class PassCostKnownTest {

    private fun catalogue(cost: String, free: Boolean = false): String = """
    {"seasonPass":{"seasonName":"Infinite Season 1","categories":[{"id":"c1","title":"Tier 1",
      "pages":[{"entries":[{"type":"Reward",
        "offer":{"id":"Offer:Tier1","currency":"AthenaBattleStar"$cost,"isFreeReward":$free},
        "rewards":[{"item":{"name":"Golden Chest","type":{"name":"Outfit","template":"AthenaCharacter:x"}}}]}]}]}]}}
    """

    private fun reward(body: String): PassReward {
        val pass = SeasonPassCatalogue.parse(body)
        assertTrue("the catalogue did not parse", pass != null)
        return pass!!.allRewards().single()
    }

    @Test
    fun a_tier_with_no_cost_is_not_free_and_is_not_claimable() {
        val tier = reward(catalogue(cost = ""))
        assertFalse("a tier with no cost was called known", tier.costKnown)
        assertFalse("a tier with no cost was called free", tier.freeForPlayer)
        assertFalse("a tier with no cost was called affordable", SeasonOffers.affordable(tier, 10_000))
        assertEquals("The cost is not known", PassesText.price(tier.cost, tier.currency, tier.isFree, tier.costKnown))
        assertEquals(
            "Golden Chest. The cost is not known, so it cannot be claimed.",
            ClaimText.label("Golden Chest", tier, 10_000)
        )
        assertEquals(
            "The cost of Golden Chest is not known, so it cannot be claimed. Refresh your passes.",
            ClaimText.costUnknown("Golden Chest")
        )
    }

    @Test
    fun a_tier_with_no_cost_keeps_no_cost_at_all() {
        val tier = reward(catalogue(cost = ""))

        assertNull("a missing cost was stored as 0", tier.cost)
        assertFalse(tier.costKnown)
        assertEquals(
            "The cost is not known",
            PassesText.price(tier.cost, tier.currency, tier.isFree, tier.costKnown)
        )
        assertTrue(tier.cost != 0)
    }

    @Test
    fun a_priced_tier_is_claimable_only_when_the_stars_cover_it() {
        val tier = reward(catalogue(cost = ",\"cost\":400"))
        assertTrue(tier.costKnown)
        assertFalse("a paid tier was called free", tier.freeForPlayer)
        assertTrue(SeasonOffers.affordable(tier, 400))
        assertFalse(SeasonOffers.affordable(tier, 399))
        assertFalse("an unknown star count was a yes", SeasonOffers.affordable(tier, null))
        assertEquals("400 Battle Stars", PassesText.price(tier.cost, tier.currency, tier.isFree, tier.costKnown))
    }

    @Test
    fun a_reward_the_catalogue_marks_free_needs_no_cost() {
        val tier = reward(catalogue(cost = "", free = true))
        assertTrue(tier.isFree)
        assertTrue(tier.freeForPlayer)
        assertTrue(SeasonOffers.affordable(tier, null))
        assertEquals("Claim Golden Chest, free reward.", ClaimText.label("Golden Chest", tier, null))
    }
}
