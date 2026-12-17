package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Audit22ProgressTest {

    private fun questReward(reward: String): String =
        """{"questBundles":[{"quests":[{"quest":{"id":"Quest_One","rewards":[$reward]}}]}]}"""

    @Test
    fun a_present_malformed_granted_template_id_fails_the_season_xp_read() {
        assertNull(
            SeasonXpApi.parse(
                questReward("""{"grantedTemplateId":123,"quantity":10}""")
            )
        )
        assertNull(
            SeasonXpApi.parse(
                questReward("""{"grantedTemplateId":null,"quantity":10}""")
            )
        )
        // A missing template id is not XP, so the quest simply pays none.
        assertEquals(
            emptyMap<String, Int>(),
            SeasonXpApi.parse(questReward("""{"quantity":10}"""))
        )
    }

    private fun pass(entry: String): String =
        """{"seasonPass":{"seasonName":"S","categories":[{"id":"c","title":"C","pages":[{"entries":[$entry]}]}]}}"""

    private val offer = """{"id":"Offer:1","currency":"Star","cost":1,"isFreeReward":false}"""

    @Test
    fun a_present_non_string_entry_type_fails_the_pass_catalogue() {
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":123,"offer":$offer,"rewards":[{"item":{"name":"X"}}]}""")
            )
        )
        assertNull(
            SeasonPassCatalogue.parse(
                pass("""{"type":"   ","offer":$offer,"rewards":[{"item":{"name":"X"}}]}""")
            )
        )
        val parsed = SeasonPassCatalogue.parse(
            pass("""{"type":"Reward","offer":$offer,"rewards":[{"item":{"name":"X"}}]}""")
        )
        assertEquals(1, parsed!!.rewardCount)
    }
}
