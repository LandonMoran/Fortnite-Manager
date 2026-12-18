package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val VALID_REWARD =
    """{"type":"Reward","offer":{"id":"Offer:1","currency":"Star","cost":1,"isFreeReward":true},""" +
        """"rewards":[{"item":{"name":"Item","type":{"name":"Outfit","template":"AthenaCharacter:x"}}}]}"""

private fun passBody(entries: String): String =
    """{"seasonPass":{"seasonName":"S","categories":[{"id":"c","title":"C","pages":[{"entries":[$entries]}]}]}}"""

class Audit19CoreProgressTest {

    @Test
    fun a_malformed_category_page_or_entry_fails_the_whole_catalogue() {
        val bodies = listOf(
            """{"seasonPass":{"categories":[123]}}""",
            """{"seasonPass":{"categories":"none"}}""",
            """{"seasonPass":{"categories":[{"id":"c","pages":[123]}]}}""",
            """{"seasonPass":{"categories":[{"id":"c","pages":"none"}]}}""",
            """{"seasonPass":{"categories":[{"id":"c","pages":[{"entries":[123]}]}]}}""",
            """{"seasonPass":{"categories":[{"id":"c","pages":[{"entries":"none"}]}]}}""",
            """{"seasonPass":{"categories":[{"id":"c","pages":[{"entries":[$VALID_REWARD,123]}]}]}}"""
        )
        for (body in bodies) {
            assertNull("a malformed catalogue shaped entry must fail: $body",
                SeasonPassCatalogue.parse(body))
        }
    }

    @Test
    fun a_reward_without_a_real_offer_id_fails_the_whole_catalogue() {
        val badEntries = listOf(
            """{"type":"Reward","offer":{},"rewards":[{"item":{"name":"Item"}}]}""",
            """{"type":"Reward","offer":{"id":""},"rewards":[{"item":{"name":"Item"}}]}""",
            """{"type":"Reward","offer":{"id":123},"rewards":[{"item":{"name":"Item"}}]}""",
            """{"type":"Reward","offer":123,"rewards":[{"item":{"name":"Item"}}]}""",
            """{"type":"Reward","rewards":[{"item":{"name":"Item"}}]}"""
        )
        for (bad in badEntries) {
            assertNull("a malformed reward must not be skipped: $bad",
                SeasonPassCatalogue.parse(passBody("$VALID_REWARD,$bad")))
            assertNull("a malformed reward alone must fail",
                SeasonPassCatalogue.parse(passBody(bad)))
        }
    }

    @Test
    fun a_non_reward_entry_is_still_skipped() {
        val pass = SeasonPassCatalogue.parse(
            passBody("""$VALID_REWARD,{"type":"Header","title":"Rewards"}""")
        )
        assertTrue(pass != null)
        assertEquals(1, pass!!.rewardCount)
        assertEquals("Offer:1", pass.allRewards().single().offerId)
    }

    @Test
    fun the_claim_body_escapes_the_offer_id() {
        val tricky = "a\"b\\c\nd"
        val expected = Json.write(
            linkedMapOf<String, Any?>(
                "offerItemIdList" to listOf(tricky),
                "seasonPassTemplateId" to "AthenaSeason:athenaseason44",
                "additionalData" to emptyMap<String, Any?>()
            )
        )
        assertEquals(expected, SeasonOffers.body(tricky, "AthenaSeason:athenaseason44"))
        assertEquals(
            """{"offerItemIdList":["plain-id"],"seasonPassTemplateId":"AthenaSeason:athenaseason44","additionalData":{}}""",
            SeasonOffers.body("plain-id", "AthenaSeason:athenaseason44")
        )
    }
}
