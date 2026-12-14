package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The catalogue's free flag is read the way the profile reads its own flags: a
 * JSON boolean, a number or a word. A flag the app cannot read is not a free
 * reward, and a reward with no cost is never claimable.
 */
class PassFreeFlagTest {

    private fun catalogue(flag: String): String = """
    {"seasonPass":{"seasonName":"Infinite Season 1","categories":[{"id":"c1","title":"Tier 1",
      "pages":[{"entries":[{"type":"Reward",
        "offer":{"id":"Offer:Tier1","currency":"AthenaBattleStar","isFreeReward":$flag},
        "rewards":[{"item":{"name":"Golden Chest","type":{"name":"Outfit","template":"AthenaCharacter:x"}}}]}]}]}]}}
    """

    private fun tier(flag: String): PassReward {
        val pass = SeasonPassCatalogue.parse(catalogue(flag))
        assertTrue("the catalogue did not parse", pass != null)
        return pass!!.allRewards().single()
    }

    @Test
    fun a_free_flag_sent_as_a_number_is_free() {
        val reward = tier("1")
        assertTrue("a free flag of 1 was not read", reward.isFree)
        assertTrue(reward.freeForPlayer)
        assertTrue(SeasonOffers.affordable(reward, null))
    }

    @Test
    fun a_free_flag_sent_as_a_word_is_free() {
        assertTrue(tier("\"true\"").isFree)
    }

    @Test
    fun a_free_flag_of_zero_with_no_cost_is_not_free_and_not_claimable() {
        val reward = tier("0")
        assertFalse("a flag of 0 was called free", reward.isFree)
        assertFalse("a tier with no cost was called free", reward.freeForPlayer)
        assertFalse(reward.costKnown)
        assertFalse(SeasonOffers.affordable(reward, 10_000))
        assertEquals(
            "Golden Chest. The cost is not known, so it cannot be claimed.",
            ClaimText.label("Golden Chest", reward, 10_000)
        )
    }
}
