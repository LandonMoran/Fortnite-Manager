package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Audit 21 item 14: malformed reward item/type/set fails the whole catalogue. */
class Audit21PassCatalogueTest {

    private fun pass(entry: String): String =
        """{"seasonPass":{"seasonName":"S","categories":[{"id":"c","title":"C","pages":[{"entries":[$entry]}]}]}}"""

    private val offer = """{"id":"Offer:1","currency":"Star","cost":1,"isFreeReward":false}"""

    @Test
    fun a_malformed_item_type_or_set_fails_the_catalogue() {
        val badBodies = listOf(
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":"bad"}]}"""),
            pass("""{"type":"Reward","offer":$offer,"item":123}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","type":"Outfit"}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","type":123}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","set":"Set"}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","set":123}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"A"}},{"item":"bad"}]}""")
        )
        for (body in badBodies) {
            assertNull("malformed reward must fail: $body", SeasonPassCatalogue.parse(body))
        }
    }

    @Test
    fun a_null_set_is_absent_and_missing_type_still_parses() {
        val parsed = SeasonPassCatalogue.parse(
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","set":null}}]}""")
        )
        assertEquals(1, parsed!!.rewardCount)
        assertEquals("X", parsed.allRewards().single().itemName)
        assertEquals("", parsed.allRewards().single().setName)
        val missing = SeasonPassCatalogue.parse(
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X"}}]}""")
        )
        assertEquals(1, missing!!.rewardCount)
        assertEquals("X", missing.allRewards().single().itemName)
    }

    @Test
    fun a_null_item_in_a_later_wrapper_keeps_the_first_real_item() {
        val parsed = SeasonPassCatalogue.parse(
            pass(
                """{"type":"Reward","offer":{"id":"16160A9A4AF080693CCBC2849628640C","currency":"AthenaBattleStar","cost":1,"isFreeReward":false},"rewards":[{"itemId":"VTID_Character_GardenTidyFur_StyleB","type":"Normal","quantity":1,"item":{"name":"She Wolf Shakira","type":{"name":"Outfit"}}},{"itemId":"IATID_048_GardenTidyFur","type":"GiftboxHiddenReward","quantity":1,"item":null}]}"""
            )
        )
        val reward = parsed!!.allRewards().single()
        assertEquals("16160A9A4AF080693CCBC2849628640C", reward.offerId)
        assertEquals(1, reward.cost)
        assertEquals("She Wolf Shakira", reward.itemName)
    }

    @Test
    fun a_reward_with_only_null_items_keeps_its_offer_and_cost() {
        val parsed = SeasonPassCatalogue.parse(
            pass(
                """{"type":"Reward","offer":{"id":"Offer:2","currency":"Star","cost":1,"isFreeReward":true},"rewards":[{"item":null}]}"""
            )
        )
        val reward = parsed!!.allRewards().single()
        assertEquals("Offer:2", reward.offerId)
        assertEquals(1, reward.cost)
        assertEquals("", reward.itemName)
        assertEquals(true, reward.isFree)
    }

    @Test
    fun null_map_fields_are_absent_but_wrong_shapes_still_fail() {
        val nulls = listOf(
            pass("""{"type":null,"offer":$offer,"rewards":[{"item":{"name":"X"}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":null}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","type":null}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","set":null}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"item":null,"rewards":[{"item":null}]}""")
        )
        for (body in nulls) {
            assertEquals("null field must parse: $body", 1, SeasonPassCatalogue.parse(body)!!.rewardCount)
        }
        val badShapes = listOf(
            pass("""{"type":123,"offer":$offer,"rewards":[{"item":{"name":"X"}}]}"""),
            pass("""{"type":"Reward","offer":"bad","rewards":[{"item":{"name":"X"}}]}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":"bad"}"""),
            pass("""{"type":"Reward","offer":$offer,"rewards":["bad"]}""")
        )
        for (body in badShapes) {
            assertNull("wrong shape must still fail: $body", SeasonPassCatalogue.parse(body))
        }
    }
}
