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
    fun a_null_set_fails_and_missing_type_still_parses() {
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X","set":null}}]}""")
            )
        )
        val parsed = SeasonPassCatalogue.parse(
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X"}}]}""")
        )
        assertEquals(1, parsed!!.rewardCount)
        assertEquals("X", parsed.allRewards().single().itemName)
    }
}
